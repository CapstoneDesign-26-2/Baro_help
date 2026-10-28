"""감독형 실기기 평가 CLI. 자동 튜닝·자동 결제는 하지 않는다."""
import argparse
from datetime import datetime, timezone
import hashlib
import json
import re
from pathlib import Path
import statistics
import sys

from benchmarks.korail.scoring.evaluator import load_suite, make_request, score_calls, validate_calls
from experiments.functiongemma.device.runtime import Adb, infer, http, launch
from experiments.functiongemma.device.korail import execute
from experiments.functiongemma.training.data import load_rows

ROOT = Path(__file__).resolve().parents[3]
CONTRACT = ROOT / "benchmarks/korail/contracts/tools.json"


def device_contract():
    contract = json.loads(CONTRACT.read_text(encoding="utf-8"))
    for tool in contract["tools"]:
        if tool["function"]["name"] == "select_train":
            tool["function"]["description"] = "현재 화면에서 제공된 열차 후보 ID를 선택한다. 결제하지 않는다."
    contract["tools"].append({"type": "function", "function": {
        "name": "reserve_train", "description": "사용자가 확인한 선택 열차를 예약하고 결제 직전에서 멈춘다. 결제·발권은 하지 않는다.",
        "parameters": {"type": "object", "properties": {}, "required": [], "additionalProperties": False}}})
    contract["extension_version"] = "korail-device-v0.1"
    return contract


def dump(path, value):
    path.write_text(json.dumps(value, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


def run_case(adb, case, contract):
    row = {"id": case["id"], "category": case.get("category", "unspecified"), "schema_valid": False, "tool_correct": False,
           "exact_match": False, "status": "runtime_error", "calls": None,
           "operator_intervention": False, "autonomous_task_success": False}
    try:
        row.update(infer(adb, make_request(case, contract)))
        if row["status"] == "parsed":
            row.update(score_calls(row["calls"], case, contract))
    except Exception as error:
        row.update(status="runtime_error", error=str(error))
    return row


def main(argv=None):
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8")
    parser = argparse.ArgumentParser(description="갤럭시 내부 FunctionGemma 추론·계측 및 감독형 코레일톡 조작")
    parser.add_argument("--serial", required=True)
    sub = parser.add_subparsers(dest="command", required=True)
    sub.add_parser("doctor")
    sub.add_parser("stop")
    smoke = sub.add_parser("smoke")
    smoke.add_argument("--output", type=Path)
    start = sub.add_parser("start")
    start.add_argument("--output", type=Path, required=True)
    start.add_argument("--model-name", default="model.gguf")
    suite = sub.add_parser("suite")
    suite.add_argument("--output", type=Path)
    suite.add_argument("--cases", type=Path)
    suite.add_argument("--partition", choices=["validation", "holdout"], default="holdout")
    step = sub.add_parser("step")
    step.add_argument("--request", type=Path, required=True)
    step.add_argument("--recipe", type=Path)
    step.add_argument("--output", type=Path)
    operator = sub.add_parser("operator")
    operator.add_argument("--prediction", type=Path, required=True)
    operator.add_argument("--recipe", type=Path, required=True)
    operator.add_argument("--reason", required=True)
    args = parser.parse_args(argv)
    adb = Adb(args.serial)
    if adb.run("get-state") != "device":
        parser.error("USB 디버깅 허용된 실제 기기가 필요합니다")
    if args.command == "doctor":
        adb.run("forward", "tcp:18080", "tcp:18080")
        print(json.dumps({"device": adb.metadata(), "runtime": http("/health")}, ensure_ascii=False, indent=2))
        return 0
    if args.command == "start":
        print(json.dumps(launch(adb, args.output, model_name=args.model_name), ensure_ascii=False, indent=2))
        return 0
    if args.command == "stop":
        pids = adb.shell("pidof", "llama-server").split()
        if len(pids) != 1:
            parser.error("종료할 서버 PID가 유일하지 않습니다")
        executable = adb.shell("readlink", f"/proc/{int(pids[0])}/exe")
        if executable != "/data/local/tmp/baro-eval/llama-server":
            parser.error("이번 실험 실행기가 아니므로 종료하지 않습니다")
        adb.shell("kill", pids[0])
        adb.run("forward", "--remove", "tcp:18080")
        print("이번 실험의 탭 내부 추론 서버를 종료했습니다. 결과 파일은 보존했습니다.")
        return 0
    if args.command == "operator":
        original = json.loads(args.prediction.read_text(encoding="utf-8"))
        recipe = json.loads(args.recipe.read_text(encoding="utf-8"))
        call = recipe["call"]
        contract = device_contract()
        functions = {t["function"]["name"]: t["function"] for t in contract["tools"]}
        validate_calls([call], functions, list(functions))
        record = {"original_prediction_sha256": hashlib.sha256(args.prediction.read_bytes()).hexdigest(),
                  "original_status": original["status"], "operator_intervention": True,
                  "autonomous_task_success": False, "reason": args.reason, "replacement_call": call}
        destination = args.prediction.with_name(args.prediction.stem + "-operator.json")
        if destination.exists():
            parser.error("기존 개입 기록을 덮어쓰지 않습니다")
        # 원래 모델 결과는 읽기만 한다. 실행 중 실패해도 개입 시도 자체를 남긴다.
        dump(destination, record)
        try:
            record["execution"] = execute(adb, call, recipe)
        except Exception as error:
            record["execution"] = {"status": "execution_error", "error": str(error)}
        dump(destination, record)
        print(json.dumps(record, ensure_ascii=False, indent=2))
        return 0 if record["execution"]["status"] != "execution_error" else 1
    output = args.output or ROOT / "artifacts/functiongemma/device-runs" / datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%S.%fZ")
    output.mkdir(parents=True, exist_ok=False)
    adb.run("forward", "tcp:18080", "tcp:18080")
    runtime_props = http("/props")
    model_match = re.fullmatch(r"(?:/data/local/tmp/baro-eval/)?([A-Za-z0-9_-]+\.gguf)", runtime_props.get("model_path", ""))
    if not model_match:
        raise ValueError("실제 서버의 모델 경로를 실험 폴더에서 확인할 수 없습니다")
    model_name = model_match[1]
    metadata = {"device": adb.metadata(), "runtime": runtime_props, "model_filename": model_name,
                "model_sha256": adb.shell("sha256sum", "/data/local/tmp/baro-eval/" + model_name).split()[0],
                "binary_sha256": adb.shell("sha256sum", "/data/local/tmp/baro-eval/llama-server").split()[0],
                "reference_config": json.loads((ROOT / "experiments/functiongemma/configs/device.json").read_text(encoding="utf-8")),
                "inference_location": "Android CPU native llama-server", "model_performance_evidence": True,
                "development_examples_only": True, "cpu_percent_basis": "한 코어 100%, 4스레드는 100% 초과 가능",
                "latency_scope": "device timings는 모델 처리, PC roundtrip은 USB·템플릿·샘플링 포함",
                "measurement_limitations": "PSS는 전후 스냅샷, RSS는 1초 샘플 최대. OS 발열 센서는 갱신 지연 가능.",
                "training_performed": False}
    # runtime props에는 사용자 화면이나 계정 정보가 없다.
    dump(output / "metadata.json", metadata)
    if args.command == "suite":
        if args.cases:
            contract = json.loads(CONTRACT.read_text(encoding="utf-8"))
            cases = load_rows(args.cases, args.partition)
        else:
            contract, cases = load_suite(CONTRACT, ROOT / "benchmarks/korail/cases/dev.jsonl")
    elif args.command == "smoke":
        contract = {"schema_version": "korail-v0.1", "tools": [{"type": "function", "function": {
            "name": "cancel_task", "description": "Cancel the current task.",
            "parameters": {"type": "object", "properties": {}, "additionalProperties": False}}}]}
        cases = [{"id": "english-cancel-smoke", "clock": "2026-10-28T20:00:00+09:00",
                  "state": {"phase": "collecting", "conditions": {}}, "user": "Cancel the task.",
                  "allowed_tools": ["cancel_task"], "expected": [[{"name": "cancel_task", "arguments": {}}]]}]
    else:
        contract = device_contract()
        case = json.loads(args.request.read_text(encoding="utf-8"))
        functions = {t["function"]["name"]: t["function"] for t in contract["tools"]}
        case.setdefault("allowed_tools", list(functions))
        for expected in case["expected"]:
            validate_calls(expected, functions, case["allowed_tools"])
        cases = [case]
    rows = []
    case_bytes = (args.request.read_bytes() if args.command == "step" else
                  (args.cases or ROOT / "benchmarks/korail/cases/dev.jsonl").read_bytes() if args.command == "suite" else
                  json.dumps(cases, ensure_ascii=False, sort_keys=True).encode("utf-8"))
    metadata["cases_sha256"] = hashlib.sha256(case_bytes).hexdigest()
    metadata["case_count"] = len(cases)
    metadata["contract_sha256"] = hashlib.sha256(json.dumps(contract, ensure_ascii=False, sort_keys=True).encode("utf-8")).hexdigest()
    dump(output / "metadata.json", metadata)
    dump(output / "contract.json", contract)
    for index, case in enumerate(cases):
        row = run_case(adb, case, contract)
        path = output / f"prediction-{index:02d}.json"
        dump(path, row)
        if args.command == "step" and args.recipe and row["exact_match"]:
            recipe = json.loads(args.recipe.read_text(encoding="utf-8"))
            try:
                row["execution"] = execute(adb, row["calls"][0], recipe)
            except Exception as error:
                row["execution"] = {"status": "execution_error", "error": str(error)}
            dump(path, row)
        rows.append(row)
        print(f"{case['id']}: {row['status']} ({path})", flush=True)
    latencies = [r["timings_device"]["prompt_ms"] + r["timings_device"]["predicted_ms"]
                 for r in rows if r.get("timings_device")]
    summary = {"total": len(rows), "correct": sum(r["exact_match"] for r in rows),
               "status_counts": {s: sum(r["status"] == s for r in rows) for s in {r["status"] for r in rows}},
               "device_model_time_median_ms": statistics.median(latencies) if latencies else None,
               "autonomous_task_success": False, "scope": "독립적인 다음 함수 판단. 전체 예약 성공률 아님"}
    dump(output / "summary.json", summary)
    print(json.dumps(summary, ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())

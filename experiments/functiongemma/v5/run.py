"""5차 테스트 실행기. 탭 llama-server에서 2차·3차 튜닝 모델을 같은 조건으로 돌리고 규칙·결합을 채점한다.

4차 실행기의 추론·채점 함수를 그대로 쓴다. 바뀐 것은 실행 위치(탭), 모델, 규칙(selected 상태), 시나리오 집계다.
시험 세트 문장은 출력하지 않는다.
"""
import argparse
import hashlib
import json
from pathlib import Path
import time

from benchmarks.korail.scoring.evaluator import ContractError, tool_map, validate_calls
from experiments.functiongemma.device.run import device_contract
from experiments.functiongemma.device.runtime import Adb, launch
from experiments.functiongemma.v4 import noise, run as v4
from experiments.functiongemma.v5 import rules

ROOT = Path(__file__).resolve().parents[3]
OUT = ROOT / "artifacts/functiongemma/test-v5"
# 탭 실험 폴더 안의 GGUF 파일명. 원본 텐서에 학습 텐서만 교체한 파일이다.
MODELS = {"ft2": "tuned-v2b.gguf", "ft3": "tuned-v3.gguf"}
ARMS = ["A3", "A5", "R", "H"]
# 탭 서버는 같은 세션에서 요청마다 상주 메모리가 늘어난다. 묶음마다 다시 띄운다.
CHUNK = 60
v4.URL = "http://127.0.0.1:18080"


def sha(value):
    return hashlib.sha256(value.encode() if isinstance(value, str) else value).hexdigest()


def load(path):
    functions = tool_map(device_contract())
    rows = [json.loads(line) for line in Path(path).read_text(encoding="utf-8").splitlines() if line.strip()]
    for row in rows:
        row["allowed_tools"] = v4.TOOLS
        validate_calls(row["expected"][0], functions, row["allowed_tools"])
    return rows


def selected_variant(rows):
    """4차 예약 문제는 상태 규약이 없어 ready로 쓰였다. 문장·정답은 두고 상태 표기만 selected로 바꾼다."""
    out = []
    for r in rows:
        if r["category"] != "reserve":
            continue
        state = {k: v for k, v in r["state"].items() if k != "candidates"}
        state.update(phase="selected", selected={"train_id": f"{r['id']}-selected", "seat_class": "일반실"})
        out.append({**r, "id": r["id"] + "-sel", "base_id": r["id"], "state": state})
    return out


def build_sets(kind):
    if kind == "dev":
        return {"DEV-v3holdout": load(ROOT / "artifacts/functiongemma/tuning-v3/data/holdout.jsonl"),
                "DEV-v2holdout": load(ROOT / "artifacts/functiongemma/tuning-v2/data/holdout.jsonl")}
    single = load(OUT / "sealed/v5-single.jsonl")
    sets = {"V5": single}
    for level in (1, 2, 3):
        sets[f"V5-L{level}"] = [{**r, "id": f"{r['id']}-l{level}", "base_id": r["id"],
                                 "user": noise.apply(r["user"], level, r["id"])} for r in single]
    sets["SC"] = load(OUT / "sealed/v5-scenario.jsonl")
    s1 = load(ROOT / "artifacts/functiongemma/test-v4/sealed/s1.jsonl")
    sets["S1"] = s1
    sets["S1-sel"] = selected_variant(s1)
    return sets


def run_models(sets, serial, models):
    adb = Adb(serial)
    contract = device_contract()
    for key in models:
        target = OUT / "runs" / "tab" / key
        target.mkdir(parents=True, exist_ok=True)
        meta_path = target / "metadata.json"
        for name, rows in sets.items():
            path = target / f"{name}.jsonl"
            if path.exists():
                continue
            out = []
            for start in range(0, len(rows), CHUNK):
                server = launch(adb, target / "starts" / f"{name}-{start:04d}", model_name=MODELS[key])
                try:
                    if not meta_path.exists():
                        props = v4.http("/props")
                        meta_path.write_text(json.dumps({
                            "model": key, "model_file": MODELS[key], "server_model_path": props.get("model_path"),
                            "build_info": props.get("build_info"),
                            "model_sha256": adb.shell("sha256sum", "/data/local/tmp/baro-eval/" + MODELS[key]).split()[0],
                            "device": adb.metadata()}, ensure_ascii=False, indent=2), encoding="utf-8")
                    out += [v4.infer(r, contract, "plain") for r in rows[start:start + CHUNK]]
                finally:
                    adb.shell("kill", str(server["device_pid"]))
                    for _ in range(40):
                        try:
                            adb.shell("pidof", "llama-server")
                        except RuntimeError:
                            break  # pidof는 프로세스가 없으면 실패 코드를 낸다.
                        time.sleep(.25)
            path.write_text("".join(json.dumps(o, ensure_ascii=False) + "\n" for o in out), encoding="utf-8")
            print(f"{key} {name}: {len(out)}건", flush=True)


def arm_calls(arm, case, model_rows):
    """비교군별 최종 호출. 모델 원문은 읽기만 한다."""
    if arm in ("A3", "A5"):
        return v4.parse(model_rows["ft2" if arm == "A3" else "ft3"][case["id"]])
    if arm == "R":
        call, _ = rules.decide(case)
        return ([call], None) if call else (None, "no_rule")
    # H: 규칙이 확신하면 규칙, 아니면 3차 튜닝 모델 + 규칙 후처리. 계약 실패 시 규칙.
    rule, confident = rules.decide(case)
    if confident:
        return [rule], None
    calls, error = v4.parse(model_rows["ft3"][case["id"]])
    call = calls[0] if calls and len(calls) == 1 else None
    fixed = rules.postprocess(call, case) if call else None
    try:
        validate_calls([fixed], tool_map(device_contract()), case["allowed_tools"]) if fixed else None
    except ContractError:
        fixed = None
    if fixed is None:
        return ([rule], None) if rule else (None, error or "contract_error")
    return [fixed], None


def scenarios(scored, cases):
    """시나리오별 모든 턴 정답 여부와 처음 틀린 턴."""
    by = {}
    for r, c in zip(scored, cases):
        by.setdefault(c["scenario_id"], []).append((c["turn"], r["exact"]))
    complete, first_fail = 0, {}
    for turns in by.values():
        turns.sort()
        wrong = [t for t, ok in turns if not ok]
        complete += not wrong
        if wrong:
            first_fail[wrong[0]] = first_fail.get(wrong[0], 0) + 1
    return {"scenarios": len(by), "complete": complete, "first_fail_turn": dict(sorted(first_fail.items()))}


def evaluate(sets, label, models):
    functions = tool_map(device_contract())
    model_rows = {}
    for key in models:
        model_rows[key] = {}
        for name in sets:
            path = OUT / "runs" / "tab" / key / f"{name}.jsonl"
            for line in path.read_text(encoding="utf-8").splitlines():
                row = json.loads(line)
                model_rows[key][row["id"]] = row
    arms = [a for a in ARMS if a != "A3" or "ft2" in models]
    report = {"label": label, "sets": {}, "pairs": {}, "categories": {}, "scenarios": {}, "latency": {}}
    per_case = {}
    for name, cases in sets.items():
        report["sets"][name] = {}
        for arm in arms:
            scored = [v4.score(c, *arm_calls(arm, c, model_rows), functions) for c in cases]
            per_case[(name, arm)] = scored
            report["sets"][name][arm] = v4.summarize(scored)
            if name == "SC":
                report["scenarios"][arm] = scenarios(scored, cases)
            cats = {}
            for r in scored:
                c = cats.setdefault(r["category"], [0, 0])
                c[0] += r["exact"]
                c[1] += 1
            report["categories"].setdefault(name, {})[arm] = cats
        pairs = [("R", "H"), ("A5", "R"), ("A5", "H")] + ([("A5", "A3")] if "A3" in arms else [])
        report["pairs"][name] = {f"{a}_vs_{b}": v4.mcnemar([r["exact"] for r in per_case[(name, a)]],
                                                           [r["exact"] for r in per_case[(name, b)]]) for a, b in pairs}
        # H에서 규칙이 바로 답한 문항 수와 그 정답 수.
        confident = [rules.decide(c)[1] for c in cases]
        h = per_case[(name, "H")]
        report["sets"][name]["H"]["rule_answered"] = sum(confident)
        report["sets"][name]["H"]["rule_answered_correct"] = sum(r["exact"] for r, k in zip(h, confident) if k)
    for key in models:
        rows = list(model_rows[key].values())
        device = sorted((r.get("timings_device") or {}).get("prompt_ms", 0) + (r.get("timings_device") or {}).get("predicted_ms", 0)
                        for r in rows if r.get("timings_device"))
        times = sorted(r["elapsed_seconds"] for r in rows)
        report["latency"][key] = {"pc_roundtrip_p50": round(times[len(times) // 2], 3),
                                  "device_ms_p50": round(device[len(device) // 2]) if device else None}
    target = OUT / "reports"
    target.mkdir(parents=True, exist_ok=True)
    (target / f"tab-{label}.json").write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")
    with (target / f"tab-{label}-cases.jsonl").open("w", encoding="utf-8") as f:
        for (name, arm), scored in per_case.items():
            for r in scored:
                f.write(json.dumps({"set": name, "arm": arm, **r}, ensure_ascii=False) + "\n")
    return report


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--sets", choices=["dev", "sealed"], required=True)
    parser.add_argument("--serial", required=True)
    parser.add_argument("--models", nargs="*", default=["ft2", "ft3"])
    args = parser.parse_args()
    sets = build_sets(args.sets)
    if args.sets == "sealed":
        manifest = {name: {"n": len(rows), "sha256": sha("".join(json.dumps(r, ensure_ascii=False, sort_keys=True) for r in rows))}
                    for name, rows in sets.items()}
        (OUT / "sealed/sets-manifest.json").write_text(json.dumps(manifest, ensure_ascii=False, indent=2), encoding="utf-8")
    run_models(sets, args.serial, args.models)
    report = evaluate(sets, args.sets, args.models)
    for name, arms in report["sets"].items():
        print(name, " ".join(f"{arm}={v['exact']}/{v['n']}" for arm, v in arms.items()))
    for arm, s in report["scenarios"].items():
        print("scenario", arm, f"{s['complete']}/{s['scenarios']}", s["first_fail_turn"])


if __name__ == "__main__":
    main()

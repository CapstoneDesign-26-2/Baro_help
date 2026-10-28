"""리포 루트에서 python -m experiments.functiongemma.python.run_eval로 실행한다."""
import argparse
from collections import Counter
from datetime import datetime, timezone
import hashlib
from importlib.metadata import PackageNotFoundError, version
import json
import math
from pathlib import Path
import platform
import statistics
import sys
import time

from benchmarks.korail.scoring.evaluator import load_suite, make_request, score_calls
from .model import MockReplay, TransformersBackend
from .parser import ParseError, parse_calls

ROOT = Path(__file__).resolve().parents[3]
EXPERIMENT = ROOT / "experiments/functiongemma"


def _dump(path, value):
    path.write_text(json.dumps(value, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


def _sha(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def _versions():
    result = {}
    for package in ("jsonschema", "torch", "transformers"):
        try:
            result[package] = version(package)
        except PackageNotFoundError:
            result[package] = None
    return result


def summarize(rows, backend):
    elapsed = sorted(r["elapsed_seconds"] for r in rows if r.get("elapsed_seconds") is not None)
    counts = Counter(r["status"] for r in rows)
    total = len(rows)
    return {
        "backend": backend, "model_performance_evidence": backend != "mock",
        "total": total, "status_counts": dict(counts),
        "exact_match_rate": sum(r["exact_match"] for r in rows) / total if total else None,
        "schema_valid_rate": sum(r["schema_valid"] for r in rows) / total if total else None,
        "tool_correct_rate": sum(r["tool_correct"] for r in rows) / total if total else None,
        "latency_scope": "tokenization + generation + decoding; excludes model loading and all UI/tool execution",
        "latency_seconds_all_attempts": {
            "median": statistics.median(elapsed) if elapsed else None,
            "p95_nearest_rank": elapsed[math.ceil(len(elapsed) * .95) - 1] if elapsed else None,
            "count": len(elapsed),
        },
    }


def main(argv=None):
    parser = argparse.ArgumentParser(description="코레일 개발용 다음 동작 평가. 실제 앱을 조작하지 않습니다.")
    parser.add_argument("--backend", choices=["mock", "transformers"], default="mock")
    parser.add_argument("--config", type=Path, default=EXPERIMENT / "configs/baseline.json")
    parser.add_argument("--contract", type=Path, default=ROOT / "benchmarks/korail/contracts/tools.json")
    parser.add_argument("--cases", type=Path, default=ROOT / "benchmarks/korail/cases/dev.jsonl")
    parser.add_argument("--mock-predictions", type=Path, default=EXPERIMENT / "fixtures/mock-predictions.json")
    parser.add_argument("--output", type=Path)
    parser.add_argument("--fail-on-mismatch", action="store_true")
    args = parser.parse_args(argv)
    try:
        config = json.loads(args.config.read_text(encoding="utf-8"))
        required = {"model_id", "revision", "device", "max_input_tokens", "max_new_tokens", "timeout_seconds", "seed", "do_sample"}
        if set(config) != required or config["do_sample"] is not False:
            raise ValueError("기준선 설정 키 또는 greedy 설정 오류")
        if config["device"] not in {"cpu", "mps", "cuda"}:
            raise ValueError("알 수 없는 device")
        for key in ("max_input_tokens", "max_new_tokens"):
            if type(config[key]) is not int or config[key] <= 0:
                raise ValueError(f"잘못된 설정: {key}")
        if type(config["seed"]) is not int or config["seed"] < 0:
            raise ValueError("seed는 0 이상 정수여야 함")
        timeout = config["timeout_seconds"]
        if type(timeout) not in (int, float) or timeout <= 0 or not math.isfinite(timeout):
            raise ValueError("잘못된 timeout_seconds")
        if any(not isinstance(config[k], str) or not config[k] for k in ("model_id", "revision")):
            raise ValueError("model_id와 revision은 비어 있지 않은 문자열이어야 함")
        contract, cases = load_suite(args.contract, args.cases)
    except Exception as error:
        parser.error(str(error))
    output = args.output or ROOT / "artifacts/functiongemma/runs" / datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%S.%fZ")
    try:
        output.mkdir(parents=True, exist_ok=False)
    except FileExistsError:
        parser.error(f"기존 실행 결과를 덮어쓰지 않습니다: {output}")
    metadata = {
        "created_at": datetime.now(timezone.utc).isoformat(), "backend": args.backend,
        "development_examples_only": True, "config": config,
        "python": sys.version, "platform": platform.platform(), "packages": _versions(),
        "contract_sha256": _sha(args.contract), "cases_sha256": _sha(args.cases),
        "schema_version": contract["schema_version"],
        "mock_sha256": _sha(args.mock_predictions) if args.backend == "mock" else None,
        "timeout_policy": "cooperative generation max_time, not a hard process deadline",
    }
    _dump(output / "metadata.json", metadata)
    try:
        backend = MockReplay(args.mock_predictions) if args.backend == "mock" else TransformersBackend(config)
        metadata["model"] = backend.metadata
        _dump(output / "metadata.json", metadata)
    except Exception as error:
        _dump(output / "setup-error.json", {"status": "setup_error", "error": str(error)})
        print(f"모델 초기화 실패: {error}\n결과: {output}", file=sys.stderr)
        return 2
    rows = []
    with (output / "predictions.jsonl").open("w", encoding="utf-8") as handle:
        for case in cases:
            row = {"id": case["id"], "category": case["category"], "split": case["split"],
                   "status": "model_error", "schema_valid": False, "tool_correct": False,
                   "exact_match": False, "raw": None, "calls": None,
                   "elapsed_seconds": None, "error": None}
            started = time.perf_counter()
            try:
                prediction = backend.predict(case["id"], make_request(case, contract))
                row.update(prediction)
                if prediction["time_limit_exceeded"]:
                    row.update(status="timeout", error="추론 시간 예산 초과")
                elif prediction.get("token_limit_reached"):
                    row.update(status="token_limit", error="종료 토큰 없이 생성 토큰 한도 도달")
                else:
                    row["calls"] = parse_calls(prediction["raw"])
                    row.update(score_calls(row["calls"], case, contract))
            except ParseError as error:
                row.update(status="parse_error", error=str(error))
            except Exception as error:
                row.update(status="model_error", error=str(error), elapsed_seconds=time.perf_counter() - started)
            rows.append(row)
            handle.write(json.dumps(row, ensure_ascii=False) + "\n")
            handle.flush()
    summary = summarize(rows, args.backend)
    _dump(output / "summary.json", summary)
    print(json.dumps(summary, ensure_ascii=False, indent=2))
    print(f"결과 경로: {output}")
    return 1 if args.fail_on_mismatch and any(not row["exact_match"] for row in rows) else 0


if __name__ == "__main__":
    raise SystemExit(main())

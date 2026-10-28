"""고정된 로컬 원본/학습 모델을 합성 보류 데이터로 평가한다. 학습하지 않는다."""
import argparse
import json
from pathlib import Path

from benchmarks.korail.scoring.evaluator import make_request, score_calls
from experiments.functiongemma.python.model import TransformersBackend
from experiments.functiongemma.python.parser import parse_calls
from experiments.functiongemma.python.run_eval import summarize
from experiments.functiongemma.training.data import CONTRACT, load_rows, sha
from experiments.functiongemma.training.train import write_json


def evaluate(model_path, cases_path, output, partition="holdout"):
    import torch
    torch.set_num_threads(8)
    rows = load_rows(cases_path, partition)
    contract = json.loads(CONTRACT.read_text(encoding="utf-8"))
    config = {"model_id": str(Path(model_path).resolve()), "revision": "main", "device": "cpu",
              "max_input_tokens": 2048, "max_new_tokens": 256, "timeout_seconds": 60,
              "seed": 42, "do_sample": False}
    output = Path(output)
    output.mkdir(parents=True, exist_ok=False)
    backend = TransformersBackend(config)
    write_json(output / "metadata.json", {"backend": backend.metadata, "config": config,
               "cases_sha256": sha(cases_path), "contract_sha256": sha(CONTRACT), "partition": partition,
               "model_files": {p.name: sha(p) for p in Path(model_path).glob("*.safetensors")},
               "scope": "PC CPU float32. 갤럭시 성능과 구분하며 학습 미사용 합성 데이터로 평가"})
    predictions = []
    with (output / "predictions.jsonl").open("w", encoding="utf-8") as handle:
        for case in rows:
            row = {"id": case["id"], "category": case["category"], "status": "model_error",
                   "schema_valid": False, "tool_correct": False, "exact_match": False}
            try:
                prediction = backend.predict(case["id"], make_request(case, contract))
                row.update(prediction)
                if prediction["time_limit_exceeded"]:
                    row["status"] = "timeout"
                elif prediction["token_limit_reached"]:
                    row["status"] = "token_limit"
                else:
                    try:
                        row["calls"] = parse_calls(prediction["raw"])
                        row.update(score_calls(row["calls"], case, contract))
                    except ValueError as error:
                        row.update(status="parse_error", error=str(error))
            except Exception as error:
                row.update(status="model_error", error_type=type(error).__name__)
            predictions.append(row)
            handle.write(json.dumps(row, ensure_ascii=False) + "\n")
            handle.flush()
            print(f"{case['id']}: {row['status']}", flush=True)
    result = summarize(predictions, "transformers")
    result["partition"] = partition
    write_json(output / "summary.json", result)
    return result


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--model", type=Path, required=True)
    parser.add_argument("--cases", type=Path, required=True)
    parser.add_argument("--partition", choices=["validation", "holdout"], default="holdout")
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    print(json.dumps(evaluate(args.model, args.cases, args.output, args.partition), ensure_ascii=False, indent=2))

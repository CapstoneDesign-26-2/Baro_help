"""정답 응답 토큰에만 손실을 적용하는 1차 LoRA 지도학습. 보류 데이터는 읽지 않는다."""
import argparse
from importlib.metadata import version
import json
import math
import os
from pathlib import Path
import random
import time

from benchmarks.korail.scoring.evaluator import make_request
from experiments.functiongemma.python.model import build_messages
from experiments.functiongemma.training.data import CONTRACT, ROOT, contract_for, contract_sha, load_rows, sha


def write_json(path, value):
    Path(path).write_text(json.dumps(value, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


def encode_case(tokenizer, case, contract, max_length):
    request = make_request(case, contract)
    messages = build_messages(request)
    prompt = tokenizer.apply_chat_template(messages, tools=request["tools"], add_generation_prompt=True, tokenize=True)
    calls = [{"type": "function", "function": call} for call in case["expected"][0]]
    full = tokenizer.apply_chat_template(messages + [{"role": "assistant", "tool_calls": calls}],
                                         tools=request["tools"], add_generation_prompt=False, tokenize=True)
    if full[:len(prompt)] != prompt or len(full) <= len(prompt):
        raise ValueError("학습/추론 템플릿 접두사 불일치 또는 정답 응답 없음")
    if len(full) > max_length:
        raise ValueError(f"학습 토큰 한도 초과: {case['id']}, {len(full)}")
    return {"input_ids": full, "response_tokens": len(full) - len(prompt)}


def completion_loss(model, encoded, torch):
    # 마지막 정답 토큰은 입력에서 빼고, 정답 길이만큼의 logits로 다음 토큰을 예측한다.
    # 프롬프트 부분의 거대한 어휘 logits를 만들지 않아 CPU 메모리·연산을 줄인다.
    tokens = torch.tensor([encoded["input_ids"]], dtype=torch.long)
    count = encoded["response_tokens"]
    output = model(input_ids=tokens[:, :-1], use_cache=False, logits_to_keep=count)
    if output.logits.shape[1] != count:
        raise ValueError("모델의 logits_to_keep 동작이 예상과 다릅니다")
    return torch.nn.functional.cross_entropy(output.logits[0].float(), tokens[0, -count:])


def run(config_path, data_path, output):
    config = json.loads(Path(config_path).read_text(encoding="utf-8"))
    data_path, output = Path(data_path), Path(output)
    output.mkdir(parents=True, exist_ok=False)
    manifest = json.loads((data_path / "manifest.json").read_text(encoding="utf-8"))
    contract = contract_for(manifest)
    current = contract_sha(contract) if manifest.get("contract") == "device" else sha(CONTRACT)
    if manifest["contract_sha256"] != current:
        raise ValueError("도구 계약이 데이터 생성 당시와 다릅니다")
    for partition in ("train", "validation"):
        if sha(data_path / f"{partition}.jsonl") != manifest["partitions"][partition]["sha256"]:
            raise ValueError(f"{partition} 데이터 hash 불일치")
    train_rows = load_rows(data_path / "train.jsonl", "train", contract)
    validation_rows = load_rows(data_path / "validation.jsonl", "validation", contract)
    metadata = {"status": "setup", "config": config, "data_manifest": manifest,
                "training_completed": False, "holdout_read_by_training": False,
                "loss_scope": "함수 호출 정답 응답 토큰만. 프롬프트는 손실에서 제외",
                "packages": {p: version(p) for p in ("torch", "transformers", "peft", "safetensors")}}
    write_json(output / "metadata.json", metadata)
    os.environ["HF_HUB_DISABLE_TELEMETRY"] = "1"
    try:
        import torch
        from peft import LoraConfig, PeftModel, get_peft_model
        from transformers import AutoModelForCausalLM, AutoTokenizer
        if config["device"] != "cpu" or config["dtype"] != "float32":
            raise ValueError("1차 학습은 명시한 CPU float32 경로만 지원합니다")
        torch.set_num_threads(config["threads"])
        torch.manual_seed(config["seed"])
        rng = random.Random(config["seed"])
        load_args = {"revision": config["revision"], "trust_remote_code": False}
        tokenizer = AutoTokenizer.from_pretrained(config["model_id"], **load_args)
        base = AutoModelForCausalLM.from_pretrained(config["model_id"], torch_dtype=torch.float32, **load_args)
        metadata["resolved_revision"] = getattr(base.config, "_commit_hash", None)
        encoded_train = [encode_case(tokenizer, row, contract, config["max_sequence_tokens"]) for row in train_rows]
        encoded_validation = [encode_case(tokenizer, row, contract, config["max_sequence_tokens"]) for row in validation_rows]
        metadata["tokens"] = {"train_max": max(len(r["input_ids"]) for r in encoded_train),
                             "validation_max": max(len(r["input_ids"]) for r in encoded_validation)}
        # 동일 변환기로 원본과 학습 후 모델을 비교할 수 있게 원본도 별도 저장한다.
        base.save_pretrained(output / "base", safe_serialization=True)
        tokenizer.save_pretrained(output / "base")
        model = get_peft_model(base, LoraConfig(task_type="CAUSAL_LM", r=config["lora_rank"],
                               lora_alpha=config["lora_alpha"], lora_dropout=config["lora_dropout"],
                               target_modules=config["target_modules"], bias="none"))
        metadata["trainable_parameters"] = sum(p.numel() for p in model.parameters() if p.requires_grad)
        metadata["total_parameters"] = sum(p.numel() for p in model.parameters())
        metadata["status"] = "training"
        write_json(output / "metadata.json", metadata)
        optimizer = torch.optim.AdamW((p for p in model.parameters() if p.requires_grad), lr=config["learning_rate"])
        best_loss, best_path, history = math.inf, None, []
        started = time.perf_counter()
        with (output / "steps.jsonl").open("w", encoding="utf-8") as log:
            for epoch in range(config["epochs"]):
                order = list(range(len(encoded_train)))
                rng.shuffle(order)
                model.train()
                optimizer.zero_grad(set_to_none=True)
                total_loss = 0.0
                for position, index in enumerate(order):
                    group_start = position // config["gradient_accumulation"] * config["gradient_accumulation"]
                    group_size = min(config["gradient_accumulation"], len(order) - group_start)
                    loss = completion_loss(model, encoded_train[index], torch)
                    if not torch.isfinite(loss):
                        raise ValueError("유한하지 않은 학습 손실")
                    total_loss += loss.item()
                    (loss / group_size).backward()
                    if (position + 1) % config["gradient_accumulation"] == 0 or position + 1 == len(order):
                        torch.nn.utils.clip_grad_norm_(model.parameters(), 1.0)
                        optimizer.step()
                        optimizer.zero_grad(set_to_none=True)
                        record = {"epoch": epoch + 1, "example": position + 1,
                                  "mean_completion_loss_so_far": total_loss / (position + 1),
                                  "elapsed_seconds": time.perf_counter() - started}
                        log.write(json.dumps(record) + "\n")
                        log.flush()
                        print(json.dumps(record), flush=True)
                model.eval()
                with torch.inference_mode():
                    validation_loss = sum(completion_loss(model, row, torch).item() for row in encoded_validation) / len(encoded_validation)
                if not math.isfinite(validation_loss):
                    raise ValueError("유한하지 않은 검증 손실")
                checkpoint = output / f"adapter-epoch-{epoch + 1}"
                model.save_pretrained(checkpoint)
                tokenizer.save_pretrained(checkpoint)
                history.append({"epoch": epoch + 1, "train_loss": total_loss / len(order), "validation_loss": validation_loss})
                if validation_loss < best_loss:
                    best_loss, best_path = validation_loss, checkpoint
                write_json(output / "history.json", history)
        metadata["training_seconds"] = time.perf_counter() - started
        # 선택에는 validation 손실만 사용한다. holdout은 이 실행기가 열지 않는다.
        del model, optimizer, base
        base = AutoModelForCausalLM.from_pretrained(output / "base", torch_dtype=torch.float32, trust_remote_code=False)
        selected = PeftModel.from_pretrained(base, best_path)
        merged = selected.merge_and_unload(safe_merge=True)
        merged.save_pretrained(output / "merged", safe_serialization=True)
        tokenizer.save_pretrained(output / "merged")
        metadata.update(status="complete", training_completed=True, selected_adapter=best_path.name,
                        selected_validation_loss=best_loss, history=history)
        write_json(output / "metadata.json", metadata)
        return metadata
    except Exception as error:
        metadata.update(status="failed", error_type=type(error).__name__, training_completed=False)
        write_json(output / "metadata.json", metadata)
        # 인증값·요청 헤더는 기록하지 않는다. 라이브러리의 예외 종류만 남긴다.
        write_json(output / "setup-or-training-error.json", {"error_type": type(error).__name__,
                   "message": "원본 접근 권한, 로컬 로그인, 설치 환경 또는 학습 단계를 확인하세요. 학습 완료로 집계하지 않습니다."})
        raise


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--config", type=Path, default=ROOT / "experiments/functiongemma/configs/tuning-v1.json")
    parser.add_argument("--data", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    run(args.config, args.data, args.output)

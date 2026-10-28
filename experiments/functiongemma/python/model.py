"""FunctionGemma 추론 어댑터. 무거운 의존성은 명시적 선택 시에만 로드한다."""
import json
import time

TRIGGER = "You are a model that can do function calling with the following functions"


def build_messages(request):
    context = {"clock": request["clock"], "timezone": "Asia/Seoul", "state": request["state"]}
    return [
        {"role": "developer", "content": TRIGGER + "\n"
         + "다음 동작 하나만 함수로 호출하세요. 조건 변경은 변경된 필드만 전달하세요. "
         + "없는 값을 추측하지 마세요. 조회에는 departure, arrival, date와 명시된 승객 인원이 필요합니다. "
         + "결제는 지원하지 않습니다. 화면을 알 수 없으면 사용자에게 넘기세요.\n"
         + json.dumps(context, ensure_ascii=False)},
        {"role": "user", "content": request["user"]},
    ]


class MockReplay:
    def __init__(self, path):
        self.outputs = json.loads(path.read_text(encoding="utf-8"))
        self.metadata = {"backend": "mock-replay", "model_loaded": False}

    def predict(self, case_id, request):
        # 정답이나 사례 전체를 받지 않고 고정된 테스트 출력만 반환한다.
        if case_id not in self.outputs:
            raise ValueError(f"mock 출력이 없는 사례: {case_id}")
        return {"raw": self.outputs[case_id], "elapsed_seconds": None,
                "input_tokens": None, "output_tokens": None, "time_limit_exceeded": False, "token_limit_reached": False}


class TransformersBackend:
    def __init__(self, config):
        try:
            import torch
            from transformers import AutoModelForCausalLM, AutoTokenizer
        except ImportError as error:
            raise RuntimeError("실제 추론에는 requirements-hf.txt의 선택 의존성이 필요합니다.") from error
        self.torch, self.config = torch, config
        device = config["device"]
        if device == "mps" and not torch.backends.mps.is_available():
            raise RuntimeError("MPS를 사용할 수 없음. CPU로 자동 전환하지 않습니다.")
        if device == "cuda" and not torch.cuda.is_available():
            raise RuntimeError("CUDA를 사용할 수 없음")
        torch.manual_seed(config["seed"])
        kwargs = {"revision": config["revision"], "trust_remote_code": False}
        started = time.perf_counter()
        self.tokenizer = AutoTokenizer.from_pretrained(config["model_id"], **kwargs)
        self.model = AutoModelForCausalLM.from_pretrained(
            config["model_id"], torch_dtype=torch.float32, **kwargs).to(device).eval()
        self._sync()
        self.metadata = {
            "backend": "transformers", "model_loaded": True, "device": device,
            "dtype": "float32", "load_seconds": time.perf_counter() - started,
            "requested_revision": config["revision"],
            "resolved_revision": getattr(self.model.config, "_commit_hash", None),
            "load_includes_download_if_cache_missing": True,
        }

    def _sync(self):
        if self.config["device"] == "mps":
            self.torch.mps.synchronize()
        elif self.config["device"] == "cuda":
            self.torch.cuda.synchronize()

    def predict(self, case_id, request):
        started = time.perf_counter()
        inputs = self.tokenizer.apply_chat_template(
            build_messages(request), tools=request["tools"], add_generation_prompt=True,
            return_dict=True, return_tensors="pt")
        input_tokens = int(inputs["input_ids"].shape[-1])
        if input_tokens > self.config["max_input_tokens"]:
            raise ValueError(f"입력 토큰 한도 초과: {input_tokens}. 자동으로 자르지 않습니다.")
        inputs = inputs.to(self.config["device"])
        eos = self.tokenizer.eos_token_id
        stop_ids = [eos] if isinstance(eos, int) else list(eos or [])
        response_stop = self.tokenizer.convert_tokens_to_ids("<start_function_response>")
        if response_stop is not None and response_stop != self.tokenizer.unk_token_id:
            stop_ids.append(response_stop)
        with self.torch.inference_mode():
            output = self.model.generate(
                **inputs, do_sample=False, max_new_tokens=self.config["max_new_tokens"],
                max_time=self.config["timeout_seconds"],
                eos_token_id=list(set(stop_ids)) or None,
                pad_token_id=self.tokenizer.pad_token_id or self.tokenizer.eos_token_id)
        self._sync()
        tokens = output[0][input_tokens:]
        raw = self.tokenizer.decode(tokens, skip_special_tokens=False)
        elapsed = time.perf_counter() - started
        return {"raw": raw, "elapsed_seconds": elapsed,
                "input_tokens": input_tokens, "output_tokens": len(tokens),
                "time_limit_exceeded": elapsed > self.config["timeout_seconds"],
                "token_limit_reached": len(tokens) >= self.config["max_new_tokens"]
                and (not len(tokens) or int(tokens[-1]) not in stop_ids)}

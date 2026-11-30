"""PC(WSL, RTX 4050 6GB)에서 Gemma 4 E2B를 다루는 공통 코드.

층별 임베딩(embed_tokens_per_layer, 약 4.7GB)은 CPU에 두고 나머지 언어 모델만 GPU에 bf16으로 올린다.
비전·오디오 인코더는 쓰지 않으므로 CPU에 남긴다. 대화 템플릿은 폰 모델 파일과 같은 litert-community 템플릿을 쓴다.
"""
import json
import os
from pathlib import Path

import torch
from torch import nn

ROOT = Path(__file__).resolve().parents[2]
HF = Path(os.environ.get("BARO_HF", ROOT / "artifacts/hf"))
HF_DIR = HF / "gemma-4-E2B-it"
TEMPLATE = HF / "litert-community/chat_template.jinja"
END_OF_TURN = "<turn|>"


class CpuEmbedding(nn.Module):
    """CPU에 둔 임베딩을 감싸 입력은 CPU로, 출력은 GPU로 옮긴다."""

    def __init__(self, inner: nn.Module, device):
        super().__init__()
        self.inner = inner
        self.device = device

    def forward(self, ids, *args, **kwargs):
        return self.inner(ids.to("cpu"), *args, **kwargs).to(self.device)


def language_model(model):
    return model.model.language_model


def quantize_linears(root: nn.Module):
    """root 아래 nn.Linear를 bnb nf4 Linear4bit로 바꾼다. GPU로 옮길 때 양자화된다. 모듈 이름은 그대로다."""
    import bitsandbytes as bnb

    for parent in list(root.modules()):
        for name, child in list(parent.named_children()):
            if type(child) is nn.Linear:
                q = bnb.nn.Linear4bit(child.in_features, child.out_features, bias=child.bias is not None,
                                      compute_dtype=torch.bfloat16, quant_type="nf4", device="cpu")
                q.weight = bnb.nn.Params4bit(child.weight.data, requires_grad=False, quant_type="nf4")
                if child.bias is not None:
                    q.bias = nn.Parameter(child.bias.data, requires_grad=False)
                setattr(parent, name, q)


def load(device="cuda", adapter=None, quant4=False):
    """quant4면 언어 모델 층을 nf4로 읽는다(학습용 QLoRA). 6GB GPU에 bf16 층(약 3.7GB)과 학습 메모리가 함께 들어가지 않는다."""
    from transformers import AutoModelForImageTextToText, AutoTokenizer

    tok = AutoTokenizer.from_pretrained(HF_DIR)
    tok.chat_template = TEMPLATE.read_text(encoding="utf-8")
    model = AutoModelForImageTextToText.from_pretrained(HF_DIR, dtype=torch.bfloat16, device_map={"": "cpu"})
    # 텍스트만 쓰므로 비전·오디오 인코더를 뗀다. 남겨 두면 generate가 입력을 그 장치(CPU)로 옮긴다.
    for attr in ("vision_tower", "audio_tower", "embed_vision", "embed_audio"):
        if getattr(model.model, attr, None) is not None:
            setattr(model.model, attr, None)
    lm = language_model(model)
    if quant4:
        quantize_linears(lm.layers)
    for name, child in lm.named_children():
        if name != "embed_tokens_per_layer":
            child.to(device)
    for name, buf in list(lm.named_buffers(recurse=False)):
        setattr(lm, name, buf.to(device))
    model.lm_head.to(device)
    lm.embed_tokens_per_layer = CpuEmbedding(lm.embed_tokens_per_layer, device)
    print("model.device", model.device, flush=True)
    if adapter:
        from peft import PeftModel
        model = PeftModel.from_pretrained(model, adapter)
    model.eval()
    return tok, model


def prompt_ids(tok, system, user):
    text = tok.apply_chat_template(
        [{"role": "system", "content": system}, {"role": "user", "content": user}],
        tokenize=False, add_generation_prompt=True,
    )
    return tok(text, add_special_tokens=False, return_tensors="pt").input_ids


def read_jsonl(path):
    return [json.loads(line) for line in Path(path).read_text(encoding="utf-8").splitlines() if line.strip()]

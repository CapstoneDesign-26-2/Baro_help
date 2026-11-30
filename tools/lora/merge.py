"""LoRA 어댑터를 원본 가중치(bf16, CPU)에 합쳐 HF 폴더로 저장한다. 변환(export_hf)의 입력이 된다.
토크나이저의 대화 템플릿은 폰 모델 파일과 같은 litert-community 템플릿으로 바꿔 저장한다.
실행: python tools/lora/merge.py --adapter artifacts/lora/adapter-v1 --out artifacts/hf/merged-v1
"""
import argparse
import shutil

import torch

import common


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--adapter", required=True)
    ap.add_argument("--out", required=True)
    args = ap.parse_args()
    from peft import PeftModel
    from transformers import AutoModelForImageTextToText, AutoProcessor

    model = AutoModelForImageTextToText.from_pretrained(common.HF_DIR, dtype=torch.bfloat16, device_map={"": "cpu"})
    model = PeftModel.from_pretrained(model, args.adapter).merge_and_unload()
    model.save_pretrained(args.out, safe_serialization=True)
    processor = AutoProcessor.from_pretrained(common.HF_DIR)
    processor.save_pretrained(args.out)
    shutil.copy(common.TEMPLATE, f"{args.out}/chat_template.jinja")
    print("merged", args.out)


if __name__ == "__main__":
    main()

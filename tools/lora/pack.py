"""litert-torch export_hf가 남긴 부품(양자화 tflite·메타데이터·토크나이저)을 .litertlm 하나로 묶는다.
export_hf의 package_model과 같은 순서다. litert-lm-builder 0.18.x(TfLiteModelType이 있는 판)가 필요하다.
실행(WSL): python tools/lora/pack.py --parts /root/out/base-parts --out /root/out/base-w8e4.litertlm
"""
import argparse
import os

import litert_lm_builder as b


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--parts", required=True)
    ap.add_argument("--out", required=True)
    args = ap.parse_args()
    p = lambda name: os.path.join(args.parts, name)
    builder = b.LitertLmFileBuilder()
    builder.add_system_metadata(b.Metadata(key="Authors", value="ODML", dtype=b.DType.STRING))
    builder.add_llm_metadata(p("llm_metadata.pb"))
    builder.add_executor_metadata(p("executor_metadata.pb"))
    builder.add_hf_tokenizer(p("tokenizer.json"))
    builder.add_tflite_model(p("model_quantized.tflite"), b.TfLiteModelType.PREFILL_DECODE)
    builder.add_tflite_model(p("embedder_quantized.tflite"), b.TfLiteModelType.EMBEDDER)
    builder.add_tflite_model(p("per_layer_embedder_quantized.tflite"), b.TfLiteModelType.PER_LAYER_EMBEDDER)
    with open(args.out, "wb") as f:
        builder.build(f)
    print("packed", args.out, os.path.getsize(args.out))


if __name__ == "__main__":
    main()

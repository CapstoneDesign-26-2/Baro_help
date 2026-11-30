#!/usr/bin/env bash
# HF 폴더를 .litertlm으로 변환한다(WSL Ubuntu, venv /root/lora).
# 필요: jax/jaxlib 0.11.2(0.12는 vhlo.fma 오류), litert-lm-builder 0.18.1(0.19 이상은 묶기 단계 오류), RAM+swap 약 40GB.
# 변환기 묶기 단계가 실패해도 남은 부품을 PARTS에 보관하고 pack.py로 묶는다.
# 사용: bash tools/lora/convert.sh SRC_DIR WORK_DIR OUT_FILE [RECIPE]
set -euo pipefail
SRC=$1; WORK=$2; OUT=$3; RECIPE=${4:-dynamic_wi8_emb4_afp32}
HERE=$(cd "$(dirname "$0")" && pwd)
. /root/lora/bin/activate
rm -rf "$WORK"; mkdir -p "$WORK"
start=$(date +%s)
python -m litert_torch.generative.export_hf "$SRC" "$WORK" \
  --task=text_generation \
  --prefill_lengths=128,1024 \
  --cache_length=4096 \
  --quantization_recipe="$RECIPE" \
  --externalize_embedder=True \
  --use_jinja_template=True \
  --keep_temporary_files=True \
  --bundle_litert_lm=True > "$WORK.log" 2>&1 || echo "export_hf 실패(묶기 단계면 부품으로 계속)"
echo "export elapsed $(( $(date +%s) - start ))s"
if [ -f "$WORK/model.litertlm" ]; then
  cp "$WORK/model.litertlm" "$OUT"
else
  T=$(ls -d "$WORK"/tmp* | head -1)
  PARTS="$WORK-parts"; mkdir -p "$PARTS"
  cp "$T"/*_quantized.tflite "$T"/*.pb "$T"/tokenizer.json "$PARTS"/
  python "$HERE/pack.py" --parts "$PARTS" --out "$OUT"
fi
ls -la "$OUT"; sha256sum "$OUT"

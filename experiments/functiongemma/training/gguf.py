"""기준 GGUF의 메타데이터를 유지하고 학습으로 바뀐 텐서만 교체한다.

같은 converter로 변환해도 공개 GGUF와 토크나이저·RoPE 메타데이터가 달라질 수 있다.
학습 전후 비교에서 변환 차이가 섞이지 않도록 기준 파일을 복사해 텐서 데이터만 바꾼다.
"""
import argparse
import json
from pathlib import Path
import shutil
import sys

from experiments.functiongemma.training.data import ROOT, sha

GGUF_PY = ROOT / "artifacts/device-eval/llama.cpp/gguf-py"
ALLOWED_PREFIXES = ("attn_q", "attn_v")


def replace_tensors(base_path, converted_path, output, allowed=ALLOWED_PREFIXES):
    sys.path.insert(0, str(GGUF_PY))
    from gguf import GGUFReader
    output = Path(output)
    if output.exists():
        raise FileExistsError(output)
    base, converted = GGUFReader(base_path), GGUFReader(converted_path)
    base_tensors = {t.name: t for t in base.tensors}
    converted_tensors = {t.name: t for t in converted.tensors}
    if set(base_tensors) != set(converted_tensors):
        raise ValueError("텐서 이름 집합이 다릅니다")
    replaced = []
    shutil.copyfile(base_path, output)
    with open(output, "r+b") as handle:
        for name, tensor in base_tensors.items():
            other = converted_tensors[name]
            if tensor.tensor_type != other.tensor_type or tuple(tensor.shape) != tuple(other.shape):
                raise ValueError(f"텐서 형식이 다릅니다: {name}")
            if bytes(tensor.data) != bytes(other.data):
                if name.split(".")[-2] not in allowed:
                    raise ValueError(f"학습 대상이 아닌 텐서가 다릅니다: {name}")
                handle.seek(tensor.data_offset)
                handle.write(bytes(other.data))
                replaced.append(name)
    # 결과를 다시 읽어 메타데이터 불변과 교체 범위를 확인한다.
    result = GGUFReader(output)
    def fields(reader):
        return {k: b"".join(bytes(p) for p in f.parts) for k, f in reader.fields.items()}
    if fields(result) != fields(base):
        raise ValueError("메타데이터가 기준 GGUF와 다릅니다")
    for tensor in result.tensors:
        expected = converted_tensors[tensor.name] if tensor.name in replaced else base_tensors[tensor.name]
        if bytes(tensor.data) != bytes(expected.data):
            raise ValueError(f"교체 검증 실패: {tensor.name}")
    manifest = {"base_gguf_sha256": sha(base_path), "converted_gguf_sha256": sha(converted_path),
                "output_sha256": sha(output), "replaced_tensor_count": len(replaced),
                "replaced_kinds": sorted({n.split(".")[-2] for n in replaced}), "metadata_identical_to_base": True}
    Path(str(output) + ".manifest.json").write_text(json.dumps(manifest, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    return manifest


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--base", type=Path, required=True)
    parser.add_argument("--converted", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    print(json.dumps(replace_tensors(args.base, args.converted, args.output), ensure_ascii=False, indent=2))

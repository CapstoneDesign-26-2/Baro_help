"""같은 기기·사례·도구 계약·런타임 조건의 평가만 학습 전후로 비교한다."""
import argparse
from collections import Counter
import json
from pathlib import Path
import re
import statistics


def load_run(path):
    path = Path(path)
    metadata = json.loads((path / "metadata.json").read_text(encoding="utf-8"))
    if not (path / "summary.json").is_file():
        raise ValueError("summary가 없는 미완료 실행은 비교하지 않습니다")
    summary = json.loads((path / "summary.json").read_text(encoding="utf-8"))
    rows = [json.loads(p.read_text(encoding="utf-8")) for p in sorted(path.glob("prediction-*.json"))
            if re.fullmatch(r"prediction-\d+\.json", p.name)]
    if not rows or len({r["id"] for r in rows}) != len(rows):
        raise ValueError("비교할 사례가 없거나 ID가 중복됩니다")
    if summary.get("total") != len(rows) or metadata.get("case_count", len(rows)) != len(rows):
        raise ValueError("평가 결과 파일 수와 전체 분모가 다릅니다")
    if any(r.get("operator_intervention") for r in rows):
        raise ValueError("운영자 개입 결과를 모델 판단 결과와 섞을 수 없습니다")
    return metadata, {r["id"]: r for r in rows}


def metrics(rows):
    rows = list(rows)
    def median(values):
        values = [v for v in values if v is not None]
        return statistics.median(values) if values else None
    timing = [r.get("timings_device", {}) or {} for r in rows]
    rss = [r.get("metrics", {}).get("rss_peak_sampled_kib") for r in rows]
    rss = [v for v in rss if v is not None]
    return {"total": len(rows), "correct": sum(bool(r.get("exact_match")) for r in rows),
            "exact_match_rate": sum(bool(r.get("exact_match")) for r in rows) / len(rows),
            "status_counts": dict(Counter(r["status"] for r in rows)),
            "by_category": {category: {"total": sum(r.get("category", "unspecified") == category for r in rows),
                            "correct": sum(bool(r.get("exact_match")) for r in rows if r.get("category", "unspecified") == category)}
                            for category in sorted({r.get("category", "unspecified") for r in rows})},
            "median_prompt_ms": median(t.get("prompt_ms") for t in timing),
            "median_generation_ms": median(t.get("predicted_ms") for t in timing),
            "median_generated_tokens": median(t.get("predicted_n") for t in timing),
            "rss_peak_sampled_kib": max(rss) if rss else None,
            "median_cpu_percent_one_core": median(r.get("metrics", {}).get("cpu_percent_one_core") for r in rows)}


def compare(before, after):
    bm, br = load_run(before)
    am, ar = load_run(after)
    for key in ("cases_sha256", "contract_sha256", "binary_sha256", "device"):
        if key not in bm or key not in am or bm[key] != am[key]:
            raise ValueError(f"비교 조건 불일치: {key}")
    for key in ("model_ftype", "chat_template", "default_generation_settings"):
        left, right = bm["runtime"].get(key), am["runtime"].get(key)
        # 기본 설정의 model 경로만 다를 수 있다. 다른 생성 설정 차이는 허용하지 않는다.
        if key == "default_generation_settings":
            left, right = dict(left or {}), dict(right or {})
            left.pop("model", None)
            right.pop("model", None)
        if left != right:
            raise ValueError(f"런타임 비교 조건 불일치: {key}")
    if set(br) != set(ar):
        raise ValueError("평가 사례 ID 집합 불일치")
    # 가중치만 다른 비교이므로 사례별 실제 프롬프트도 같아야 한다.
    mismatched = [key for key in br if br[key].get("prompt_sha256") != ar[key].get("prompt_sha256")]
    if mismatched:
        raise ValueError(f"사례별 prompt_sha256 불일치: {mismatched[:3]}")
    changes = [{"id": key, "before_status": br[key]["status"], "after_status": ar[key]["status"],
                "before_raw": br[key].get("raw"), "after_raw": ar[key].get("raw")}
               for key in br if br[key].get("exact_match") != ar[key].get("exact_match")
               or br[key]["status"] != ar[key]["status"] or br[key].get("raw") != ar[key].get("raw")]
    return {"before": metrics(br.values()), "after": metrics(ar.values()), "changed_cases": changes,
            "before_model_sha256": bm["model_sha256"], "after_model_sha256": am["model_sha256"],
            "interpretation_limits": ["합성 보류 데이터이며 최종 독립/실사용 평가가 아님",
                                      "출력이 짧아지면 생성 지연도 줄 수 있음. 토큰 수와 함께 해석",
                                      "메모리는 샘플 관찰값, 발열은 시작 상태·순서·충전 조건의 영향을 받음",
                                      "두 모델의 학습 외 차이가 동일한지는 모델 provenance와 변환 manifest도 확인 필요"]}


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--before", type=Path, required=True)
    parser.add_argument("--after", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    result = compare(args.before, args.after)
    with args.output.open("x", encoding="utf-8") as handle:
        json.dump(result, handle, ensure_ascii=False, indent=2)
    print(json.dumps(result, ensure_ascii=False, indent=2))

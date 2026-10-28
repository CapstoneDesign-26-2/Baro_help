# Baro Help 코드맵

Android 제품 코드는 아직 없다. 현재 개발 하네스와 기기 연결 전 모델 평가 코드가 있다.

## 개발 하네스

| 기능 | 경로·심볼 |
|---|---|
| 공통 작업 규칙 | `AGENTS.md` |
| Claude 규칙/등록 | `.claude/CLAUDE.md`, `.claude/settings.json` |
| Codex 등록 | `.codex/hooks.json` |
| 공통 종료 검사 | `.agents/hooks/finish-check.mjs`, `recordEvent`, `signatureOf` |
| 커밋 제안 형식 | `.agents/hooks/commit-message.mjs`, `inspectCommitProposals` |
| 절차 원본 | `.agents/skills/*/SKILL.md` |
| 실제 Codex 발견 상태 조회 | `.agents/hooks/inspect-codex-hooks.mjs` |
| 회귀 검사 | `.agents/hooks/commit-message.test.mjs`, `.agents/hooks/finish-check.test.mjs` |

## 공통 평가와 FunctionGemma

| 기능 | 경로·심볼 |
|---|---|
| 공통 도구·사례 계약 | `benchmarks/korail/contracts/tools.json`, `case.schema.json`, `cases/dev.jsonl` |
| 사례/정답 검증·입력 분리·채점 | `benchmarks/korail/scoring/evaluator.py`: `load_suite`, `make_request`, `validate_calls`, `score_calls` |
| 모델별 네이티브 출력 파서 | `experiments/functiongemma/python/parser.py`: `parse_calls` |
| 모델별 프롬프트·추론 | `experiments/functiongemma/python/model.py`: `build_messages`, `MockReplay`, `TransformersBackend` |
| 실행·결과 집계 | `experiments/functiongemma/python/run_eval.py`: `main`, `summarize` |
| 개발 입력·고정 응답·설정 | `benchmarks/korail/cases/dev.jsonl`, `experiments/functiongemma/fixtures/mock-predictions.json`, `configs/baseline.json` |
| 파서·채점·CLI 회귀 검사 | `experiments/functiongemma/tests/test_foundation.py` |

현재는 상태를 제공받아 다음 동작 하나를 평가한다. Android 실행·학습·모델 성능 측정 결과는 아직 없다.

## 코드 → 문서 역방향 매핑

| 변경 경로 | 갱신 문서 |
|---|---|
| `.agents/hooks/finish-check.mjs`, `commit-message.mjs` | `docs/harness.md`, 검증 지침, 엣지맵 |
| `.codex/hooks.json`, `.claude/settings.json`, `inspect-codex-hooks.mjs` | `docs/harness.md`, 엣지맵 |
| `.agents/skills/prepare-commit/`, Claude 래퍼 | `AGENTS.md`, `docs/harness.md` |
| 하네스 테스트 | 검증 지침 |
| `benchmarks/korail/` 계약·채점·사례 | 공통 평가 README, 엣지맵, 검증 지침 |
| `experiments/functiongemma/` 파서·추론·CLI·설정 | 실험 README, 이 코드맵, 엣지맵, 검증 지침 |
| 평가 구현 범위 변경 | `guide/overview.md`, `reference/functiongemma-evaluation.md` |
| 제품 코드 신규 도입 | 개요·이 코드맵·엣지맵·검증 지침에 실제 계약/심볼 추가 |

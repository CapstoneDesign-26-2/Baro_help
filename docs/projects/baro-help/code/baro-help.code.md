# Baro Help 코드맵

Android 제품 APK는 아직 없다. 개발 하네스·PC 평가 코드와 갤럭시 내부 네이티브 추론·감독형 앱 조작 평가 코드가 있다.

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

현재는 상태를 제공받아 다음 동작 하나를 평가한다. PC Transformers 실측·학습은 아직 없다.

## 갤럭시 네이티브 평가와 감독형 조작

| 기능 | 경로·심볼 |
|---|---|
| 고정 런타임·모델 조건 | `experiments/functiongemma/configs/device.json` |
| Windows NDK 빌드·전송 | `experiments/functiongemma/device/setup-device.ps1` |
| ADB·탭 내부 추론·계측 | `device/runtime.py`: `Adb`, `launch`, `infer`, `Monitor`, `pss`, `thermal` |
| CLI·개입 분리·실기기 계약 확장 | `device/run.py`: `main`, `run_case`, `device_contract` |
| 실제 UI 실행·전후 조건 검사 | `device/korail.py`: `snapshot`, `tap`(결과 카드 `result_card` 순서 선택 포함), `execute`(예약은 `stop_before` 버튼 확인 후 정지) |
| 관찰 기반 조회 예시 | `device/examples/*-request.json`, `*-recipe.json` |
| 계측 파싱·조작 경계 검사 | `experiments/functiongemma/tests/test_device.py` |

위 `device/` 경로는 `experiments/functiongemma/` 기준이다. 실기기 기본 모델 판단과 감독형 역 선택·조회 화면을 확인했다. 결과 카드는 접근성 글자가 없어 순서로만 누르고, 누른 뒤 아래 시트의 열차 이름으로 확인한다. `바로 예매`·`예매`는 좌석을 잡으므로 누르지 않는다. 결제 직전 흐름은 미검증이다.

## FunctionGemma 튜닝

| 기능 | 경로·심볼 (`experiments/functiongemma/` 기준) |
|---|---|
| 분할된 합성 데이터 생성·검증 | `training/data.py`: `generate`, `make_case`, `make_case_v2`, `make_case_v3`, `templates_v3`, `candidates_v3`, `contract_for`, `excluded_sentences`, `load_rows` (`--version v1/v2/v2b/v3`) |
| v3 외부 학습 문장 틀(별도 에이전트 작성) | `training/templates-v3.json` |
| 응답 전용 LoRA 학습·저장 | `training/train.py`: `encode_case`, `completion_loss`, `run` |
| 로컬 원본/학습 모델 보류 평가 | `training/evaluate.py`: `evaluate` |
| 같은 실기기 조건의 전후 비교 | `training/compare.py`: `load_run`, `metrics`, `compare` |
| 기준 GGUF 메타데이터 유지·학습 텐서 교체 | `training/gguf.py`: `replace_tensors` |
| 고정 학습 설정·의존성 | `configs/tuning-v1.json`, `configs/tuning-v3.json`(토큰 상한만 1536), `requirements-train.txt` |
| 데이터 분리·손실·adapter 갱신 검사 | `tests/test_tuning.py` |

2026-10-29 1·2차 학습·PC 평가·탭 시험을 실행했다(산출물은 Git 제외). 탭용 GGUF는 원본 GGUF에 학습 텐서(`attn_q`/`attn_v`)만 교체한 파일이며 `training/gguf.py`가 메타데이터 불변을 검사한다. device start의 `--model-name`, suite의 `--cases`/`--partition`으로 모델·보류 데이터를 지정할 수 있다.

## FunctionGemma 4차 테스트

| 기능 | 경로·심볼 (`experiments/functiongemma/` 기준) |
|---|---|
| 비교군 실행·채점·통계 | `v4/run.py`: `infer`, `build_sets`, `state_variants`, `arm_calls`, `score`, `wilson`, `mcnemar`, `evaluate` |
| 규칙 판단·후처리 | `v4/rules.py`: `decide`, `postprocess`, `stations`, `parse_date`, `parse_time`, `parse_passengers`, `missing_fields` |
| 입력 잡음 L1~L3 | `v4/noise.py`: `apply` |
| 검사 | `tests/test_v4.py` |

PC 실행은 탭과 같은 llama.cpp 커밋의 Windows 빌드(`artifacts/device-eval/llama.cpp/build-win/`, Git 제외)를 쓴다. 봉인 시험 세트·실행 결과는 `artifacts/functiongemma/test-v4/`(Git 제외). 4차 결과는 커밋 `a149bbe`의 규칙으로 만들었다. 이후 `v4/rules.py`는 5차 개발 데이터로 보완했다.

## FunctionGemma 5차 테스트

| 기능 | 경로·심볼 (`experiments/functiongemma/` 기준) |
|---|---|
| 탭 실행·비교군·시나리오 집계 | `v5/run.py`: `build_sets`, `selected_variant`, `run_models`, `arm_calls`, `scenarios`, `evaluate` |
| 열차 고름(selected)·시각·열차 이름 규칙 | `v5/rules.py`: `decide`, `postprocess`, `select_candidate`, `spoken_time` |
| 검사 | `tests/test_v5.py` |

탭 llama-server를 60문항마다 다시 띄운다(같은 세션에서 상주 메모리가 늘어난다). 봉인 시험 세트·실행 결과는 `artifacts/functiongemma/test-v5/`(Git 제외).

## 코드 → 문서 역방향 매핑

| 변경 경로 | 갱신 문서 |
|---|---|
| `.agents/hooks/finish-check.mjs`, `commit-message.mjs` | `docs/harness.md`, 검증 지침, 엣지맵 |
| `.codex/hooks.json`, `.claude/settings.json`, `inspect-codex-hooks.mjs` | `docs/harness.md`, 엣지맵 |
| `.agents/skills/prepare-commit/`, Claude 래퍼 | `AGENTS.md`, `docs/harness.md` |
| 하네스 테스트 | 검증 지침 |
| `benchmarks/korail/` 계약·채점·사례 | 공통 평가 README, 엣지맵, 검증 지침 |
| `experiments/functiongemma/` 파서·추론·CLI·설정 | 실험 README, 이 코드맵, 엣지맵, 검증 지침 |
| `experiments/functiongemma/device/`, `configs/device.json`, `tests/test_device.py` | 실기기 실행 안내, `guide/device-evaluation.md`, 이 코드맵, 엣지맵, 검증 지침 |
| `experiments/functiongemma/training/`, `configs/tuning-v1.json`, `requirements-train.txt`, `tests/test_tuning.py` | 학습 실행 안내, `guide/functiongemma-tuning.md`, 이 코드맵, 엣지맵, 검증 지침 |
| `experiments/functiongemma/v4/`, `tests/test_v4.py` | `guide/functiongemma-tuning.md`, 4차 계획·보고서, 이 코드맵, 엣지맵, 검증 지침 |
| `experiments/functiongemma/v5/`, `tests/test_v5.py` | `guide/functiongemma-tuning.md`, 5차 계획·보고서, 이 코드맵, 엣지맵, 검증 지침 |
| 평가 구현 범위 변경 | `guide/overview.md`, `reference/functiongemma-evaluation.md` |
| 제품 코드 신규 도입 | 개요·이 코드맵·엣지맵·검증 지침에 실제 계약/심볼 추가 |

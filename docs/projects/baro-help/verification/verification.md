# 검증 지침

| 계층 | 명령 | 성공 기준 |
|---|---|---|
| Unit | `node --test .agents/hooks/commit-message.test.mjs` | 실패 0, 정상/누락/분류/중복 사례 확인 |
| Integration | `node --test .agents/hooks/finish-check.test.mjs` | 두 어댑터 경로·입출력·형식 보완 순서·진단 기록 확인 |
| 평가 Unit/CLI Integration | `.venv-functiongemma/bin/python -m unittest discover -s experiments/functiongemma/tests -v` | 파서·계약·정답 유출 방지·오류 분모·출력 보존 검사 통과 |
| PC 평가 CLI | `.venv-functiongemma/bin/python -m experiments.functiongemma.python.run_eval --backend mock` | 10개 개발 예시의 correct 8, incorrect 1, contract_error 1. 모델 성능 증거가 아님 |
| 보조 | `node --check .agents/hooks/finish-check.mjs` 및 `git diff --check` | 종료 코드 0 |
| 호스트 발견 | `node .agents/hooks/inspect-codex-hooks.mjs` | 루트 Stop 정의가 발견되고 errors 없음. 신뢰 여부는 별도로 보고 |
| 실제 호스트 E2E | 수동 | /hooks에서 정의 검토·신뢰 후 불완전한 제안에 형식 피드백, 올바른 제안 종료, 이벤트 기록 확인 |
| 실기기 계측/실행기 Unit | Windows: `$env:PYTHONUTF8='1'` 후 `.venv-functiongemma\Scripts\python.exe -m unittest discover -s experiments/functiongemma/tests -v` | 기존 평가 회귀와 CPU·발열 파싱, 결제 차단, 요소 모호함·예약 조건 검사 통과 |
| Android 추론 Integration | `python -m experiments.functiongemma.device.run --serial <실제-serial> smoke` 및 `suite` | 실제 기기 내부 추론·원문·오류를 기록. suite의 정답률 자체를 프로그램 통과 기준으로 강제하지 않음 |
| 코레일톡 감독형 App(E2E) | device README의 `step`/`operator` | 실제 역 선택·조회 화면과 개입 기록 확인. 결제 직전 전체 흐름은 미검증 |
| 튜닝 준비 Unit | PYTHONUTF8=1 후 `.venv-functiongemma-train\Scripts\python.exe -m unittest discover -s experiments/functiongemma/tests -q` | 57개 통과(2026-10-30 5차). 처음 36개. 실제 원본 없이 임의 소형 모델에서 응답 loss와 LoRA 갱신을 확인 |
| 학습 Integration | `training/README.md`의 train 명령 | 원본 접근 성공·training_completed=true·adapter/merged 저장 필요. 2026-10-29 `train-01` 통과 |
| 4차 비교 평가 | `python -m experiments.functiongemma.v4.run --sets dev` 후 `--sets sealed` | 개발 실행 후 코드 hash 동결, 봉인 세트 1회. 비교군별 분모 84 유지. PC llama.cpp는 탭 대리이며 탭 실행은 별도 |
| 5차 탭 비교 평가 | `python -m experiments.functiongemma.v5.run --serial <serial> --sets dev` 후 `--sets sealed` | 탭에 `tuned-v2b.gguf`·`tuned-v3.gguf` 필요. 봉인 세트를 열기 전 hash 기록, 비교군 4개 분모 유지, 시나리오 완주율 |
| 실제 앱 예매 시나리오 | device `step --request/--recipe` 4턴(`test-v5/app/`) | 모델 정답일 때만 실행. 결과 카드 누른 뒤 열차 이름 확인, `바로 예매`는 `stop_before`로 누르지 않음 |
| 튜닝 전후 평가 | training evaluate 및 device step/suite/compare | 동일 보류 데이터와 모델 provenance·런타임 조건에서 비교. 1차 모델 재실행의 prompt hash·원문 재현을 먼저 확인한다. PC holdout, 탭 route/search, 탭 holdout suite·compare 실행. 2차 튜닝 후보 선택은 개발 평가만, 최종 시험(v2 holdout)은 1회만 |

Python 환경 생성·의존성 설치는 실험 README를 따른다. 초기 PC 작업 검증에는 프로젝트 외부 임시 venv를 사용했다. PC Transformers 추론은 아직 미검증이다. 2026-10-28 Windows Python 3.14.0 가상환경에서 회귀 검사를 실행하고, SM-X520 Android 16에서 네이티브 추론·계측과 감독형 역 선택·조회 화면을 확인했다. 상세 조건은 당일 보고서를 따른다. 제품 APK의 Unit/Integration/App(E2E) 명령은 미정의다. 네이티브 평가를 제품 APK 검증이나 전체 예약 성공으로 기록하지 않는다.

- 실행하지 않은 계층은 사유와 함께 미검증으로 남긴다.
- 직접 JSON을 전달한 검사와 실제 Claude/Codex Stop 이벤트를 구분한다.
- Linux 경로는 미검증이다. Windows 테스트는 subprocess까지 UTF-8을 적용하도록 PYTHONUTF8 환경 변수를 사용한다.
- 테스트는 임시 Git 저장소만 사용하며 실저장소를 커밋하지 않는다.

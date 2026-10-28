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

Python 환경 생성·의존성 설치는 실험 README를 따른다. 이번 작업 검증에는 프로젝트 외부 임시 venv를 사용했다. 실제 모델 추론은 선택 의존성과 모델이 필요하며 아직 미검증이다. Android 제품 Unit/Integration/App(E2E) 명령은 미정의다. PC 평가 및 하네스 테스트를 실기기 동작 검증으로 기록하지 않는다.

- 실행하지 않은 계층은 사유와 함께 미검증으로 남긴다.
- 직접 JSON을 전달한 검사와 실제 Claude/Codex Stop 이벤트를 구분한다.
- Windows/Linux 및 실제 기기 앱 동작은 현재 미검증이다.
- 테스트는 임시 Git 저장소만 사용하며 실저장소를 커밋하지 않는다.

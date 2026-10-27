# 검증 지침

| 계층 | 명령 | 성공 기준 |
|---|---|---|
| Unit | `node --test .agents/hooks/commit-message.test.mjs` | 실패 0, 정상/누락/분류/중복 사례 확인 |
| Integration | `node --test .agents/hooks/finish-check.test.mjs` | 두 어댑터 경로·입출력·형식 보완 순서·진단 기록 확인 |
| 보조 | `node --check .agents/hooks/finish-check.mjs` 및 `git diff --check` | 종료 코드 0 |
| 호스트 발견 | `node .agents/hooks/inspect-codex-hooks.mjs` | 루트 Stop 정의가 발견되고 errors 없음. 신뢰 여부는 별도로 보고 |
| 실제 호스트 E2E | 수동 | /hooks에서 정의 검토·신뢰 후 불완전한 제안에 형식 피드백, 올바른 제안 종료, 이벤트 기록 확인 |

제품 Unit/Integration/App(E2E) 검증 명령은 미정의다. 하네스 테스트를 제품 검증 통과로 기록하지 않는다.

- 실행하지 않은 계층은 사유와 함께 미검증으로 남긴다.
- 직접 JSON을 전달한 검사와 실제 Claude/Codex Stop 이벤트를 구분한다.
- Windows/Linux 및 실제 기기 앱 동작은 현재 미검증이다.
- 테스트는 임시 Git 저장소만 사용하며 실저장소를 커밋하지 않는다.

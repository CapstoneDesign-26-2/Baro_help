# 검증 지침

## 개발 하네스

| 계층 | 명령 | 성공 기준 |
|---|---|---|
| Unit | `node --test .agents/hooks/commit-message.test.mjs` | 실패 0, 정상/누락/분류/중복 사례 확인 |
| Integration | `node --test .agents/hooks/finish-check.test.mjs` | 두 어댑터 경로·입출력·형식 보완 순서·진단 기록 확인 |
| 보조 | `node --check .agents/hooks/finish-check.mjs` 및 `git diff --check` | 종료 코드 0 |
| 호스트 발견 | `node .agents/hooks/inspect-codex-hooks.mjs` | 루트 Stop 정의가 발견되고 errors 없음. 신뢰 여부는 별도로 보고 |
| 실제 호스트 E2E | 수동 | /hooks에서 정의 검토·신뢰 후 불완전한 제안에 형식 피드백, 올바른 제안 종료, 이벤트 기록 확인 |

- 테스트는 임시 Git 저장소만 사용하며 실저장소를 커밋하지 않는다.
- 직접 JSON을 전달한 검사와 실제 Claude/Codex Stop 이벤트 전달을 구분한다. 신뢰 설정은 자동 승인하지 않는다.
- 기존 FunctionGemma 평가·튜닝·기기 검증 명령과 결과는 `seojin` 브랜치(분리 기준 `86d66c3`)에서 확인한다. 해당 명령을 main에서 실행하거나 제품 검증으로 해석하지 않는다.

## 문서·프로토타입 보관

- 문서의 상대 링크가 현재 파일을 가리키는지, 제외한 실험 경로를 현재 실행 안내로 남기지 않았는지 확인한다.
- 프로토타입의 원본·사본 SHA-256을 `Get-FileHash -Algorithm SHA256 -LiteralPath <파일>`로 비교한다. 기준 해시는 [프로토타입 README](../reference/prototype/README.md)에 기록한다.
- 브라우저에서 HTML이 표시되는 것과 시나리오 상호작용, Android 앱 동작은 각각 별도 검증이다. 원본 해시 일치만으로 화면 동작을 통과 처리하지 않는다.

## Android 제품

제품 앱·빌드 구성이 없어 검증 명령 미정의(Unit / Integration / App E2E)다. 스택·실행 계약을 정한 뒤 계층별 명령과 수용기준을 추가한다. 모델 실행·접근성 정보 읽기·오버레이·음성 등은 실제 지원 기기에서 검증해야 한다.

실행하지 않은 계층은 사유와 함께 미검증으로 남긴다. 프로토타입 시연이나 과거 실험 결과를 제품 APK 검증으로 기록하지 않는다.

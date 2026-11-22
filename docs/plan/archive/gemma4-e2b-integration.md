# Gemma 4 E2B 통합 검토 계획

## 의도
- PR #7을 현재 브랜치에서 검토·자동 검증하고, 필요한 보완과 사용자 실기기 검증 뒤 후속 수정까지 포함한 통합 PR을 main에 병합한다.
- 사용자 지시(2026-11-09): 실기기 동작 검증은 사용자가 수행한다. 화면 정보가 필수인 경우에만 이유를 알린 뒤 캡처한다.

## 건드리는 대상 (edges에서 인용)
| 대상 | 소유권(A표) | 연관해서 볼 것(B표) | 충돌 주의(C표) |
|---|---|---|---|
| 요청 해석 | `TripInterpretationEngine`의 반환값: “앱은 미언급 null과 명시 무관을 구분하고 검증·기본값 확인·실행을 맡는다.” | “요청 해석 계약”: 대체 구현·release 미연결 구현·세션 조건 수집·AI 담당 구현 | “대체 해석은 지정한 응답/응답표만 반환하며 자연어·날짜 해석 품질을 입증하지 않는다.” |
| 엔진 구성 | “도움 세션 상태·전이”: `HelpSessionController`가 유일한 소유자 | “새 해석·OCR·TTS 계약”: `AppComponents`·`AppContainer`·양 빌드 팩토리·대체 엔진·Unit/기기 테스트 | “Gemma 4 E2B + LiteRT, ML Kit OCR, 최소 사양 S23은 팀·팀장 결정이다.” 실측 완료를 뜻하지 않음 |
| SDK·의존성 | “SDK 경로·JDK 경로·에뮬레이터”: 개발자 로컬 환경 | “Android 빌드 도구·SDK·UI 버전”: Wrapper 체크섬·JDK/AGP/Kotlin 호환·검증 명령 | 기존 minSdk 23 설명과 PR의 24 상향 기록 정합성 확인 |

## 수용기준 (verification에서 지목)
- [x] Unit: `:app:testDebugUnitTest`, 130개 실패/오류/생략 0.
- [x] Integration: `:app:assembleDebug :app:assembleRelease :app:lintDebug :app:assembleDebugAndroidTest`, 성공·Lint 오류 0/경고 16.
- [x] Integration/기기: API 36 에뮬레이터에서 `TripJsonTest` 6개 통과. 사용자 기기의 앱·모델을 삭제하는 전체 connected 테스트는 실행하지 않았다.
- [ ] App(E2E): 사용자가 모델 준비·글 요청·추가 답변·취소 후 재요청·코레일톡 연결을 확인. 에이전트는 성공으로 대리 기록하지 않는다.
- [x] `git diff --check`, 엔진 계약·취소·실패·시간 제한·개인정보·문서 정합성 검토. 발견 사항은 [리뷰 기록](../../reports/2026-11-09.md)에 남겼다. 수정을 완료했다는 뜻은 아니다.
- 미정의 계층: 엔진 구현 Unit·Integration 일반 명령 및 코레일톡 정상 흐름 자동 E2E는 verification에서 미정의. 위 제품 계층과 개별 파서 테스트로 구분한다.

## 작업 조각 (= 커밋 후보, 최종 경계는 prepare-commit이 재판단)
1. PR 코드를 fast-forward로 가져와 계약·소비부·문서 검토.
2. 제품 자동 검증 후 review skill로 발견 사항과 병합 가능 여부 정리.
3. 보완 사항과 사용자 실기기 관찰을 기록하고, 후속 수정까지 포함한 통합 PR을 병합한 뒤 기존 PR을 정리.

## 미해결·확인 필요
- PR에 보고된 첫 로딩의 8초 초과와 인원·역 방향 오해석이 기존 계약과 데모에 미치는 영향. debug 모델 경로의 해석 제한은 20초로 늘렸지만 정확도 문제는 남아 있다.
- 갤탭 모델 배치와 실제 요청·코레일톡 진입은 확인했다. S23의 메모리·지연과 예약 완료 팝업까지의 전체 흐름은 미확인.

## 2026-11-09 시간 선택 반복 보완
- 의도: 사용자에게 제공한 `09:00 이후`·`시간은 상관없어요` 버튼을 선택했을 때 `departureAfter`를 확정해 같은 질문이 반복되지 않게 한다.
- 소유권·연관: edges A표의 새 요청 해석값은 `TripInterpretationEngine` 반환값이며 앱은 검증한다. B표의 요청 해석 계약은 세션 조건 수집과 연결된다. 두 선택지와 다른 문구는 기존 모델 해석으로 보낸다.
- [x] Unit·빌드·Lint: verification의 Android 제품 계층 명령 통과(Unit 132개, Lint 오류 0).
- [x] Integration: API 36 에뮬레이터의 `TripJsonTest` 7개 통과. 실제 모델을 다시 호출하지 않는 분기는 소스 경로로 확인했으며 모델 기기 호출은 사용자 검증 대기.
- [x] App(E2E), 시간 질문 한정: 수정 APK를 갤탭 SM-X520에 18:12 설치했고 모델 파일 보존을 확인했다. 사용자가 시간 버튼 뒤 다음 단계로 넘어감을 확인했다. 전체 코레일톡 흐름의 자동 명령은 미정의.

## main 병합 전 파서 경계 보완
- 의도: 리뷰 기록의 P1(알 수 없는 선택 enum이 미지정으로 바뀌어 기본값 적용)·P2(소수 승객 수가 정수로 잘림)를 막고, 팀원 PR #7을 포함한 통합 결과를 PR로 main에 반영한다.
- 소유권·연관: edges A표 “새 요청 해석값”은 엔진 반환값이며 앱이 미언급 null과 명시 무관을 구분한다. B표 “요청 해석 계약”은 세션 조건 수집·AI 구현과 연결된다. C표의 대체 엔진 테스트는 실제 자연어 품질 증거가 아니다. 원본 모델 출력은 수정하지 않는다.
- [x] Unit/Integration: `:app:testDebugUnitTest :app:assembleDebug :app:assembleRelease :app:lintDebug :app:assembleDebugAndroidTest` 성공. Unit 133개 실패·생략 0, Lint 오류 0.
- [x] Integration/파서: API 36 에뮬레이터 `TripJsonTest` 9개 통과. 잘못된 enum은 `unresolved`에 남아 기본값 확인으로 넘어가지 않고, 소수·문자열·범위 초과 승객 수는 확정되지 않으며 정상 정수·누락 키는 유지된다.
- [x] App(E2E) 범위 기록: 사용자 SM-X520 확인은 결과 카드·열차·좌석·예매 직전까지다. 파서의 새 오류 입력을 실기기에서 다시 입력하는 자동 명령은 미정의이며 합성 파서 검증과 구분한다.
- 작업 조각: 두 파서 경계와 회귀 사례 → 제품·에뮬레이터 검증 → 문서 정합성 확인 → 통합 PR Squash 병합 및 기존 #7 정리.

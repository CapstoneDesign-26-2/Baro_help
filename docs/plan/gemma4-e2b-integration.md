# Gemma 4 E2B 통합 검토 계획

## 의도
- PR #7을 현재 브랜치에서 검토·자동 검증하고, 필요한 보완과 사용자 실기기 검증 뒤 기존 PR을 main에 병합한다.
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
- [x] `git diff --check`, 엔진 계약·취소·실패·시간 제한·개인정보·문서 정합성 검토. 발견 사항은 [리뷰 기록](../reports/2026-11-09.md)에 남겼다. 수정을 완료했다는 뜻은 아니다.
- 미정의 계층: 엔진 구현 Unit·Integration 일반 명령 및 코레일톡 정상 흐름 자동 E2E는 verification에서 미정의. 위 제품 계층과 개별 파서 테스트로 구분한다.

## 작업 조각 (= 커밋 후보, 최종 경계는 prepare-commit이 재판단)
1. PR 코드를 fast-forward로 가져와 계약·소비부·문서 검토.
2. 제품 자동 검증 후 review skill로 발견 사항과 병합 가능 여부 정리.
3. 보완이 필요하면 근거와 수정안을 사용자에게 보고하고, 사용자 실기기 확인 후 기존 PR 병합.

## 미해결·확인 필요
- PR에 보고된 첫 로딩의 8초 초과, 인원·역 방향 오해석이 기존 계약과 데모에 미치는 영향.
- 갤탭 모델 배치와 실제 해석·메모리·지연은 사용자 검증 전 미확인.

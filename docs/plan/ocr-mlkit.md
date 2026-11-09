# ML Kit OCR 최소 엔진 계획

## 의도

2026-11-09 데모 준비를 위해 제안 v1 계약의 Bitmap → 원문·줄 좌표 엔진을 구현한다. 앱 캡처·주입·코레일 조작은 제외한다. 기존 EngineResult와 ScreenBounds를 재사용하며 ML Kit 한국어 번들 16.0.1을 사용한다.

## 연관·소유권

baro-help.edges.md 인용:
- A: 실제 기기 화면·접근성 트리·음성 | 사용자 기기·외부 앱·사용자 | 제품 수집·보관·외부 전송 계약은 미정이다. 개인정보를 진단 로그나 외부 도구로 무심코 전송하지 않는다.
- B: 엔진 계약(`AssistantEngine` 등) | 대체 구현·release 미연결 구현·세션의 제안 검사·모델 담당자 합의 | 세 구현이 같은 계약을 따라야 한다.
- C: 테스트 화면의 흐름 성공은 외부 앱 지원, 실제 음성·OCR·모델 품질의 성공이 아니다.
- OCR 내부 복사본 수명은 엣지 미기재 — 구현과 함께 기록한다. 입력은 호출자가 소유하고 recycle하지 않는다. 취소 후 늦은 결과를 전달하지 않는다.

## 수용기준

verification.md의 엔진 Unit·Integration은 검증 명령 미정의다. 이번 변경은 Android 제품 검증과 추가 기기 테스트로 확인한다.
- [x] Unit: :app:testDebugUnitTest — 기존 회귀.
- [x] Integration: :app:assembleDebug :app:assembleRelease :app:lintDebug :app:assembleDebugAndroidTest.
- [x] 기기: :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.barohelp.app.ocr.MlKitOcrEngineTest — frameId, 빈 이미지, 한국어·좌표, 취소·입력 소유권.
- [ ] App(E2E): 코레일 실화면 글자·좌표 대조는 캡처·앱 연결 후 수동 확인. 이번 단계 미검증.
- [ ] 문서: 상대 링크와 git diff --check.

## 작업 조각

1. 계약 자료형과 ML Kit 구현, 번들 의존성.
2. 기기 검증과 앱 담당 인계 문서, 코드맵·소유권·검증 동기화.

## 미해결

계약 자료형과 새 의존성은 팀장 PR 리뷰 대상이다. 승인 전 커밋·push하지 않는다. S23+에서 예비 검증하며 S23 최종 검증은 별도다. 정확도·성능·실화면 통합 완료를 보장하지 않는다.

## 실행 상태

구현·기기 테스트 작성 완료. 에이전트 Gradle 실행은 소켓 생성 오류로 컴파일 전 실패했으므로 당시 자동 검증과 기기 검증은 미완료였으며 후속 성공 결과는 아래에 기록한다. 입력 수명·취소·앱 영역 미변경을 소스 review로 확인했으며 반복 요청 자원 사용은 기기 검증에 남긴다. 코드맵 역방향 매핑에 따라 연결 안내·개요·기술 방향·아키텍처·코드맵·엣지·검증·README를 동기화했다.

후속 검증: 사용자 빌드 성공과 Unit 40개, Lint 오류 0·경고 11개를 로컬 보고서로 확인했다. S23+에서 adb instrumentation으로 위 OCR 테스트 클래스 3개를 실행해 통과했다. Gradle connected 명령 자체 대신 동일 테스트 APK·runner·클래스를 직접 실행한 결과다. 코레일 실화면 검증은 아직 남아 있다.

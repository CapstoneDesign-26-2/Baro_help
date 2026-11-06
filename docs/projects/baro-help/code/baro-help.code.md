# Baro Help 코드맵

`android/`에 본 앱의 Kotlin·Compose 뼈대가 있다. 개발 빌드에서 요청부터 테스트 화면의 안내·대신 누르기까지 한 흐름이 동작하며, 실제 음성 인식·OCR·AI는 대체 구현이다. FunctionGemma 실험은 커밋 `86d66c3`에서 확인한다.

## Android 본 앱

| 기능 | 경로·심볼 |
|---|---|
| 단일 app 프로젝트·저장소 | `android/settings.gradle.kts`, `android/build.gradle.kts` |
| 빌드 도구·UI 의존성 버전 | `android/gradle/libs.versions.toml`, `android/gradle/wrapper/gradle-wrapper.properties` |
| 빌드 진입·배포 체크섬 | `android/gradlew`, `android/gradlew.bat`, `android/gradle/wrapper/gradle-wrapper.jar` |
| JVM·AndroidX 설정 | `android/gradle.properties` |
| 앱 식별자·SDK·JVM 타깃·Compose 활성화 | `android/app/build.gradle.kts` |
| 런처 Activity·접근성 서비스 선언 | `android/app/src/main/AndroidManifest.xml`(추가 민감 권한 없음), `res/xml/accessibility_service_config.xml` |
| 앱 이름·화면 문구·창 테마·임시 아이콘 | `android/app/src/main/res/values/strings.xml`, `values/themes.xml`, `drawable/ic_launcher.xml` |

아래 경로는 `android/app/src/` 기준이며 패키지 `com/barohelp/app/`를 생략한다.

| 기능 | 경로·심볼 |
|---|---|
| 앱 구성·수동 주입·빌드별 묶음 | `main/.../BaroHelpApplication.kt`: `AppContainer`, `AppComponents`, `DevTools`, `DevScenario` |
| Activity 진입·전면 상태 | `main/.../MainActivity.kt` |
| 시작·설정 화면과 공용 버튼 | `main/.../ui/BaroHelpApp.kt`: `BaroHelpApp`, `Palette`, `failureMessage`; 투명 테마 `res/values/themes.xml`: `Theme.BaroHelp.Panel` |
| 패널(입력·질문·확인·모드·결과) | `main/.../ui/HelpPanel.kt`: `PanelFrame`, `PanelContent` |
| 도움 세션 전이·취소·진척 확인 | `main/.../session/HelpSessionController.kt`: `begin`, `submitText`, `interpretText`, `collectConditions`, `confirmPlan`, `chooseMode`, `stop`, `assist`, `guide`, `act`; `session/HelpSessionState.kt`: `HelpSessionState`, `FailureReason` |
| STT와 공통 엔진 결과 | `main/.../engine/SpeechRecognitionEngine.kt`: `SpeechEvent`; `engine/EngineResult.kt` |
| 앱 조건 검사·질문·확인·조회 시각 | `main/.../session/TripConditionPolicy.kt`: `question`, `summary`, `plan`, `queryTime`, `QueryTime` |
| 앱 규칙·단계·표시값 | `main/.../session/HelpFlowRules.kt`: `HelpFlowRules`, `RuleDecision`, `HelpStep`, `HelpMode`, `ExpectedChange`, `ConditionQuestion`, `ConfirmedPlan` |
| 새 요청 해석 전용 계약·조건 | `main/.../engine/TripInterpretationEngine.kt`: `TripInterpretationEngine`, `TripInterpretationRequest`, `TripInterpretation`, `TripConditions`, `PassengerCounts`, `TrainType`, `CabinClass`, `SeatPosition`, `SeatDirection` |
| OCR·음성 출력 계약 | `main/.../engine/OcrEngine.kt`: `OcrRequest`, `OcrResult`, `OcrLine`; `engine/SpeechOutputEngine.kt`: `speak` |
| 새 경계의 개발 대체 구현 | `debug/.../dev/FakeIntegrationEngines.kt`: `FakeTripInterpretationEngine`, `FakeOcrEngine`, `FakeSpeechOutputEngine`; `test/.../dev/FakeIntegrationEnginesTest.kt`, `androidTest/.../EngineComponentsTest.kt` |
| 세션의 화면 경계·관찰값 | `main/.../accessibility/ScreenGateway.kt`: `ScreenGateway`, `TapResult`; `accessibility/ScreenObservation.kt`: `findUnique`, `TargetRef` |
| 접근성 읽기·탭·대상 필터 | `main/.../accessibility/AccessibilityScreenGateway.kt`: `refresh`, `tap`, `activeTargetRoot` |
| 서비스 수명·이벤트·주기 읽기 | `main/.../accessibility/BaroAccessibilityService.kt` |
| B 버튼·강조·안내 카드·토스트 창 | `main/.../overlay/OverlayController.kt`: `render`, `removeAll`; `overlay/OverlayViews.kt`: `HelpButtonView`, `SpotlightView`, `OverlayCard` |
| 개발 빌드 구성·대체 엔진 | `debug/.../AppComponentsFactory.kt`: `createAppComponents`; `debug/.../dev/FakeEngines.kt`: `FakeSpeechRecognitionEngine`; `dev/TestTripReplies.kt`: 개발용 고정 해석 응답; `dev/TestTargetRules.kt`: `TestTargetRules`, `TestTargetLabels` |
| 개발용 테스트 화면 | `debug/.../dev/TestTargetActivity.kt`, `debug/AndroidManifest.xml` |
| release 미연결 구성 | `release/.../AppComponentsFactory.kt` |
| Unit 테스트 | `test/.../session/HelpSessionControllerTest.kt`, `test/.../dev/FakeEnginesTest.kt`, `test/.../accessibility/ScreenObservationTest.kt`, `test/.../session/TripConditionPolicyTest.kt`, `test/.../dev/TestTargetRulesTest.kt` |
| 화면-세션 연결 테스트 | `androidTest/.../HelpFlowTest.kt` |

전체 구조와 요청 흐름 설명은 `docs/projects/baro-help/guide/architecture.html`에 있다.

앱 ID/namespace는 `com.barohelp.app`이다. 인터페이스는 구현을 교체할 엔진·화면 경계에만 둔다. `AppComponents`와 `AppContainer`에 `tripInterpreter`·`ocr`·`speechOutput`을 준비했다. 요청 해석은 세션에 연결했고 기존 `AssistantEngine`·`FakeAssistantEngine`을 제거했다. 화면 단계는 `AppComponents.rules`가 결정한다. OCR·TTS의 실제 소비부는 후속이다. 개발용 해석 응답표는 서울→부산과 다음날을 고정하며 범용 파서가 아니다. 테스트 화면은 총인원·도착역·정해진 시각만 재현하므로 실제 날짜·유형별 인원·열차·좌석 검증을 대표하지 않는다. OCR의 `ScreenBounds`는 입력 이미지 좌표이며 접근성의 실제 화면 좌표와 구분한다. SDK 로컬 경로·IDE·Gradle 캐시·APK는 `.gitignore`로 제외한다.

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
| PR 템플릿 | `.github/pull_request_template.md` |

## 참고용 웹 프로토타입

| 기능 | 경로·심볼 |
|---|---|
| v2 화면·상호작용·고정 시나리오 | `docs/projects/baro-help/reference/prototype/b-helper-v2.html`: `Component`, `nextTarget`, `onAppClick`, `autoStep`, `renderVals` |
| Claude Design 생성 런타임 | `docs/projects/baro-help/reference/prototype/support.js`: `parseDcDocument`, `evalDcLogic`, `loadReactUmd`, `init` |
| 출처·열람 방법·제품과의 차이 | `docs/projects/baro-help/reference/prototype/README.md` |

사본의 이름만 저장소 파일명 규칙에 맞췄으며 HTML·JS 내용은 원본 그대로다. 가상 기차 앱 내부 DOM을 조작하는 예시이므로 실제 Android 접근성 구현으로 재사용했다고 기록하지 않는다.

## 코드 → 문서 역방향 매핑

| 변경 경로 | 갱신 문서 |
|---|---|
| `.agents/hooks/finish-check.mjs`, `commit-message.mjs` | `docs/harness.md`, 검증 지침, 엣지맵 |
| `.codex/hooks.json`, `.claude/settings.json`, `inspect-codex-hooks.mjs` | `docs/harness.md`, 엣지맵 |
| `.agents/skills/prepare-commit/`, Claude 래퍼 | `AGENTS.md`, `docs/harness.md` |
| 하네스 테스트 | 검증 지침 |
| 실험 코드·계약의 main 제외 | 루트 README, `docs/README.md`, `AGENTS.md`, 개요·기술 방향·이 코드맵·엣지맵·검증 지침 |
| `reference/prototype/b-helper-v2.html`, `support.js` | 프로토타입 README, 이 코드맵, 엣지맵, 검증 지침; 제품 해석이 바뀌면 개요·서비스 범위·기술 방향 |
| 제품 코드 신규 도입 | 개요·이 코드맵·엣지맵·검증 지침에 실제 계약/심볼 추가 |
| `android/` 빌드 구성·Wrapper·버전, Android 관련 `.gitignore` | 루트 README, 기술 방향, 이 코드맵, 검증 지침 |
| `android/app/src/main/` Activity·UI·manifest·리소스 | 개요, 기술 방향, 이 코드맵, 엣지맵, 검증 지침 |
| `session/`, `accessibility/`, `overlay/`, `engine/` | 기술 방향, 아키텍처 설명, 이 코드맵, 엣지맵, 검증 지침 |
| `android/app/src/debug/`, `release/`, 테스트 | 이 코드맵, 엣지맵, 검증 지침 |

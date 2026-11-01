# Baro Help 코드맵

`android/`에 본 앱의 초기 Kotlin·Compose 프로젝트가 있다. 현재 동작은 시작 화면 표시이며 요청·세션·접근성·음성·OCR·AI는 미연결이다. FunctionGemma 실험은 `seojin` 브랜치(분리 기준 `86d66c3`)에서 확인한다.

## Android 본 앱

| 기능 | 경로·심볼 |
|---|---|
| 단일 app 프로젝트·저장소 | `android/settings.gradle.kts`, `android/build.gradle.kts` |
| 빌드 도구·UI 의존성 버전 | `android/gradle/libs.versions.toml`, `android/gradle/wrapper/gradle-wrapper.properties` |
| 빌드 진입·배포 체크섬 | `android/gradlew`, `android/gradlew.bat`, `android/gradle/wrapper/gradle-wrapper.jar` |
| JVM·AndroidX 설정 | `android/gradle.properties` |
| 앱 식별자·SDK·JVM 타깃·Compose 활성화 | `android/app/build.gradle.kts` |
| 런처 Activity·권한 선언 | `android/app/src/main/AndroidManifest.xml`(추가 사용 권한 없음) |
| Activity 진입·시스템 밝기 대응 시작 화면 | `android/app/src/main/java/com/barohelp/app/MainActivity.kt`: `MainActivity.onCreate`, `BaroHelpApp` |
| 앱 이름·시작 문구·창 테마·임시 아이콘 | `android/app/src/main/res/values/strings.xml`, `values/themes.xml`, `drawable/ic_launcher.xml` |

앱 ID/namespace는 `com.barohelp.app`이다. 모델 연결을 위한 인터페이스나 단일 구현용 추상 계층은 아직 만들지 않았다. SDK 로컬 경로·IDE·Gradle 캐시·APK는 `.gitignore`로 제외한다.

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

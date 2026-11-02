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

현재 범위는 `android/`의 단일 app 모듈과 개발 빌드의 최소 도움 흐름이다. 앱 ID는 `com.barohelp.app`, 런처는 `.MainActivity`다. 아래 명령은 `android/`에서 실행한다.

### 로컬 준비

- Android Studio에서 저장소 전체 대신 `android/`를 프로젝트로 연다.
- SDK Platform 36·Build Tools 36.0.0·Platform Tools가 필요하다. SDK 경로는 Git 제외 `local.properties`의 `sdk.dir` 또는 `ANDROID_HOME`으로 지정한다.
- Gradle Wrapper 9.6.0과 JDK가 필요하다. 로컬 확인 대상은 Android Studio 2026.2의 JBR 25.0.3이다. 터미널 기본 Java가 없는 이 macOS 환경에서는 명령 앞에 `JAVA_HOME='/Applications/Android Studio.app/Contents/jbr/Contents/Home'`을 붙인다. 다른 OS는 자기 설치 경로를 사용하며 사용자별 절대 경로를 Gradle 파일에 커밋하지 않는다.
- Windows는 `gradlew.bat`를 사용한다. Windows/Linux 빌드·IDE Sync는 현재 미검증이다.

### 계층별 명령

| 계층 | 명령·절차 | 기준과 한계 |
|---|---|---|
| Unit | `./gradlew :app:testDebugUnitTest` | 실패 0. 세션 전이·취소·늦은 응답 폐기·중복 제출·오래된 화면·무진척·이탈·서비스 끊김·제안 검증, 대체 엔진의 성공/실패/지연, 대상 찾기. 가짜 화면을 쓰므로 실제 접근성 동작 증거가 아니다. |
| Integration/빌드 | `./gradlew :app:assembleDebug :app:assembleRelease :app:lintDebug` | APK 생성·Lint 오류 0. SDK/JVM/의존성 통합 확인이며 실제 UI 동작 증거와 구분한다. |
| Integration/화면-세션 | `./gradlew :app:connectedDebugAndroidTest` | 연결된 기기에서 실패 0. 글·대체 음성 요청, 실패 표시, 중단, 입력 글 정리. 대체 엔진 사용. 실행 후 앱이 제거될 수 있다. |
| manifest 확인 | SDK의 `apkanalyzer manifest print <APK>`, `apkanalyzer dex packages --defined-only <APK>` | ID/SDK/런처/접근성 서비스 선언 확인. 마이크 등 민감 권한이 없어야 한다. release에 `TestTargetActivity`와 `com.barohelp.app.dev` 클래스가 없어야 한다. |
| App(E2E) 도움 흐름 | 아래 수동 절차 | 자동화하지 않았다. `adb input`과 화면 캡처로 수행한다. |

```sh
adb devices -l
adb -s emulator-5554 install -r app/build/outputs/apk/debug/app-debug.apk
adb -s emulator-5554 shell am start -W -n com.barohelp.app/.MainActivity
```

여러 기기가 연결되면 확인한 기기 ID로 `-s`를 바꾼다. 현재 기기 모델은 `Capstone_Play_API36`, Android 16 / API 36 / arm64-v8a다. 실제 기기 화면·접근성 트리·음성 원문을 외부 도구나 로그로 전송하지 않는다.

### App(E2E) 수동 절차

서비스는 앱의 설정 → 접근성 설정 열기에서 켠다. 에뮬레이터에서 명령으로 켤 때는 먼저 기존 값을 읽어 두고, 끝나면 되돌린다.

```sh
adb -s emulator-5554 shell settings get secure enabled_accessibility_services
adb -s emulator-5554 shell settings put secure enabled_accessibility_services com.barohelp.app/com.barohelp.app.accessibility.BaroAccessibilityService
adb -s emulator-5554 shell settings put secure accessibility_enabled 1
```

1. 앱의 ‘테스트 화면 열기’ → B 표시 확인 → B → 눌러서 말하기(대체 음성) → 질문 답변 → 네, 맞아요.
2. 대신 해주세요: 강조가 버튼과 일치하고 한 동작씩 진행해 조회 결과와 ‘다 됐어요’에 도달한다. 확인 후 B가 돌아온다.
3. 알려주세요: 강조된 곳을 직접 누르면 다음 단계로 넘어간다. 다른 곳을 누르면 터치는 대상 앱에 전달되고 안내는 유지된다.
4. 안내 중 홈 이동 → ‘화면을 기다리고 있어요’ → 최근 앱으로 복귀 → 안내 재개. 대신 하기 중 그만하기 → 이후 탭 없음. 안내 중 회전 → 강조가 새 위치로 이동. 진행 중 서비스 해제 → 오버레이 창 제거·앱에 이유 표시.

- `uiautomator dump`를 이 흐름 중에 실행하지 않는다. 실행한 구간에서 서비스 연결 상태가 화면에 늦게 반영됐고, 이후 검증은 dump 없이 수행했다. 정확한 원인은 확인하지 않았다.
- `HelpFlowTest`는 서비스가 꺼진 상태와 켜진 상태에서 판정이 다르다. 꺼진 상태 결과가 아래 기록이다.

### 현재 검증 기록

2026-11-02, macOS arm64 / JBR 25.0.3 / API 36 에뮬레이터에서 다음을 확인했다.

- Unit 37개 통과, `HelpFlowTest` 4개 통과(서비스 꺼짐). `:app:assembleDebug :app:assembleRelease :app:lintDebug` 종료 코드 0.
- Lint는 오류 0·경고 11개다. 버전/SDK 갱신 권고 10개는 API 36 기준 버전 고정에 따른 잔여 항목이며(이번 의존성 추가로 3개 증가), `DataExtractionRules` 1개는 후속 저장 기능 도입 시 검토한다. 경고를 숨기는 설정은 추가하지 않았다.
- manifest: debug·release 모두 minSdk 23 / targetSdk 36, 접근성 서비스 선언. 사용 권한은 AndroidX의 앱 전용 signature permission 1개다. `com.barohelp.app.dev` 클래스는 debug에만 있고 release에는 0개다. release APK는 미서명 빌드 확인만 했고 설치·실행하지 않았다.
- App(E2E) 위 1~4를 수행했고 캡처로 결과를 확인했다. 대체 음성 경로만 기기에서 수행했으며 글 입력은 `HelpFlowTest`로 확인했다. 수정 후 1~3을 재수행했고, 4는 마지막 두 정리(기대 조건 거부·입력 글 정리) 전 빌드의 결과다.
- 구현 중 실제 실행에서 발견해 고친 문제: 글자 노드가 클릭 불가여서 대상을 못 찾음, 이벤트 없는 텍스트 변경을 캐시 때문에 못 읽어 무진척 오판, 창 전환 중 빈 관찰로 안내가 실패함.

미검증: 외부 앱, S23 등 실기기, API 23~35·37, 화면 잠금 중 동작, 프로세스 강제 종료 후 복구, 글자 확대, TalkBack 병행, 앱 설정 화면 표시와 개발 시나리오 선택 조작, 시스템 설정 UI로 서비스 켜기(접근성 설정 화면 진입 포함), 대용량 화면의 주기 읽기 비용, 대체 엔진의 시간 초과 시나리오의 기기 확인(Unit만), 가로 화면의 카드 배치 품질. 빈 관찰 실패는 재현이 드물어 수정 후 같은 실패가 없었다는 관찰만 있고, 재발이 없다는 증명은 아니다.

실제 음성·OCR·AI의 성능은 후속 작업에서 지원 기기로 검증한다. 실행하지 않은 계층은 사유와 함께 미검증으로 남긴다. 프로토타입 시연이나 과거 실험 결과를 제품 APK 검증으로 기록하지 않는다.

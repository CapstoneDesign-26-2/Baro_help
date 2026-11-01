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

현재 범위는 `android/`의 단일 app 모듈과 Compose 시작 화면이다. 앱 ID는 `com.barohelp.app`, 런처는 `.MainActivity`다. 아래 명령은 `android/`에서 실행한다.

### 로컬 준비

- Android Studio에서 저장소 전체 대신 `android/`를 프로젝트로 연다.
- SDK Platform 36·Build Tools 36.0.0·Platform Tools가 필요하다. SDK 경로는 Git 제외 `local.properties`의 `sdk.dir` 또는 `ANDROID_HOME`으로 지정한다.
- Gradle Wrapper 9.6.0과 JDK가 필요하다. 로컬 확인 대상은 Android Studio 2026.2의 JBR 25.0.3이다. 터미널 기본 Java가 없는 이 macOS 환경에서는 명령 앞에 `JAVA_HOME='/Applications/Android Studio.app/Contents/jbr/Contents/Home'`을 붙인다. 다른 OS는 자기 설치 경로를 사용하며 사용자별 절대 경로를 Gradle 파일에 커밋하지 않는다.
- Windows는 `gradlew.bat`를 사용한다. Windows/Linux 빌드·IDE Sync는 현재 미검증이다.

### 계층별 명령

| 계층 | 명령·절차 | 기준과 한계 |
|---|---|---|
| Unit | `./gradlew :app:testDebugUnitTest` | 아직 동작 로직/테스트가 없어 NO-SOURCE로 끝난다. 실행 명령은 있지만 Unit 테스트는 미구현이므로 테스트 통과로 세지 않는다. |
| Integration/빌드 | `./gradlew :app:assembleDebug :app:lintDebug` | APK 생성·Lint 오류 0. SDK/JVM/의존성 통합 확인이며 실제 UI 동작 증거와 구분한다. |
| manifest 확인 | SDK의 `apkanalyzer manifest print app/build/outputs/apk/debug/app-debug.apk` | ID/SDK/런처 선언 확인. 현재 마이크·접근성 등 추가 권한이 없어야 한다. |
| App(E2E) 시작 확인 | 아래 ADB 설치·실행 후 화면 확인 | API 36에서 시작 화면 표시·크래시 없음. 요청/진행/취소 등 전체 E2E는 아직 미구현이다. |

```sh
adb devices -l
adb -s emulator-5554 install -r app/build/outputs/apk/debug/app-debug.apk
adb -s emulator-5554 shell am start -W -n com.barohelp.app/.MainActivity
adb -s emulator-5554 shell pidof com.barohelp.app
```

여러 기기가 연결되면 확인한 기기 ID로 `-s`를 바꾼다. 현재 기기 모델은 `Capstone_Play_API36`, Android 16 / API 36 / arm64-v8a다. 실제 기기 화면·접근성 트리·음성 원문을 외부 도구나 로그로 전송하지 않는다. 이번 앱의 화면 확인은 앱을 전면 실행한 후 수행한다.

### 현재 검증 기록

2026-11-01, macOS arm64 / JBR 25.0.3 / API 36 에뮬레이터에서 다음을 확인했다.

- `:app:assembleDebug :app:lintDebug :app:testDebugUnitTest` 종료 코드 0. APK는 `android/app/build/outputs/apk/debug/app-debug.apk`에 생성됐다. Unit task는 `NO-SOURCE`이며 테스트 통과 수는 0이 아니라 미정의/미수행으로 보고한다.
- Lint는 오류 0·경고 8개다. 버전/SDK 갱신 권고 7개는 이번 API 36 기준의 버전 고정에 따른 잔여 항목이며, `DataExtractionRules` 1개는 후속 저장 기능 도입 시 백업·기기 이전 정책과 함께 검토한다. 현재 영속 사용자 데이터는 저장하지 않는다. 경고를 숨기는 설정은 추가하지 않았다.
- 첫 실행의 `ObsoleteLintCustomCheck` 경고로 Lifecycle 검사 2개가 제외된 것을 확인한 뒤 Runtime Android 2.10.0 제약을 추가했다. 재실행에서 해당 경고가 사라진 것을 확인했다.
- APK manifest에서 `com.barohelp.app`, minSdk 23 / targetSdk 36, MAIN/LAUNCHER Activity를 확인했다. 마이크·화면 수집·접근성 권한/서비스는 미등록이다. AndroidX가 넣는 앱 전용 signature permission은 민감 권한과 구분한다.
- ADB 설치 `Success`, Activity 시작 `Status: ok`, 앱 PID 생존, 시작 화면의 한글·줄바꿈·시스템 영역과의 간격을 캡처로 확인했다. 로컬 확인 이미지는 Git 제외 `artifacts/android-app-foundation/launch.png`다.
- 해당 앱 PID의 초기 오류 로그에는 `ashmem: Pinning is deprecated`가 관찰됐으며 `FATAL EXCEPTION`은 관찰되지 않았다. 외부 라이브러리/플랫폼 동작을 추측 수정하지 않았다.
- 초기 minSdk 23은 설치 하한 설정이다. API 23 실기기·S23·API 37과 화면 회전·글자 확대·TalkBack·IDE Sync는 이번 단계에서 미검증이다.

OCR·음성·AI·접근성·오버레이가 미연결이므로 해당 성능/기능·권한 회수·취소 검증은 후속 작업이다. 모델 실행·접근성 정보 읽기·오버레이·음성 등은 실제 지원 기기에서 검증해야 한다.

실행하지 않은 계층은 사유와 함께 미검증으로 남긴다. 프로토타입 시연이나 과거 실험 결과를 제품 APK 검증으로 기록하지 않는다.

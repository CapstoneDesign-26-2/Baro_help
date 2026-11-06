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
- 기존 FunctionGemma 평가·튜닝·기기 검증 명령과 결과는 커밋 `86d66c3`에서 확인한다. 해당 명령을 main에서 실행하거나 제품 검증으로 해석하지 않는다.

## 문서·프로토타입 보관

- 문서의 상대 링크가 현재 파일을 가리키는지, 제외한 실험 경로를 현재 실행 안내로 남기지 않았는지 확인한다.
- 프로토타입의 원본·사본 SHA-256을 `Get-FileHash -Algorithm SHA256 -LiteralPath <파일>`(Windows) 또는 `shasum -a 256 <파일>`(macOS·Linux)로 비교한다. 대소문자는 구분하지 않는다. 기준 해시는 [프로토타입 README](../reference/prototype/README.md)에 기록한다.
- 브라우저에서 HTML이 표시되는 것과 시나리오 상호작용, Android 앱 동작은 각각 별도 검증이다. 원본 해시 일치만으로 화면 동작을 통과 처리하지 않는다.

## 엔진 구현(AI·OCR·음성)

검증 명령 미정의(Unit·Integration). 엔진 담당은 [AI 연결 안내](../guide/ai-integration.md)·[OCR·음성 연결 안내](../guide/ocr-speech-integration.md)의 입출력·실패·취소 의미를 직접 확인하고, PR에 실행한 확인과 측정 조건(기기·OS·엔진/모델 버전)·결과를 적는다. 성능 기준 기기는 S23이다. 앱에 연결한 뒤에는 아래 Android 제품 계층을 따른다.

## Android 제품

현재 범위는 `android/`의 단일 app 모듈과 개발 빌드의 최소 도움 흐름이다. 앱 ID는 `com.barohelp.app`, 런처는 `.MainActivity`다. 아래 명령은 `android/`에서 실행한다.

### 로컬 준비

- Android Studio에서 저장소 전체 대신 `android/`를 프로젝트로 연다.
- SDK Platform 36·Build Tools 36.0.0·Platform Tools가 필요하다. SDK 경로는 Git 제외 `local.properties`의 `sdk.dir` 또는 `ANDROID_HOME`으로 지정한다.
- Gradle Wrapper 9.6.0과 JDK가 필요하다. 로컬 확인 대상은 Android Studio 2026.2의 JBR 25.0.3이다. 터미널 기본 Java가 없는 macOS에서는 명령 앞에 `JAVA_HOME='/Applications/Android Studio.app/Contents/jbr/Contents/Home'`을 붙인다. 다른 OS는 자기 설치 경로를 사용하며 사용자별 절대 경로를 Gradle 파일에 커밋하지 않는다.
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

여러 기기가 연결되면 확인한 기기 ID로 `-s`를 바꾼다. 아래 기록에 쓴 에뮬레이터는 팀장 PC의 `Capstone_Play_API36`(Android 16 / API 36 / arm64-v8a)이다. 실제 기기 화면·접근성 트리·음성 원문을 외부 도구나 로그로 전송하지 않는다.

### App(E2E) 수동 절차

서비스는 앱의 설정 → 접근성 설정 열기에서 켠다. 에뮬레이터에서 명령으로 켤 때는 먼저 기존 값을 읽어 두고, 끝나면 되돌린다.

```sh
adb -s emulator-5554 shell settings get secure enabled_accessibility_services
adb -s emulator-5554 shell settings put secure enabled_accessibility_services com.barohelp.app/com.barohelp.app.accessibility.BaroAccessibilityService
adb -s emulator-5554 shell settings put secure accessibility_enabled 1
```

1. 앱의 ‘테스트 화면 열기’ → B·초록 점·말풍선 확인 → B → 투명 패널 뒤로 테스트 화면이 보임 → 눌러서 말하기(대체 음성) → 네, 맞아요 → 질문 2개 답변 → 조건 확인 → 네, 맞아요.
2. 대신 해주세요: 강조·손가락 표시가 버튼과 일치하고 체크리스트가 한 단계씩 진행해 조회 결과와 완료 카드에 도달한다. 확인 후 B가 돌아온다.
3. 알려주세요: 어두운 막 아래의 강조된 곳을 직접 누르면 다음 단계로 넘어가고 단계 표시가 바뀐다.
4. B를 끌어 옮기면 가까운 가장자리에 붙고, 옮긴 위치에서 눌러도 패널이 열린다.
5. 대신 하기 중 멈추기 → 토스트 뒤 B 복귀·이후 탭 없음. 안내 중 홈 이동 → ‘화면을 기다리고 있어요’ → 최근 앱으로 복귀 → 안내 재개. 안내 중 회전 → 강조가 새 위치로 이동. 진행 중 서비스 해제 → 오버레이 창 제거.

- 터치 좌표는 레이아웃에 따라 바뀌므로 화면 캡처로 확인한다.
- 접근성 설정은 재설치 직후 켜면 풀린 사례가 있어, 설치 후 몇 초 기다렸다가 켜고 `dumpsys accessibility`의 Bound services로 확인한다. 정확한 원인은 확인하지 못했다.
- `HelpFlowTest` 첫 사례는 서비스가 꺼진 상태와 켜진 상태에서 판정이 다르다. 아래 기록은 꺼진 상태 결과다.

### 에뮬레이터 빠른 부팅

팀장 PC의 `Capstone_Play_API36`은 스냅샷 `default_boot`에서 복원된다. 이전 스냅샷에 다른 앱(`com.cvd.sling`)이 전면인 상태로 저장돼 부팅마다 그 앱이 보였다. 2026-11-02 홈 화면 상태로 다시 저장했다(본 앱 debug 설치·접근성 꺼짐 상태 포함). `-no-snapshot-save`로 실행하면 종료 시 그 실행의 설치·설정 변경이 사라지고 저장 상태로 돌아간다. 원하는 상태를 유지하려면 `adb emu avd snapshot save default_boot`로 저장한다.

### 현재 검증 기록

2026-11-02, macOS arm64 / JBR 25.0.3 / API 36 에뮬레이터에서 다음을 확인했다.

- Unit 40개 통과, `HelpFlowTest` 5개 통과(서비스 꺼짐). `:app:assembleDebug :app:assembleRelease :app:lintDebug` 종료 코드 0.
- Lint는 오류 0·경고 10개다. 버전/SDK 갱신 권고 9개는 API 36 기준 버전 고정에 따른 잔여 항목이며, `DataExtractionRules` 1개는 후속 저장 기능 도입 시 검토한다. 경고를 숨기는 설정은 추가하지 않았다.
- manifest: debug·release 모두 minSdk 23 / targetSdk 36, 접근성 서비스 선언. 사용 권한은 AndroidX의 앱 전용 signature permission 1개다. `com.barohelp.app.dev` 클래스는 debug에만 있고 release에는 0개다. release APK는 미서명 빌드 확인만 했고 설치·실행하지 않았다.
- App(E2E) 위 1~5를 수행하고 캡처로 결과를 확인했다. 기기에서 요청은 대체 음성으로 넣었고, 글 입력·예시 문장은 `HelpFlowTest`로 확인했다. 앱 설정 화면 표시, 입력 글의 회전 유지, 말하는 중 ‘다 말했어요’도 확인했다. 코드 정리 후에는 대신 하기 완료, 멈추기, 안내 시작과 이탈·복귀, 서비스 해제를 다시 수행했다. 안내 모드 끝까지 진행, B 드래그, 안내 중 회전은 정리 전 빌드의 결과다.
- 구현 중 실제 실행에서 발견해 고친 문제: 글자 노드가 클릭 불가여서 대상을 못 찾음, 이벤트 없는 텍스트 변경을 캐시 때문에 못 읽어 무진척 오판, 창 전환 중 빈 관찰로 안내가 실패함. 빈 관찰 실패는 재현이 드물어 수정 후 같은 실패가 없었다는 관찰만 있다.

미검증: 외부 앱, S23 등 실기기, API 23~35·37, 화면 잠금 중 동작, 프로세스 강제 종료 후 복구, 글자 확대, TalkBack 병행, 개발 시나리오 선택 조작, 시스템 설정 UI로 서비스 켜기(접근성 설정 화면 진입 포함), 대용량 화면의 주기 읽기 비용, 대체 엔진 시간 초과의 기기 확인(Unit만), 가로 화면의 카드 배치 품질, 키보드가 올라온 패널 배치, 시각 비교는 프로토타입 소스와 캡처 대조이며 픽셀 단위 일치가 아니다.

실제 음성·OCR·AI의 성능은 후속 작업에서 지원 기기로 검증한다. 실행하지 않은 계층은 사유와 함께 미검증으로 남긴다. 프로토타입 시연이나 과거 실험 결과를 제품 APK 검증으로 기록하지 않는다.


### 2026-11-04 새 엔진 계약·주입 준비 검증

`feat/request-interpretation-contract`에서 해석·OCR·TTS 계약과 대체 구현·주입만 추가했다. 기존 세션은 아직 `AssistantEngine`을 사용한다.

- Unit: `:app:testDebugUnitTest` 49개 통과(기존 40 + 새 해석/TTS 대체 엔진 9), 실패/오류/생략 0. 새 해석은 지정 응답만 반환하며 실제 자연어·날짜 해석이나 조건 병합을 검증한 결과가 아니다.
- Integration: `:app:assembleDebug :app:assembleRelease :app:lintDebug :app:assembleDebugAndroidTest` 종료 코드 0. Lint 오류 0·경고 10개로 기존과 같다. 실행 시 앞서 안내한 JBR의 JAVA_HOME과 로컬 SDK의 ANDROID_HOME을 지정했다.
- 화면/구성 연결: API 36 에뮬레이터 `emulator-5554`에서 `:app:connectedDebugAndroidTest` 8개 통과(기존 HelpFlowTest 5 + EngineComponentsTest 3), 실패/오류/생략 0. 새 테스트는 합성 Bitmap만 사용해 debug 주입·입력 이미지 미해제·frameId/좌표 보존·실패/취소를 확인한다. 실제 OCR·발화·코레일톡 검증이 아니다.
- APK 확인: `apkanalyzer`로 양쪽 manifest의 민감 권한 추가 없음과 release DEX에 `com.barohelp.app.dev` 없음 확인. debug에는 개발 패키지가 있다. 의존성·SDK·권한·지원 패키지는 바꾸지 않았다.
- App(E2E): 서비스·오버레이 수동 흐름은 이번에 재실행하지 않았다. 새 소비부는 없고 현행 화면 회귀는 위 기기 테스트로 확인했다. 실제 엔진·코레일톡·S23 검증은 후속이다.
- `git diff --check`와 갱신 문서 상대 링크·후행 공백을 확인한다. 새 계약 구현 완료를 전체 반영 계획 완료로 기록하지 않는다.


### 2026-11-05 조건 수집 세션·앱 규칙 전환 검증

`feat/trip-condition-session`에서 새 요청 해석 계약을 세션에 연결하고 기존 `AssistantEngine`을 제거했다. 필수 조건 질문·기본값 확인·수정과 테스트 화면 전용 앱 규칙을 연결했다. [이번 계획](../../../plan/trip-condition-session.md)의 범위이며 실제 코레일톡 데모 완료가 아니다.

- Unit: `:app:testDebugUnitTest` 50개 통과, 실패/오류/생략 0. 세션 24·조건 정책 8·테스트 화면 규칙 3·대체 STT 3·대체 해석/TTS 9·관찰 3이다. 이전 결합 계약 테스트를 새 세션/규칙 테스트로 교체했다. 미해결/누락/지원 밖 조건, 수정과 기존 조건 전달, null/명시 무관, 원본과 기본값 사본, 09:30 하한·오늘 현재 시각·날짜 변경, 안내 클릭 0회·정상 실행 중 AI 미호출·최신 화면·중단/실패를 확인한다. 즉시 STT 확정 뒤 중단 테스트가 실패하는 것을 확인하고 작업 참조를 시작 전에 배정하도록 보완한 후 전체 재실행했다.
- Integration: `:app:assembleDebug :app:assembleRelease :app:lintDebug :app:assembleDebugAndroidTest` 성공. Lint 오류 0·경고 10개로 기존과 같다. 의존성·SDK·권한·허용 대상 목록은 변경하지 않았다. `apkanalyzer`로 release에 개발 패키지와 기존 결합 엔진 클래스가 없고 권한이 앱 전용 signature permission 1개뿐임을 확인했다. release 설치/실행은 미검증이다.
- 화면/구성 연결: API 36 `Capstone_Play_API36`에서 `:app:connectedDebugAndroidTest` 10개 통과, 실패/오류/생략 0. HelpFlowTest 7개(조건 수정·시간 무관·기본값 표시·질문 글 답변 포함)와 EngineComponentsTest 3개다. 첫 실행은 연결 기기 없음으로 실패했고 기존 AVD를 부팅한 후 재실행했다.
- App(E2E): 같은 에뮬레이터에서 글 예시 → 앱 질문(09:00 이후·어른 1명) → 기본값 표시/최종 확인 → 두 모드를 확인했다. 자동 수행은 직접 조작 없이 부산·09:00·1명 조회 결과와 완료 카드에 도달했다. 안내는 초기화한 테스트 화면에서 부산·09:00·조회하기를 `adb input`으로 직접 눌러 강조/단계 변경과 결과/완료 카드를 캡처로 확인했다. 이미 같은 조건의 결과에 있을 때 즉시 완료하는 것도 관찰했다.
- 수동 검증 초기에는 진행 중 `uiautomator dump` 이후 서비스 해제 실패 카드가 나타났다. 해당 덤프를 제외하고 입력·화면 캡처만 사용한 두 모드는 통과했다. 도구 영향 여부를 단정해 앱을 수정하지 않았다. 기존 접근성 설정을 복원하고 이번에 실행한 AVD를 종료했다. 화면 캡처는 팀 소유 합성 테스트 화면만이며 저장소에 추가하지 않았다.
- 현재 한계: 실제 모델/STT·OCR·TTS 소비부, 코레일톡 규칙/실제 역 대조/날짜·유형별 인원·열차·좌석 선택, 예매 이후 결제 직전 정지, S23 실기기는 미검증이다. 조회 하한 계산은 Unit으로 확인했으며 실제 후보 필터에 연결한 결과가 아니다. 개발용 응답표의 고정 구간/다음날과 정해진 답변을 실제 자연어 해석으로 기록하지 않는다. `검증 명령 미정의(App(E2E) 자동 코레일톡 정상 흐름)`.

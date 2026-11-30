# OCR·음성 담당 — 1차 앱 연결 계약

> 2026-11-04 제안 계약 v1. 앱 담당이 먼저 제시하고 담당자는 이 계약으로 구현하되, 문제가 있으면 변경을 요청한다. OCR·TTS 계약·대체 구현·주입을 2026-11-04 앱에 준비했고 STT는 현행 계약을 유지한다. STT의 기존 입력 흐름을 질문 중 답변에도 연결했다. 2026-11-06 앱의 캡처/OCR 소비부·마이크 권한·TTS 호출/취소를 작성했다. **실제 담당 엔진과 최종 실기기 전체 흐름은 미검증이다.** 구성 교체와 OS/시간 제한은 [엔진 전달·연결 안내](engine-handoff.md)를 따른다.

## 맡을 기능

| 기능 | 담당 구현 | 앱의 역할 |
|---|---|---|
| OCR | **ML Kit 한국어 번들**로 이미지의 글자·영역 좌표 반환 | 캡처·화면 식별, 결과를 화면 요소·규칙·강조와 연결 |
| STT | 사용자 음성을 한국어 요청 문장으로 변환. 엔진은 담당자가 선정 | 마이크 권한·사용자 입력 흐름, 확정문을 AI 요청 해석에 전달 |
| TTS | 전달받은 한국어 안내 문장 재생·중단. 엔진은 담당자가 선정 | 읽을 문장·호출 시점 결정, 세션 종료·중단과 연결 |

앱의 1차 목표는 정상 흐름으로 열차·좌석 선택과 필요한 예매 단계를 진행하고 **결제 실행 직전**에 멈추는 것이다(2026-11-05 변경). 2026-11-06 실기기 관찰 후 팀장이 예약 완료 팝업에서 종료하고 ‘결제’/‘장바구니 담기’를 누르지 않는 것으로 확정했다. 결제 화면 진입 전이며 실제 결제 확정 버튼 직전까지 검증한 것은 아니다. 2026-11-10 데모 연결·검증은 [라이브 데모 계획](../../../plan/archive/korail-live-demo.md)을 따른다. 상세 목표 계약은 [AI 담당 안내](ai-integration.md)의 제안 범위를 따른다. 엔진 선정·인식과 후처리·자원 관리 등 내부 설계는 담당자가 맡는다. 엔진이 직접 열차 선택이나 예약을 실행하지 않는다.

## OCR — 앱 계약 준비

호출: `OcrEngine.recognize(OcrRequest): EngineResult<OcrResult>`인 suspend 함수. 별도 서버를 요구하지 않는다.

| 방향 | 필드 | 자료형·의미 |
|---|---|---|
| 입력 OcrRequest | `frameId` | Long. 앱이 캡처마다 부여하는 식별자 |
| 입력 OcrRequest | `image` | Android Bitmap. 앱이 회전을 적용한 정방향 화면 이미지 |
| 출력 OcrResult | `frameId` | 입력값 그대로 반환. 모델이 생성하거나 해석하지 않음 |
| 출력 OcrResult | `lines` | `List<OcrLine>`. 인식한 줄별 결과, 없으면 빈 목록 |
| OcrLine | `text` | String. 인식 원문 |
| OcrLine | `bounds` | `ScreenBounds(left, top, right, bottom)`. 입력 이미지의 왼쪽 위가 원점인 픽셀 좌표 |

좌표는 `0 ≤ left < right ≤ image.width`, `0 ≤ top < bottom ≤ image.height`로 반환한다. 내부에서 이미지를 축소하거나 자르면 원래 입력 이미지 좌표로 복원한다. 글자 원문을 보존하고 좌표를 정할 수 없는 결과는 제외한다. 입력 이미지는 호출 완료/취소까지 앱이 유지하고, 엔진은 완료·취소 반환 뒤 이미지에 접근하지 않으며 입력 Bitmap을 recycle하지 않는다.

앱은 `frameId`를 캡처 당시 화면 관찰과 연결하고 오래된 결과를 버린다. OCR 계약의 좌표는 입력 이미지 기준이며 실제 화면 좌표로 연결하는 것은 앱 영역이다. 필요한 화면·영역을 골라 호출하는 것도 앱이 맡는다. 담당자는 특정 열차 필드 전용 객체 대신 글자·좌표를 반환한다. 형식·접근성 대조와 실제 동작 허용은 앱에서 처리한다.

[실기기 관찰](../reference/korail-flow-observation.md)에서는 결과 카드의 번호·시각·역·운임·판매 상태가 UIAutomator 트리에서 빠졌다. 이 구간이 OCR의 우선 활용처다. 좌석 지도에는 설명이 있었으므로 모든 화면을 OCR로만 처리할 필요는 없다. 인식 결과가 없으면 성공+빈 목록, 처리 실패는 `EngineResult.Failure`로 구분한다. 취소는 코루틴 취소로 전달하며 늦은 결과를 적용하지 않는다.

## STT — 현행 계약 사용 제안

`SpeechRecognitionEngine.start()`는 `SpeechRecognition`을 반환하고, 앱이 `events: Flow<SpeechEvent>`를 수집하면 인식을 시작한다.

| 이벤트·명령 | 의미 |
|---|---|
| `Preparing` | 이전 네이티브 계산·TTS 정리·마이크 준비 대기. 아직 말하기 종료를 받지 않음 |
| `Ready` | 실제 마이크 녹음이 시작됨. 듣기 표시와 말하기 종료를 허용 |
| `Processing` | 수동/자동 녹음 종료 후 추론 시작. 처리 표시·취소 유지 |
| `Partial(text: String)` | 인식 중 문장. 제공 가능한 경우에만 전달 |
| `Final(text: String)` | 확정 문장. 한 번 전달하고 종료 |
| `Failed(error: EngineError)` | 실패를 전달하고 종료 |
| `finishSpeaking()` | Ready 이후 사용자의 ‘다 말했어요’. 준비 전 요청은 무시하고 확정 결과 또는 실패로 종료 |
| 이벤트 수집 취소 | 현재 인식과 마이크 사용을 정리하고 이후 결과 폐기 |

앱은 권한을 확보한 뒤 수집한다. 권한 요청 UI는 앱에서 처리한다. 엔진은 빈 문장을 정상 확정 결과로 반환하지 않는다. 선택한 엔진의 네트워크 사용·설치 조건은 구현과 함께 알려준다. 한국어 지원 방법과 내부 처리 방식은 담당자가 정한다.

## TTS — 앱 계약 준비

`SpeechOutputEngine.speak(text: String): EngineResult<Unit>`인 suspend 함수다. 앱이 읽을 문장을 전달하고, 엔진이 실제 재생을 끝내면 성공을 반환한다. 재생 요청이 수락된 시점을 완료로 반환하지 않는다. 사용할 수 없거나 재생에 실패하면 실패를 반환한다.

앱은 새 안내 전에 이전 호출을 취소하며, 사용자 중단·세션 종료·음성 입력 시작 시에도 취소한다. **호출 코루틴 취소는 실제 발화 중단과 대기 발화 폐기**를 뜻한다. 엔진이 자체적으로 과거 문장을 계속 읽거나 취소 후 성공 콜백을 적용하지 않는다. 발화 속도·음성 선택 등은 담당자가 설계하며 앱 계약에는 문장과 완료·실패·취소만 둔다.

## 연결 위치와 전달물

다음 인계는 **결제 전 예약 취소**를 우선한다. 앱은 화면 제목, 결제 기한, 카드의 구간·시각 설명, 취소 버튼, 확인 창과 빈 목록을 접근성 관찰로 대조한다. 2026-11-29~30 SM-X520에서 예약 목록·장바구니·확인 창·'나의 티켓'의 필요한 글자가 모두 접근성에 있었고 취소·내 티켓 세션의 OCR 호출은 0회였다. 그래서 이 흐름에는 OCR 작업을 맡기지 않는다. OCR·음성 담당은 새 작업 발화('결제 안 한 예약 취소해 줘', '내 표 보여줘', '환불해 줘' 등)의 STT 전사와 새 안내 문장의 TTS를 확인한다. 실제 AI 작업 해석 전에는 debug `fixed-replies` 명령으로 앱 흐름을 재현한다([진단 안내](diagnostics.md)). 두 모드의 검증은 결제 없이 수행한다. [화면 기준과 재현 절차](../verification/verification.md#결제-전-예약-취소-앱-검증)

아래는 `android/app/src/` 기준이며 `…`는 `java/com/barohelp/app`이다.

| 위치 | 용도 |
|---|---|
| `main/…/engine/SpeechRecognitionEngine.kt`, `EngineResult.kt` | 현행 STT 이벤트와 공통 결과·오류 |
| `main/…/accessibility/ScreenObservation.kt` | 현행 `ScreenBounds` 좌표 자료형 |
| `main/…/engine/OcrEngine.kt`, `SpeechOutputEngine.kt` | 이미지·frameId·줄별 원문/좌표, 발화 완료/취소 계약 |
| `main/…/BaroHelpApplication.kt` | createAppComponents(context)의 엔진을 캡처/OCR·음성 세션 소비부에 주입. 실제 구현·의존성·자산은 전달 후 교체 |
| debug/release의 `…/AppComponentsFactory.kt` | debug는 내부 Whisper 모델이 있으면 실제 STT, 없으면 대체 STT. release는 미연결 유지 |
| `main/…/session/HelpSessionController.kt` | STT의 `startVoice`·`finishVoice`·`cancelVoice`·`listen`. TTS 문장 선택/취소 연결. OCR은 접근성 게이트웨이의 캡처/검증 소비부가 담당 |
| `debug/…/dev/FakeEngines.kt`, `FakeIntegrationEngines.kt` | 현행 STT와 새 OCR/TTS 대체 구현. 이미지를 인식하거나 소리를 재생하지 않으며 테스트 지정 값·지연·실패·취소만 재현 |

공통 `EngineError`는 `NOT_AVAILABLE`(사용 불가), `TIMEOUT`(시간 초과), `FAILED`(처리 실패)를 사용하고 코루틴 취소를 실패값으로 바꾸지 않는다. 엔진 구현과 의존성·준비 조건, 입출력 예시, 실기기 확인 결과를 전달한다. 앱 쪽 계약 반영과 연결은 앱 담당이 한다.

[OCR 비교](../reference/korean-ocr-benchmark.md)·[기존 TTS 구현 기록](https://github.com/CapstoneDesign-26-2/gemma4/blob/main/docs/voice-guidance-guide.md)은 참고 자료다. 검증은 [검증 지침](../verification/verification.md)을 따르고 성능 기준 기기는 S23이다. 원본 화면·음성의 무단 저장·전송은 하지 않으며, 외부 처리가 필요한 엔진은 적용 전에 앱 담당에게 알린다.


2026-11-08 앱 소비부 보완: OCR 시간 설정은 `AppComponents.ocrTiming`, 발화 대기는 `sessionTiming.speechOutputTimeoutMillis`로 전달한다. TTS 실패/시간 초과는 화면 진행을 유지하면서 세션당 한 번 알리고 완료·실패 결과도 읽는다. OCR 원문/좌표·엔진 계약은 그대로이며 시각/역명 줄 결합 차이는 앱에서 해석한다. 구성·테스트 구분과 실측 한계는 [연결 안내](engine-handoff.md)의 2026-11-08 항목을 따른다.


2026-11-08 읽기 재시도 보완: 앱은 빈 결과·일시 인식/캡처 실패를 제한된 횟수와 시간으로 다시 읽고 NOT_AVAILABLE는 반복하지 않는다. OcrEngine/OcrRequest/OcrResult 계약은 변경하지 않았다. 재시도는 앱이 새 캡처로 호출하며 클릭·예매 재실행과 구분한다. 기본 시간·횟수와 실기기 검증 한계는 [연결 안내](engine-handoff.md)를 따른다.

## ML Kit OCR 구현 초안 (2026-11-09)

feat/ocr-mlkit의 MlKitOcrEngine은 제안 v1을 기준으로 작성한 구현 초안이다. 앱 담당의 계약·새 의존성 리뷰 대상이며 AppComponents 주입·화면 캡처·코레일 조작은 아직 없다. 기존 STT/TTS 연결 상태는 바꾸지 않는다.

```kotlin
val engine = MlKitOcrEngine()
val result = engine.recognize(OcrRequest(frameId, uprightBitmap))
```

- 의존성은 com.google.mlkit:text-recognition-korean:16.0.1 번들이다. 모델의 최초 동적 다운로드를 요구하지 않는다. https://developers.google.com/ml-kit/vision/text-recognition/v2/android
- OcrRequest/OcrResult/OcrLine은 engine/OcrEngine.kt(앱 계약), 구현은 OcrEngine을 구현한 ocr/MlKitOcrEngine.kt다. 원문을 보존하고 null·퇴화 좌표는 제외하며 이미지 경계로 제한한다. 축소·자르기 없이 정방향 원본 크기로 처리한다.
- 입력 Bitmap은 호출자가 완료/취소까지 변경·recycle하지 않는다. 엔진은 작업 스레드에서 ARGB_8888 복사본을 만들고 ML Kit에 넘긴다. 입력을 recycle하지 않는다. 호출마다 recognizer를 만들고 Task 완료 시 닫는다. 초기화 비용과 이미지 복사 메모리는 실측 필요다.
- 취소는 코루틴 취소로 전달한다. ML Kit Task 자체를 강제 중단하지는 못하므로 늦은 결과를 폐기하고 Task 완료 때 복사본을 해제한다. 취소 반환 이후 호출자의 Bitmap에 접근하지 않는다. 연속 취소 후 새 작업을 과도하게 생성하지 않도록 앱 측 호출 빈도를 관리해야 한다.
- 사용 불가 초기화는 NOT_AVAILABLE, 입력 복사·인식 실패는 FAILED, 정상 빈 결과는 Success(lines=emptyList())다. 외부 제한시간은 호출자 withTimeout으로 적용하며 취소를 실패값으로 바꾸지 않는다.
- 이미지·인식문을 파일이나 로그로 기록하는 코드는 없다. 통합 앱 전체의 네트워크·수집 정책 검증을 완료했다는 뜻은 아니다.
- 자동 기기 테스트는 합성 이미지의 한글·시각·좌표, frameId, 빈 결과, 취소 후 재요청·입력 소유권을 확인한다. Task 도중 취소의 정확한 타이밍과 코레일 실화면은 별도 검증이다.
- 초기 에이전트 빌드는 소켓 오류로 실패했지만, 후속 사용자 빌드와 기기 테스트는 아래와 같이 통과했다. 앱 통합 완료로 해석하지 않는다.

후속 검증: 사용자 재빌드 성공, Unit 40개 실패 0, Lint 오류 0·경고 11개를 확인했다. S23+에서 MlKitOcrEngineTest를 adb instrumentation으로 실행해 3개 통과했다. 실제 코레일 화면·앱 주입 및 정확한 처리 중 취소 검증은 남아 있다. 상세 근거는 verification/verification.md의 후속 검증 성공 절을 따른다.

### 앱 담당 인계 범위

1. OcrRequest(frameId, 정방향 Bitmap)을 만들어 MlKitOcrEngine.recognize에 전달한다. Bitmap은 호출 완료/취소까지 유지한다.
2. Success의 frameId를 현재 화면과 대조해 오래된 결과를 버리고, 입력 이미지 좌표를 실제 화면 좌표에 연결한다.
3. 결과 카드의 역명·시간·번호·운임·상태를 해석하고 접근성 정보와 대조한다. 엔진은 선택·클릭하지 않는다.
4. 빈 결과·Failure 시 무리한 조작 없이 중단/재확인 경로로 연결한다. 실제 코레일 화면 인식과 좌표 정합성을 함께 리허설한다.

취소 테스트의 정확한 범위: runBlocking 내에서 작업을 예약한 뒤 즉시 취소하므로 시작 전 취소·다음 요청 성공을 확인한다. ML Kit Task 실행 도중 취소와 자원 해제 완료를 실측한 테스트는 아니다. 현재 엔진은 강제 Task 중단 대신 내부 복사본 보존과 늦은 결과 폐기를 구현한다.

리뷰 요청 사항은 새 OcrRequest/OcrResult/OcrLine 자료형과 ML Kit 번들 의존성이다. 캡처·AppComponents 주입·코레일 규칙은 이 변경에 포함되지 않는다. 아직 팀장 리뷰나 원격 공유가 완료된 상태는 아니다.

## Android TTS 구현 준비

AndroidSpeechOutputEngine은 기존 SpeechOutputEngine을 구현하며 기본 플랫폼 서비스의 설치된 오프라인 한국어 음성을 사용한다. 호출별 초기화·완료·취소·정리와 제한사항은 [Android TTS 인계](android-tts.md)를 따른다. 2026-11-12 debug 구성의 `speechOutput`에 연결했고 release는 다른 엔진과 같이 NOT_AVAILABLE을 유지한다. 빌드·실제 청취는 별도로 기록한다.

## Whisper 음성 인식 개발 빌드

- 실기기용 APK를 만들 때 모델 파일만 준비해서는 실제 STT가 활성화되지 않는다. 네이티브 옵션 없는 빌드는 모델이 있어도 대체 엔진을 선택한다. APK의 `lib/arm64-v8a/libbaro_whisper.so`와 기기 내부 `files/ggml-base.bin`을 모두 확인하고, 진단 `process.start.engineKind`가 `_STT_REAL`로 끝나는지 확인한다. 기본 빌드 성공을 실제 STT 연결 성공으로 보고하지 않는다.
- 이 작업공간의 로컬 소스를 Git 제외 `artifacts/whisper.cpp`에 준비했다면 `android/`에서 `gradlew.bat -PwhisperCppDir=../artifacts/whisper.cpp :app:assembleDebug`로 재빌드한다. 갤탭에 배포할 후속 빌드에서도 이 옵션을 유지한다. 바이너리·모델·개인 PC 경로는 커밋하지 않는다.
- 2026-11-17 갤탭 배포에 사용한 다국어 base 모델은 147,951,465바이트, SHA-256 `60ed5bc3dd14eea856493d334349b405782ddcaf0028d4b5df4088345fba2efe`다. whisper.cpp 모델 다운로드 스크립트의 배포처(ggerganov/whisper.cpp) LFS 메타데이터와 내려받은 파일·기기 사본을 대조했다. 기기 실제 발화 정확도는 별도 검증한다.

- whisper.cpp 리비전 `d1be6fde11ac6e0407606b4e42fe72d34add8037`, NDK 25.2.9519653, CMake 3.22.1과 다국어 `ggml-base.bin`을 준비한다. `-PwhisperCppDir=<소스 절대 경로>`로 arm64-v8a 네이티브 빌드를 선택한다.
- Debug 설치 후 모델을 앱 내부에 복사한다. 예: `adb push ggml-base.bin /data/local/tmp/ggml-base.bin`, `adb shell "run-as com.barohelp.app cp /data/local/tmp/ggml-base.bin files/ggml-base.bin"`, `adb shell rm /data/local/tmp/ggml-base.bin`. 앱을 완전히 종료하고 다시 시작한다.
- 파일이 있으면 앱의 마이크 권한 절차를 사용해 Whisper로 인식한다. 모델 없이 실행하면 대체 STT를 사용한다. 모델은 APK에 포함하지 않는다. Release 팩토리에는 연결하지 않는다.
- ‘다 말했어요’ 이후 음성 처리 중에도 취소할 수 있다. 취소하면 늦은 확정문은 버리고, 새 요청은 이전 네이티브 계산이 끝날 때까지 기다린다. 음성을 파일로 저장하거나 외부로 전송하지 않는다.


## STT PR #8 수명주기 보완 (2026-11-15)

리뷰에서 녹음/추론 합산 30초 제한과 이전 추론 대기 중 준비 전 종료 문제가 지적돼 단계를 분리했다. Flow 수집 시작은 준비 시작이며 Ready가 실제 마이크 시작 근거다. 준비 중에는 '음성 입력을 준비하고 있어요. 잠시 기다려 주세요'를 표시하고 '다 말했어요'를 숨긴다. 세션/Whisper 엔진도 준비 전 종료 명령을 무시한다.

SessionTiming의 speechPreparationTimeoutMillis=30초는 이전 계산·TTS 정리·마이크 준비, 기존 speechTimeoutMillis=35초는 실제 녹음, speechProcessingTimeoutMillis=30초는 모델 로딩을 포함한 추론에 각각 적용한다. 부분 결과나 반복 단계 이벤트로 시간을 연장하지 않는다. 값은 초기 정책이며 S23 실측으로 확정된 성능 기준은 아니다. 녹음 최대 버퍼는 기존 30초를 유지하고 자동 종료도 Processing으로 전환한다. 녹음 예산을 버퍼 상한과 같은 30초로 두면 마이크 시작·버퍼 지연 때문에 시간 초과가 자동 종료보다 먼저 일어날 수 있어 35초로 여유를 둔다(2026-11-16 리뷰 보완, 실기기 30초 연속 발화는 미확인).

취소된 JNI 계산은 물리적으로 즉시 멈추지 않을 수 있다. 늦은 결과는 폐기하고 다음 요청은 준비 표시에서 mutex를 기다린다. 준비 대기 중 취소한 요청은 마이크를 시작하지 않는다. 추론 제한 초과는 세션 실패로 표시하지만 이전 네이티브 계산의 물리적 정지 완료를 뜻하지 않는다.

SpeechEvent 단계 추가는 엔진 계약 변경이므로 앱 담당 리뷰 대상이다. fake도 Ready/Processing을 보내며 세션은 이전 구현의 Partial을 준비 완료 근거로 받아 호환한다. 최신 main의 Gemma/실제 TTS·진단을 유지하고 Whisper/Gemma 모델 변수와 파일 위치를 분리했다.

검증: Unit 179개(신규 단계 회귀 8개 포함) 실패/오류/생략 0, Debug/Release/androidTest APK 및 Lint 오류 0·경고 18·힌트 2. 실제 긴 발화와 취소 직후 재시작 검증은 별도 결과로 기록한다. 자세한 기준은 [수명주기 계획](../../../plan/archive/stt-lifecycle-feedback.md)을 따른다.


## Debug VAD 무발화 차단 검증 (2026-11-20)

Whisper와 같은 디렉터리에 ggml-silero-v6.2.0.bin이 배치된 Debug에서 VAD가 0개 발화 구간을 반환하면 추론을 생략하고 기존 Failed(FAILED)로 종료한다. 발화가 있으면 원본 전체 입력으로 기존 인식을 수행한다. 모델이 없으면 기존 인식 경로로 진행하고, 존재하지만 로딩·검출에 실패하면 실패로 종료한다. 이는 선택적 개발 검증 정책이며 제품 기본 활성화·필수 모델 조건은 미확정이다. Release에는 적용하지 않는다. 기존 공개 이벤트·취소 계약은 그대로이며 무음 전용 안내는 추가하지 않았다. 모델 출처·해시는 docs/plan/app-edge-cases.md와 검증 보고를 따른다.

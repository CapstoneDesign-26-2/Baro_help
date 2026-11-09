# OCR·음성 담당 — 1차 앱 연결 계약

> 2026-11-04 제안 계약 v1. 앱 담당이 먼저 제시하고 담당자는 이 계약으로 구현하되, 문제가 있으면 변경을 요청한다. OCR·TTS 계약·대체 구현·주입을 2026-11-04 앱에 준비했고 STT는 현행 계약을 유지한다. STT의 기존 입력 흐름을 질문 중 답변에도 연결했다. 2026-11-06 앱의 캡처/OCR 소비부·마이크 권한·TTS 호출/취소를 작성했다. **실제 담당 엔진과 최종 실기기 전체 흐름은 미검증이다.** 구성 교체와 OS/시간 제한은 [엔진 전달·연결 안내](engine-handoff.md)를 따른다.

## 맡을 기능

| 기능 | 담당 구현 | 앱의 역할 |
|---|---|---|
| OCR | **ML Kit 한국어 번들**로 이미지의 글자·영역 좌표 반환 | 캡처·화면 식별, 결과를 화면 요소·규칙·강조와 연결 |
| STT | 사용자 음성을 한국어 요청 문장으로 변환. 엔진은 담당자가 선정 | 마이크 권한·사용자 입력 흐름, 확정문을 AI 요청 해석에 전달 |
| TTS | 전달받은 한국어 안내 문장 재생·중단. 엔진은 담당자가 선정 | 읽을 문장·호출 시점 결정, 세션 종료·중단과 연결 |

앱의 1차 목표는 정상 흐름으로 열차·좌석 선택과 필요한 예매 단계를 진행하고 **결제 실행 직전**에 멈추는 것이다(2026-11-05 변경). 2026-11-06 실기기 관찰 후 팀장이 예약 완료 팝업에서 종료하고 ‘결제’/‘장바구니 담기’를 누르지 않는 것으로 확정했다. 결제 화면 진입 전이며 실제 결제 확정 버튼 직전까지 검증한 것은 아니다. 2026-11-10 데모 연결·검증은 [라이브 데모 계획](../../../plan/korail-live-demo.md)을 따른다. 상세 목표 계약은 [AI 담당 안내](ai-integration.md)의 제안 범위를 따른다. 엔진 선정·인식과 후처리·자원 관리 등 내부 설계는 담당자가 맡는다. 엔진이 직접 열차 선택이나 예약을 실행하지 않는다.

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
| `Partial(text: String)` | 인식 중 문장. 제공 가능한 경우에만 전달 |
| `Final(text: String)` | 확정 문장. 한 번 전달하고 종료 |
| `Failed(error: EngineError)` | 실패를 전달하고 종료 |
| `finishSpeaking()` | 사용자의 ‘다 말했어요’. 확정 결과 또는 실패로 종료 |
| 이벤트 수집 취소 | 현재 인식과 마이크 사용을 정리하고 이후 결과 폐기 |

앱은 권한을 확보한 뒤 수집한다. 권한 요청 UI는 앱에서 처리한다. 엔진은 빈 문장을 정상 확정 결과로 반환하지 않는다. 선택한 엔진의 네트워크 사용·설치 조건은 구현과 함께 알려준다. 한국어 지원 방법과 내부 처리 방식은 담당자가 정한다.

## TTS — 앱 계약 준비

`SpeechOutputEngine.speak(text: String): EngineResult<Unit>`인 suspend 함수다. 앱이 읽을 문장을 전달하고, 엔진이 실제 재생을 끝내면 성공을 반환한다. 재생 요청이 수락된 시점을 완료로 반환하지 않는다. 사용할 수 없거나 재생에 실패하면 실패를 반환한다.

앱은 새 안내 전에 이전 호출을 취소하며, 사용자 중단·세션 종료·음성 입력 시작 시에도 취소한다. **호출 코루틴 취소는 실제 발화 중단과 대기 발화 폐기**를 뜻한다. 엔진이 자체적으로 과거 문장을 계속 읽거나 취소 후 성공 콜백을 적용하지 않는다. 발화 속도·음성 선택 등은 담당자가 설계하며 앱 계약에는 문장과 완료·실패·취소만 둔다.

## 연결 위치와 전달물

아래는 `android/app/src/` 기준이며 `…`는 `java/com/barohelp/app`이다.

| 위치 | 용도 |
|---|---|
| `main/…/engine/SpeechRecognitionEngine.kt`, `EngineResult.kt` | 현행 STT 이벤트와 공통 결과·오류 |
| `main/…/accessibility/ScreenObservation.kt` | 현행 `ScreenBounds` 좌표 자료형 |
| `main/…/engine/OcrEngine.kt`, `SpeechOutputEngine.kt` | 이미지·frameId·줄별 원문/좌표, 발화 완료/취소 계약 |
| `main/…/BaroHelpApplication.kt` | createAppComponents(context)의 엔진을 캡처/OCR·음성 세션 소비부에 주입. 실제 구현·의존성·자산은 전달 후 교체 |
| debug/release의 `…/AppComponentsFactory.kt` | 빌드별 엔진 선택. 현재 STT는 대체/미연결 구현 |
| `main/…/session/HelpSessionController.kt` | STT의 `startVoice`·`finishVoice`·`cancelVoice`·`listen`. TTS 문장 선택/취소 연결. OCR은 접근성 게이트웨이의 캡처/검증 소비부가 담당 |
| `debug/…/dev/FakeEngines.kt`, `FakeIntegrationEngines.kt` | 현행 STT와 새 OCR/TTS 대체 구현. 이미지를 인식하거나 소리를 재생하지 않으며 테스트 지정 값·지연·실패·취소만 재현 |

공통 `EngineError`는 `NOT_AVAILABLE`(사용 불가), `TIMEOUT`(시간 초과), `FAILED`(처리 실패)를 사용하고 코루틴 취소를 실패값으로 바꾸지 않는다. 엔진 구현과 의존성·준비 조건, 입출력 예시, 실기기 확인 결과를 전달한다. 앱 쪽 계약 반영과 연결은 앱 담당이 한다.

[OCR 비교](../reference/korean-ocr-benchmark.md)·[기존 TTS 구현 기록](https://github.com/CapstoneDesign-26-2/gemma4/blob/main/docs/voice-guidance-guide.md)은 참고 자료다. 검증은 [검증 지침](../verification/verification.md)을 따르고 성능 기준 기기는 S23이다. 원본 화면·음성의 무단 저장·전송은 하지 않으며, 외부 처리가 필요한 엔진은 적용 전에 앱 담당에게 알린다.


2026-11-08 앱 소비부 보완: OCR 시간 설정은 `AppComponents.ocrTiming`, 발화 대기는 `sessionTiming.speechOutputTimeoutMillis`로 전달한다. TTS 실패/시간 초과는 화면 진행을 유지하면서 세션당 한 번 알리고 완료·실패 결과도 읽는다. OCR 원문/좌표·엔진 계약은 그대로이며 시각/역명 줄 결합 차이는 앱에서 해석한다. 구성·테스트 구분과 실측 한계는 [연결 안내](engine-handoff.md)의 2026-11-08 항목을 따른다.


2026-11-08 읽기 재시도 보완: 앱은 빈 결과·일시 인식/캡처 실패를 제한된 횟수와 시간으로 다시 읽고 NOT_AVAILABLE는 반복하지 않는다. OcrEngine/OcrRequest/OcrResult 계약은 변경하지 않았다. 재시도는 앱이 새 캡처로 호출하며 클릭·예매 재실행과 구분한다. 기본 시간·횟수와 실기기 검증 한계는 [연결 안내](engine-handoff.md)를 따른다.

## Whisper 음성 인식 개발 빌드

- whisper.cpp 리비전 `d1be6fde11ac6e0407606b4e42fe72d34add8037`, NDK 25.2.9519653, CMake 3.22.1과 다국어 `ggml-base.bin`을 준비한다. `-PwhisperCppDir=<소스 절대 경로>`로 arm64-v8a 네이티브 빌드를 선택한다.
- Debug 설치 후 모델을 앱 내부에 복사한다. 예: `adb push ggml-base.bin /data/local/tmp/ggml-base.bin`, `adb shell "run-as com.barohelp.app cp /data/local/tmp/ggml-base.bin files/ggml-base.bin"`, `adb shell rm /data/local/tmp/ggml-base.bin`. 앱을 완전히 종료하고 다시 시작한다.
- 파일이 있으면 앱의 마이크 권한 절차를 사용해 Whisper로 인식한다. 모델 없이 실행하면 대체 STT를 사용한다. 모델은 APK에 포함하지 않는다. Release 팩토리에는 연결하지 않는다.
- ‘다 말했어요’ 이후 음성 처리 중에도 취소할 수 있다. 취소하면 늦은 확정문은 버리고, 새 요청은 이전 네이티브 계산이 끝날 때까지 기다린다. 음성을 파일로 저장하거나 외부로 전송하지 않는다.

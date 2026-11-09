# OCR·음성 담당 — 1차 앱 연결 계약

> 2026-11-04 제안 계약 v1. 앱 담당이 먼저 제시하고 담당자는 이 계약으로 구현하되, 문제가 있으면 변경을 요청한다. OCR·TTS는 새 제안이고 STT는 현재 코드 계약을 기준으로 한다. **실제 엔진 연결은 아직 없다.**

## 맡을 기능

| 기능 | 담당 구현 | 앱의 역할 |
|---|---|---|
| OCR | **ML Kit 한국어 번들**로 이미지의 글자·영역 좌표 반환 | 캡처·화면 식별, 결과를 화면 요소·규칙·강조와 연결 |
| STT | 사용자 음성을 한국어 요청 문장으로 변환. 엔진은 담당자가 선정 | 마이크 권한·사용자 입력 흐름, 확정문을 AI 요청 해석에 전달 |
| TTS | 전달받은 한국어 안내 문장 재생·중단. 엔진은 담당자가 선정 | 읽을 문장·호출 시점 결정, 세션 종료·중단과 연결 |

앱의 1차 목표는 정상 흐름으로 열차·좌석 선택과 필요한 예매 단계를 진행하고 **결제 실행 직전**에 멈추는 것이다(2026-11-05 변경). 예매 이후 화면·정지 기준은 추가 실기기 확인이 필요하며, 2026-11-10 데모 연결·검증은 [라이브 데모 계획](../../../plan/korail-live-demo.md)을 따른다. 상세 목표 계약은 [AI 담당 안내](ai-integration.md)의 제안 범위를 따른다. 엔진 선정·인식과 후처리·자원 관리 등 내부 설계는 담당자가 맡는다. 엔진이 직접 열차 선택이나 예약을 실행하지 않는다.

## OCR — 새 제안

제안 호출: `recognize(request): EngineResult<OcrResult>`인 suspend 함수. 아래 이름은 앱 연결용 제안이며 별도 서버를 요구하지 않는다.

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

## TTS — 새 제안

제안은 `SpeechOutputEngine.speak(text: String): EngineResult<Unit>`인 suspend 함수다. 앱이 읽을 문장을 전달하고, 엔진이 실제 재생을 끝내면 성공을 반환한다. 재생 요청이 수락된 시점을 완료로 반환하지 않는다. 사용할 수 없거나 재생에 실패하면 실패를 반환한다.

앱은 새 안내 전에 이전 호출을 취소하며, 사용자 중단·세션 종료·음성 입력 시작 시에도 취소한다. **호출 코루틴 취소는 실제 발화 중단과 대기 발화 폐기**를 뜻한다. 엔진이 자체적으로 과거 문장을 계속 읽거나 취소 후 성공 콜백을 적용하지 않는다. 발화 속도·음성 선택 등은 담당자가 설계하며 앱 계약에는 문장과 완료·실패·취소만 둔다.

## 연결 위치와 전달물

아래는 `android/app/src/` 기준이며 `…`는 `java/com/barohelp/app`이다.

| 위치 | 용도 |
|---|---|
| `main/…/engine/SpeechRecognitionEngine.kt`, `EngineResult.kt` | 현행 STT 이벤트와 공통 결과·오류 |
| `main/…/accessibility/ScreenObservation.kt` | 현행 `ScreenBounds` 좌표 자료형 |
| `main/…/BaroHelpApplication.kt` | 현재 `AppComponents.speech` 주입. OCR·TTS 구성 항목은 새로 연결할 대상 |
| debug/release의 `…/AppComponentsFactory.kt` | 빌드별 엔진 선택. 현재 STT는 대체/미연결 구현 |
| `main/…/session/HelpSessionController.kt` | STT의 `startVoice`·`finishVoice`·`cancelVoice`·`listen`. TTS 호출·취소와 OCR 화면 연결은 앱에서 반영할 대상 |
| `debug/…/dev/FakeEngines.kt` | 현재 STT 대체 구현 예시 |

공통 `EngineError`는 `NOT_AVAILABLE`(사용 불가), `TIMEOUT`(시간 초과), `FAILED`(처리 실패)를 사용하고 코루틴 취소를 실패값으로 바꾸지 않는다. 엔진 구현과 의존성·준비 조건, 입출력 예시, 실기기 확인 결과를 전달한다. 앱 쪽 계약 반영과 연결은 앱 담당이 한다.

[OCR 비교](../reference/korean-ocr-benchmark.md)·[기존 TTS 구현 기록](https://github.com/CapstoneDesign-26-2/gemma4/blob/main/docs/voice-guidance-guide.md)은 참고 자료다. 검증은 [검증 지침](../verification/verification.md)을 따르고 성능 기준 기기는 S23이다. 원본 화면·음성의 무단 저장·전송은 하지 않으며, 외부 처리가 필요한 엔진은 적용 전에 앱 담당에게 알린다.

## ML Kit OCR 구현 초안 (2026-11-09)

feat/ocr-mlkit의 MlKitOcrEngine은 제안 v1을 기준으로 작성한 구현 초안이다. 앱 담당의 계약·새 의존성 리뷰 대상이며 AppComponents 주입·화면 캡처·코레일 조작은 아직 없다. 기존 STT/TTS 연결 상태는 바꾸지 않는다.

```kotlin
val engine = MlKitOcrEngine()
val result = engine.recognize(OcrRequest(frameId, uprightBitmap))
```

- 의존성은 com.google.mlkit:text-recognition-korean:16.0.1 번들이다. 모델의 최초 동적 다운로드를 요구하지 않는다. https://developers.google.com/ml-kit/vision/text-recognition/v2/android
- OcrRequest/OcrResult/OcrLine은 engine/OcrResult.kt, 구현은 ocr/MlKitOcrEngine.kt다. 원문을 보존하고 null·퇴화 좌표는 제외하며 이미지 경계로 제한한다. 축소·자르기 없이 정방향 원본 크기로 처리한다.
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

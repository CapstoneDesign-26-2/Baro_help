# 유사 Android 보조 서비스와 기술 스택 분석

조사일: 2026-10-31. 목적은 Baro Help의 앱 기반 기술을 실제 사례와 비교해 선택하는 것이다. 모델 학습·요청 판단 모델 구현은 범위 밖이며, 음성·OCR·접근성·안내·실행 제어를 다룬다.

## 조사 방법과 결론의 범위

- 제작자의 공식 안내와 원본 저장소의 README·빌드 설정·실제 구현을 확인했다. 검색 요약·블로그 재인용·스타 수를 채택 근거로 삼지 않았다.
- 아래에서 **확인**은 공개 문서/소스 사실, **판단**은 Baro Help에 적용하는 설계 해석이다. 공개 소스 확인과 APK 빌드·실기기 성능 측정은 구분한다. 이번 조사에서 외부 앱을 설치하거나 실행하지 않았다.
- 고령층 한국어 사용, 외부 앱 조작, 오버레이 안내, 온디바이스 처리를 모두 충족하면서 내부 구현까지 공개한 동일 서비스는 이번 조사에서 확인하지 못했다. 기능별로 가까운 사례를 나눠 비교했다.
- 기존 [앱 기반 계획](../../../plan/archive/android-app-foundation.md)은 제안이다. 사례에서 사용했다는 사실만으로 해당 기술의 우리 기기 성능이나 제품 적합성이 입증되지는 않는다.

## 비교 대상

| 프로젝트 | 서비스와 닮은 부분 | 확인한 핵심 기술 | 그대로 적용하기 어려운 점 |
|---|---|---|---|
| Google Voice Access | 음성으로 화면 대상 선택·조작, 모호한 대상 되묻기 | 번호/격자 표시와 음성 명령 UX를 공식 안내로 확인 | 내부 STT·OCR·UI 프레임워크는 확인 불가. 공식 명령 언어 목록에 한국어 없음 |
| Mobilerun Portal(이전 Droidrun Portal) | 외부 앱 화면 관찰·강조·조작 | Kotlin, Views/ViewBinding, AccessibilityService, 접근성 오버레이, 캡처, HTTP/WS·ADB 연결 | 외부 자동화 제어용 포털. 고령층 안내 앱이나 온디바이스 모델 실행 제품과 동일하지 않음 |
| GKD | 화면 조건에 맞는 대상 찾기와 반복 조작 | Kotlin, Compose 계열 UI, Coroutines, 접근성 노드 선택자·규칙, 노드/좌표 클릭 구분 | 사용자 자연어 요청·음성 안내보다 규칙 자동 클릭에 집중 |
| AutoJs6 | 접근성 + 화면 이미지 인식을 함께 쓰는 자동화 | Kotlin/Java, ML Kit OCR, RapidOCR, PaddleOCR 플러그인, OpenCV | 범용 스크립팅 플랫폼. ML Kit 구현은 중국어 옵션이며 한국어 성능 증거가 아님 |
| Phone Whisper | 플로팅 버튼 → 음성 인식 → 외부 앱 입력 | Kotlin, Views, 접근성 오버레이, AudioRecord, sherpa-onnx 로컬 추론 | 소규모 MVP이며 입력 필드 제약 존재. 화면 이해·예약 흐름은 제공 근거 없음 |
| FUTO Voice Input | Android에서 직접 모델을 실행하는 다국어 음성 입력 | Kotlin/Compose, AudioRecord, VAD, 네이티브 추론 연결, Whisper 등 | 입력 도구이며 외부 앱 안내 서비스가 아님. 배포판별 차이·연결 API·소스 라이선스 확인 필요 |
| Google TalkBack | 화면 관찰 결과를 끊김 없이 음성으로 안내 | Android TextToSpeech, 엔진·언어·발화 콜백·실패 처리 | 화면 읽기 보조 도구. 자연어 목표를 수행하는 에이전트 구조로 볼 수 없음 |

각 행의 세부 근거는 아래 해당 사례에 연결한다.

## 사례별 구현과 적용 판단

### 1. Google Voice Access: 음성 조작 UX 참고, 한국어 엔진 선정 근거와 구분

**확인:** 공식 안내는 화면의 이름으로 대상 선택, 여러 대상이 일치할 때 번호로 재질문, 인식문/응답 표시, 시작·중단 버튼을 설명한다. 지원 명령 언어는 영어·스페인어·독일어·이탈리아어·프랑스어·포르투갈어·일본어이며 한국어는 목록에 없다. [공식 명령 안내](https://support.google.com/accessibility/android/answer/6151854?hl=en)

**판단:** Baro Help도 인식문을 보여주고 잘못 들으면 수정하게 하며, 같은 이름의 대상이 여러 개면 되물어야 한다. 반면 Voice Access의 성공을 근거로 한국어 STT나 내부 OCR 엔진을 추정할 수 없다. 번호/격자 선택은 대상 선택 실패 시 고려할 보완 UX이며 첫 구현 필수 기능으로 추가하지 않는다.

### 2. Mobilerun Portal: 관찰·실행·표시 분리의 직접 사례

**확인:** 원래 Droidrun 주소는 Mobilerun Portal로 연결된다. 조사 SHA는 `a4f7f4164db2507e66dcd85b71f99d27e93047f8`이다.

- [빌드 설정](https://github.com/droidrun/mobilerun-portal/blob/a4f7f4164db2507e66dcd85b71f99d27e93047f8/app/build.gradle.kts)은 Kotlin Android, ViewBinding, AppCompat·Material·RecyclerView·WebSocket 등을 선언한다. Compose 앱이라고 기록하면 부정확하다.
- [README](https://github.com/droidrun/mobilerun-portal/blob/a4f7f4164db2507e66dcd85b71f99d27e93047f8/README.md)는 접근성 트리·전체 상태·캡처·입력 기능을 외부 제어 경로로 제공한다. 이는 모델과 Android 실행부를 분리할 수 있는 사례다.
- [OverlayManager](https://github.com/droidrun/mobilerun-portal/blob/a4f7f4164db2507e66dcd85b71f99d27e93047f8/app/src/main/java/com/mobilerun/portal/ui/overlay/OverlayManager.kt)는 `TYPE_ACCESSIBILITY_OVERLAY`를 쓰며 캡처를 위한 오버레이 숨김 기능도 둔다.
- [ActionDispatcher](https://github.com/droidrun/mobilerun-portal/blob/a4f7f4164db2507e66dcd85b71f99d27e93047f8/app/src/main/java/com/mobilerun/portal/service/ActionDispatcher.kt)는 명령을 구분해 실행 API로 전달한다. 명령 전달 성공이 사용자 목표 완료를 의미한다는 근거는 아니다.

**판단:** 앱 안에서도 화면 관찰, 오버레이, 허용된 동작 실행, 요청 판단을 나눌 이유가 있다. 모델 담당자가 Android 서비스 객체를 직접 소유하지 않게 한다. 외부 포털의 HTTP/WS·ADB 구조는 원격 제어 요구를 위한 것이므로 우리 앱 내부 모델 연결에 기본 도입하지 않는다. 자체 오버레이가 OCR 입력에 섞이지 않게 처리할 필요도 실제 구현 사례로 확인된다.

### 3. GKD: 화면 조건과 실행 방법을 명시하는 규칙 기반 처리

**확인:** 조사 SHA는 `12b438b822cf3763459ad1bdd8d3ff2d945f6c95`이다. [빌드 설정](https://github.com/gkd-kit/gkd/blob/12b438b822cf3763459ad1bdd8d3ff2d945f6c95/gkd-app/build.gradle.kts)에 Kotlin Multiplatform·Compose·Material 3·Coroutines와 Android 측 Shizuku 의존성이 있다. 최신 소스를 순수 단일 Android 모듈로 설명해서는 안 된다.

[공식 규칙 안내](https://gkd.li/guide/subscription)는 앱 ID·Activity·노드 속성으로 대상을 찾고 실행 횟수·매칭 시간 등을 제한하는 예를 제공한다. [ActionPerformer](https://github.com/gkd-kit/gkd/blob/12b438b822cf3763459ad1bdd8d3ff2d945f6c95/gkd-app/src/androidMain/kotlin/li/gkd/app/matching/action/ActionPerformer.kt)는 노드 클릭과 중심 좌표 클릭을 구분하며, 일반 클릭 경로에서 클릭 가능한 노드 동작을 먼저 시도한다.

**판단:** 첫 지원 앱의 안정적으로 알려진 화면은 패키지·화면 조건과 노드 선택 규칙으로 처리할 근거가 있다. 매 단계 화면 전체를 모델에 보내는 구조만 선택할 이유가 없다. 다만 GKD의 전체 선택자 문법·구독 배포 체계·KMP·Shizuku를 함께 가져오는 것은 현재 요구보다 크다. 우리에게 필요한 것은 한 시나리오의 조건 검사·허용 동작·횟수 제한이다.

### 4. AutoJs6: OCR 엔진은 교체 가능한 선택이며 언어별로 검증해야 함

**확인:** 조사 SHA는 `ed3eb10e88db5a8425fd94bdddefa4176e5e1c94`이다. [빌드 설정](https://github.com/SuperMonster003/AutoJs6/blob/ed3eb10e88db5a8425fd94bdddefa4176e5e1c94/app/build.gradle.kts)에 ML Kit 중국어, RapidOCR, OpenCV, PaddleOCR 관련 모듈이 있다. [OcrMLKit](https://github.com/SuperMonster003/AutoJs6/blob/ed3eb10e88db5a8425fd94bdddefa4176e5e1c94/app/src/main/java/org/autojs/autojs/runtime/api/OcrMLKit.kt)은 `ChineseTextRecognizerOptions`를 사용하고 텍스트·신뢰도·사각형 결과를 구성한다.

[PaddleOCR PP-OCRv5 플러그인 안내](https://github.com/SuperMonster003/AutoJs6-Plugin-Paddle-OCR-PP-OCRv5/blob/master/.readme/README-en.md)는 ONNX Runtime 기반 검출/인식, 한국어 variant, 이미지·캡처 입력과 텍스트·좌표 출력을 명시한다. 한국어 모델 자체는 [PaddleOCR 원본 모델 목록](https://github.com/PaddlePaddle/PaddleOCR/blob/main/docs/version3.x/module_usage/text_recognition.md)에서도 확인된다.

**판단:** ML Kit는 Android 자동화에 실제 사용된 선택지다. 그러나 AutoJs6의 중국어 구현이 한국어 우위를 증명하지는 않는다. 초기 ML Kit 한국어 번들을 시험하고, 실패 화면이 많으면 PP-OCRv5 한국어 모델과 비교한다. 처음부터 세 엔진·OpenCV·플러그인 체계를 모두 탑재할 이유는 없다.

### 5. Phone Whisper: 오버레이와 로컬 STT를 연결한 작은 Android 구현

**확인:** 조사 SHA는 `e6518cda437ed2c266f36cf476db857fa2690d87`이다.

- [WhisperAccessibilityService](https://github.com/kafkasl/phone-whisper/blob/e6518cda437ed2c266f36cf476db857fa2690d87/app/src/main/kotlin/com/kafkasl/phonewhisper/WhisperAccessibilityService.kt)는 접근성 오버레이, 16 kHz AudioRecord 녹음, 텍스트 삽입을 구현한다. 클립보드 대체 경로도 있다.
- [LocalTranscriber](https://github.com/kafkasl/phone-whisper/blob/e6518cda437ed2c266f36cf476db857fa2690d87/app/src/main/kotlin/com/kafkasl/phonewhisper/LocalTranscriber.kt)는 sherpa-onnx `OfflineRecognizer`를 사용하며 Whisper 등 모델 파일을 구분하고 int8 파일을 우선 탐색한다. 이 경로는 녹음 샘플을 받아 decode하는 방식이다.
- [빌드 설정](https://github.com/kafkasl/phone-whisper/blob/e6518cda437ed2c266f36cf476db857fa2690d87/app/build.gradle.kts)은 Kotlin·AppCompat, minSdk 30, arm64 ABI를 사용한다. Compose를 사용하는 사례는 아니다.
- [README](https://github.com/kafkasl/phone-whisper/blob/e6518cda437ed2c266f36cf476db857fa2690d87/README.md)는 모델 다운로드·저장과 커스텀 입력 필드의 삽입 한계를 설명한다. 로컬 모드 외에 클라우드·텍스트 후처리 모드도 있어 프로젝트 전체를 무조건 오프라인이라고 부를 수 없다.

**판단:** 시스템 인식 서비스에 의존하지 않는 로컬 STT도 Android 앱에 연결 가능하다. 다만 마이크 처리·모델 배포·메모리·추론 스레드·중단 처리가 앱 책임으로 늘어난다. 이 앱의 존재만으로 최신 Android의 모든 마이크 시작 경로나 한국어 정확도가 검증됐다고 볼 수 없다. 복사보다 구조 참고와 동일 기기 실험이 우선이다.

### 6. FUTO Voice Input: 로컬 음성 제품은 모델 외의 오디오 처리가 필요

**확인:** 조사 SHA는 `c4590aaebb8d4ba6bfb9ac11e802e6c0519daf9b`이다. [빌드 설정](https://github.com/futo-org/voice-input/blob/c4590aaebb8d4ba6bfb9ac11e802e6c0519daf9b/app/build.gradle)은 Compose·Material 3·Lifecycle·네이티브 빌드를 선언한다.

[AudioRecognizer](https://github.com/futo-org/voice-input/blob/c4590aaebb8d4ba6bfb9ac11e802e6c0519daf9b/shared/src/main/java/org/futo/voiceinput/shared/AudioRecognizer.kt)는 AudioRecord와 VAD를 사용한다. [WhisperGGML](https://github.com/futo-org/voice-input/blob/c4590aaebb8d4ba6bfb9ac11e802e6c0519daf9b/shared/src/main/java/org/futo/voiceinput/shared/ggml/WhisperGGML.kt)은 네이티브 추론·취소·해제 경계를 둔다. [README](https://github.com/futo-org/voice-input/blob/c4590aaebb8d4ba6bfb9ac11e802e6c0519daf9b/README.md)는 한국어를 언어 목록에 포함하지만 작은 모델의 언어별 품질 차이도 설명한다. 또한 외부 호출은 인식 Intent/IME를 안내하며 `SpeechRecognizer` API 미지원이라고 명시한다.

[공식 nightly 안내](https://docs.keyboard.futo.tech/improvements/voice-input-nightly-september-2026)는 Whisper 외 모델과 스트리밍 도입을 설명하지만, 언어 지원·기기 속도·발열에 따른 제약도 기록한다. 기존 README에 과거 사용으로 적힌 TensorFlow Lite를 현재 기본 엔진으로 소개하면 부정확하다.

**판단:** “Whisper를 넣는다”로 음성 기능 설계가 끝나지 않는다. 발화 종료 감지·무음·인식 중 표시·취소·언어·모델 설치·낮은 사양 처리가 필요하다. FUTO 설치가 Android `SpeechRecognizer`의 자동 대체 엔진이 된다고 가정하지 않는다. 우리 앱의 자체 녹음·추론 경로와 외부 앱 Intent 호출은 서로 다른 선택이다.

### 7. TalkBack: TTS는 OS 엔진을 쓰되 출력 제어는 앱의 책임

**확인:** 조사 SHA는 `229212fdf5842191d0a93fc95d9ca1423b346866`이다. [FailoverTextToSpeech](https://github.com/google/talkback/blob/229212fdf5842191d0a93fc95d9ca1423b346866/utils/src/main/java/com/google/android/accessibility/utils/output/FailoverTextToSpeech.java)는 Android `TextToSpeech`, 엔진 생성·언어 설정·발화 진행 콜백·큐 비우기·종료 처리를 사용한다.

**판단:** 짧은 한국어 안내를 위해 초기부터 자체 TTS 모델을 탑재할 필요성은 낮다. 플랫폼 TTS로 시작하되 한국어 로컬 음성 설치·읽기 속도·중단·STT와의 충돌을 앱에서 다룬다. TalkBack의 복잡한 엔진 전환 전체를 복제할 필요는 없다.

## 기술별 선택과 대안

### 언어·UI·아키텍처

| 결정 항목 | 근거와 선택 이유 | 대안 및 보류 이유 |
|---|---|---|
| Kotlin 네이티브 | Portal·GKD·Phone Whisper·FUTO에서 Android API와 직접 연결하는 구현 확인. 우리 핵심도 접근성·창·마이크·캡처라 플랫폼 경계가 많음 | Flutter/React Native도 네이티브 연동은 가능하지만 현재 Android 단일 대상에서 추가 연결 계층을 감수할 요구가 없음. 성능 열위로 단정하지 않음 |
| 앱 화면 Compose | FUTO·GKD의 실제 UI 의존성과 Android 공식 권고가 근거. 확인/설정/상태 기반 UI에 적합하다는 설계 판단 | Portal·Phone Whisper는 Views를 사용하므로 접근성 앱에 Compose가 필수는 아님. 팀 숙련도가 Views에 크게 치우쳤다면 재검토 |
| 강조 창 View/Canvas | Portal의 실제 오버레이와 앱의 단순 좌표 강조 요구에 대응 | Activity의 Compose UI를 서비스 창에 무조건 재사용하지 않음. 수명·포커스 복잡도는 별도 검증 |
| UI / 세션 / 플랫폼 기능 분리 | 모델 연결 교체, 서비스 수명, 관찰과 실행의 분리가 필요. Portal의 실행 경계·GKD의 동작 구분을 참고 | 계층마다 인터페이스·Repository·UseCase를 만드는 전체 Clean Architecture는 현재 필요 근거 없음 |
| 단일 모듈·수동 주입 | 초기 팀 규모와 아직 없는 앱 코드에 맞춘 최소 구성이라는 프로젝트 판단 | GKD의 다중 모듈·KMP 구조를 복제할 이유 없음. 독립 빌드/재사용 요구가 생기면 분리 |

Compose·ViewModel·단방향 상태·Coroutines/Flow의 일반 권고는 [Android 공식 아키텍처 문서](https://developer.android.com/topic/architecture/recommendations)에 근거한다. 개별 사례에 ViewModel/StateFlow 사용을 확인하지 않은 경우 그 프로젝트의 사용 기술로 추가하지 않았다.

### OCR: ML Kit 우선 실험, PP-OCRv5를 비교 후보로

> 2026-11-03 팀장 결정으로 ML Kit 한국어 번들을 사용한다. 실측 근거는 [한국어 OCR 비교](korean-ocr-benchmark.md)다. 아래는 결정 전 조사 기록이다.

| 후보 | 장점/비용 | 현재 판단 |
|---|---|---|
| ML Kit 한국어 번들 | Android API에서 Bitmap 처리·좌표 결과를 제공하고 번들로 모델 다운로드 전 대기를 피함. 한국어 API를 공식 제공 | **첫 통합 후보 유지.** 한글+숫자+시각·요금의 정확도 우위는 미확인 |
| PP-OCRv5 한국어 + ONNX Runtime | AutoJs6 플러그인 사례와 한국어 모델 존재. 모델/전후처리 선택권이 큼 | **비교 후보.** 검출·인식 모델과 전처리·좌표 복원·ABI·배포를 관리해야 하므로 초기 비용 증가라는 판단 |
| Tesseract4Android | Tesseract를 Android에서 실행하는 대안. 별도 학습 데이터 배치가 필요 | 초기 통합 후보에서 보류. 대상 화면에서 더 낫다는 실측이 있으면 재평가. 한국어 열위라고 단정하지 않음 |

ML Kit의 번들/다운로드 차이와 한국어 인식 생성법은 [공식 Android 문서](https://developers.google.com/ml-kit/vision/text-recognition/v2/android), Tesseract의 Android 연결·데이터 설치는 [Tesseract4Android 원본 안내](https://github.com/adaptech-cz/Tesseract4Android/blob/master/README.md)를 확인했다. 카메라 문서 인식과 외부 앱 화면 캡처는 입력 획득 단계가 다르므로 CameraX를 기본 의존성으로 추가하지 않는다.

### STT: 시스템 API 확정에서 비교 평가로 변경

**구분:** SpeechRecognizer는 Android 연결 API, Whisper는 모델 계열, sherpa-onnx·whisper.cpp는 모델을 실행하는 런타임/구현이다. 서로 같은 층의 대안처럼 비교하지 않는다.

| 경로 | 장점 | 비용·불확실성 | 선정 상태 |
|---|---|---|---|
| Android 온디바이스 SpeechRecognizer | 직접 모델 배포·JNI·오디오 전처리 부담을 줄임 | 기기 서비스·한국어 지원·언어 데이터에 의존, 정확한 내부 모델을 앱이 고정하기 어려움 | 기준선 후보. 기기 검증 전 제품 기본값으로 확정하지 않음 |
| AudioRecord + sherpa-onnx + 한국어 지원 모델 | Phone Whisper에 실제 연결 사례. 앱에서 모델 버전과 추론 경로 관리 가능 | 모델 파일·오디오 수명·스레드·메모리·VAD 등을 앱이 관리. 런타임이 지원하는 모든 모델이 한국어를 지원하는 것은 아님 | Whisper 다국어 소형 모델 등을 정확한 식별자로 고정해 비교할 후보 |
| AudioRecord + whisper.cpp 계열 | FUTO의 네이티브 Whisper 연결 사례와 whisper.cpp Android 예제 존재 | 네이티브 빌드·양자화·취소·스트리밍 구현·모델 크기 선택 필요 | sherpa 경로와 같은 Whisper 모델 계열을 쓸 때도 런타임 차이는 따로 비교 |
| ML Kit GenAI Speech Recognition | 공식 Basic/Advanced 온디바이스 경로·스트리밍·한국어 목록 제공 | 조사 시 API가 alpha. Advanced는 제한된 기기, Basic 한국어는 beta. SDK 설치 가능과 실제 기기 가용성은 다름 | 최신 대안으로 기록하되 초기 기본 의존성은 보류 |

시스템 경로의 API 31 가용성·생성 조건은 [SpeechRecognizer 공식 API](https://developer.android.com/reference/android/speech/SpeechRecognizer), 자체 Whisper Android 실행은 [whisper.cpp 예제](https://github.com/ggml-org/whisper.cpp/blob/master/examples/whisper.android/README.md), 신규 ML Kit 상태·한국어·기기 제약은 [공식 STT 안내](https://developers.google.com/ml-kit/genai/speech-recognition/android)를 확인했다. ML Kit OCR과 ML Kit GenAI STT는 서로 다른 API·배포 조건이다.

**우리에게 중요한 판단:** 고령층 발음·느린 말·역명·날짜·인원에서 어느 경로가 낫다는 공개 사례 기반 결론은 내릴 수 없다. 작은 모델·양자화 모델이 항상 충분하다고 전제하지 않는다. 앱 기반을 먼저 고정해도 STT 엔진은 평가 후 선정할 수 있다.

## 구현 전 비교 실험과 채택 조건

아래 수량은 **앞으로 수행할 최소 실험 제안**이며 완료 기록·통계적 성능 보증·팀 합의 수치가 아니다. 기존 제품 검증 명령은 [검증 지침](../verification/verification.md)에서 Unit / Integration / App E2E 모두 미정의다.

| 실험 | 동일하게 맞출 조건 | 기록할 값 | 채택 판단 |
|---|---|---|---|
| STT | 같은 기기·한국어 문장 30개 이상·조용함/소음·느린 발화/중간 쉼. 파일 입력 가능 경로는 같은 파일 사용, 시스템 마이크 전용 경로는 재생 조건을 기록해 별도 비교 | CER, 역명·날짜·시간·인원 정확 일치율, 조기 발화 종료율, 발화 종료→확정문 p50/p95, 설치 크기, 최대 메모리, 무음 오인식, 오프라인 성공 | 한국어 오프라인 경로가 실제 동작하고 중요 조건 오류를 사용자가 수정 가능해야 함. 목표 정확도·지연·메모리 한도는 시연 기기와 요구에 맞춰 측정 전 확정 |
| OCR | 개인정보 없는 동일 화면 이미지 20개 이상. 한글·숫자·열차 카드·작은 글자·배경 대비·확대 조건 구분 | 중요 필드 정확 일치율, 누락/잘못된 추가, 텍스트 위치 일치, 지연 p50/p95, 메모리, 초기 설치/실행 준비 | ML Kit 실패 유형이 제품 흐름을 막으면 PP-OCRv5 비교. 모델 벤치마크 숫자를 UI 정확도로 대체하지 않음 |
| 접근성·오버레이 | 테스트 화면과 첫 대상 앱에서 같은 단계 | 읽을 수 있는 필드, 노드 동작 지원, 창/좌표 일치, 캡처에 자체 UI 포함 여부, 회전/키보드/취소 결과 | 읽고 조작한 뒤 기대 상태를 재관찰할 수 있어야 함. 좌표 클릭 성공만으로 단계 성공 판정 금지 |
| TTS | 기기의 설치된 한국어 로컬 음성·비행기 모드·속도 설정 | 준비/발화 지연, 발음 이해 가능성, 중단과 재녹음 충돌 | 기본 TTS가 요구를 충족하면 자체 TTS 모델 추가 안 함 |

STT/OCR와 향후 요청 판단 모델을 동시에 올리는 경우 총 메모리·발열·응답 지연은 별도 측정한다. 영어 데모나 고성능 PC 측정치를 갤럭시 한국어 품질로 옮기지 않는다.

## 기존 제안에 대한 변경과 유지

| 기존 제안 | 조사 후 판단 |
|---|---|
| Kotlin·Compose | Kotlin 유지, Compose는 앱 화면 권장안 유지. 외부 서비스 창의 단순 강조는 Views로 시작. 유사 프로젝트가 모두 Compose를 쓴다는 설명은 금지 |
| 시스템 온디바이스 STT 우선 | **최종 선택 보류로 강화.** 시스템 경로와 자체 로컬 모델 경로를 비교한 뒤 결정 |
| ML Kit 한국어 번들 | 통합 편의와 한국어 제공을 근거로 첫 후보 유지. AutoJs6 사용 사례는 자동화 적용 근거이며 한국어 성능 근거는 아님 |
| 기본 TTS | TalkBack 사례를 추가 근거로 유지. 오프라인 한국어 음성 가용성은 기기 검증 |
| API 31 이상 | **제품 minSdk 확정 근거로는 부족.** 시스템 STT 경로의 API 조건일 뿐, 자체 STT·사용자 기기 분포·모델 런타임을 함께 보고 결정 |
| 접근성 우선·OCR 보완 | GKD의 노드 규칙과 AutoJs6의 OCR 사례를 참고해 유지. OCR을 임의 좌표 실행 권한으로 사용하지 않음 |
| 단일 모듈·수동 주입·DataStore | 외부 서비스들의 공통 스택이라는 주장이 아닌 작은 초기 앱·소량 설정이라는 우리 범위에 따른 판단으로 유지 |

## 남은 확인과 재사용 경계

- 실제 시연 기기·OS·한국어 인식/음성 엔진·오프라인 데이터 설치 상태는 확인 필요다. 특정 엔진의 최종 선정은 아직 하지 않았다.
- 화면 조작 앱의 트리 접근·동작 성공·언어 품질과 고령층 사용자 경험을 각각 검증한다. 기존 프로토타입의 오입력 차단·자동 어려움 감지는 이 조사로 구현 가능성이 확정되지 않았다.
- 소스 열람과 코드 편입은 다른 행동이다. Portal의 LICENSE는 AGPL 계열 문구, GKD는 GPL, AutoJs6는 MPL, Phone Whisper는 Apache, FUTO는 Source First 별도 조건을 둔다. 엔진·가중치도 각각 조건을 확인해야 한다. 이번에는 코드를 편입하지 않았다.
- 이 기록은 기술적 설계 참고다. 외부 프로젝트의 권한·원격 제어·로그·업데이트 구성을 제품 기본값으로 복제하지 않는다.

# Android 한국어 TTS 엔진 인계

## 구현과 연결 경계

speech/AndroidSpeechOutputEngine.kt는 기존 SpeechOutputEngine을 구현한다. 새 라이브러리/모델을 추가하지 않고 기기 기본 Android TextToSpeech 서비스를 사용한다. 특정 Samsung 패키지를 하드코딩하거나 다른 서비스로 직접 재시도하지 않는다. 기기의 기본 엔진 변경은 사용자가 한다.

2026-11-12 앱 담당이 debug 팩토리의 AppComponents.speechOutput에 AndroidSpeechOutputEngine(context)를 연결했다. release는 다른 엔진과 같이 NOT_AVAILABLE을 유지한다. 문장·호출 시점·취소·전체 제한시간은 기존 세션이 소유한다. STT 엔진과 독립적이며, 최종 통합은 팩토리 연결 후 별도 검증한다.

## 동작·준비 조건

- 기본 서비스 초기화를 최대 10초 기다린다. 초기화 실패/오프라인 한국어 voice 없음/데이터 미설치는 NOT_AVAILABLE, 초기화 시간 초과는 TIMEOUT이다.
- 기본 서비스의 voice 목록에서 한국어·네트워크 불필요·미설치 표시 없음 조건을 확인한다. 기본 voice가 조건을 만족하면 우선 사용하고 아니면 한국(KR)·품질·이름 순으로 선택한다. 한국어 voice가 없으면 자동 설치/클라우드 전환을 하지 않는다. 다운로드 UI도 열지 않는다.
- 한국어 언어 코드는 ko/kor, 국가 우선순위는 KR/KOR을 모두 인정한다. 플랫폼 Locale 자체는 변경하지 않는다.
- 일반 속도 1.0, 음성 콘텐츠/접근성 안내 AudioAttributes를 설정한다. 시스템 음량·라우팅·무음 상태는 강제 변경하지 않는다.
- 플랫폼 speak 반환은 수락일 뿐이다. utteranceId가 일치하는 onDone 이후 성공을 반환한다. onError/onStop은 실패이며, 코루틴 취소는 실패값으로 바꾸지 않는다. 빈/플랫폼 최대 길이 초과 문장은 FAILED다.
- 한 엔진 인스턴스는 mutex로 호출을 직렬화한다. 앱은 새 안내 전에 기존 호출을 cancelAndJoin해야 한다. 대기 중 취소는 기존 발화를 멈추지 않는다. 다른 인스턴스를 동시에 만들지 않는다.
- 요청마다 TextToSpeech를 초기화하고 완료/실패/취소 finally에서 stop·shutdown을 호출한다. 정리는 NonCancellable/Main에서 다음 요청 전에 수행하며, 정리 예외는 원래 결과/취소를 가리지 않도록 처리한다. 장기 보관 API가 필요 없는 대신 요청별 초기화 지연이 있다.
- 취소/실패 후 늦은 콜백은 그 요청의 deferred에만 연결된다. 다음 요청 결과나 제품 세션을 변경하지 않는다. 재생 정지는 플랫폼 서비스에 의존하므로 기기 청취로 확인한다.
- 앱에서 음성/안내 원문을 파일·제품 진단 로그로 저장하지 않는다. 설치된 서비스는 별도 프로세스이며, 서비스 전체 수집 정책/오프라인 동작 검증 완료를 뜻하지 않는다.

Android 11+의 TTS 서비스 조회를 위해 Manifest에 android.intent.action.TTS_SERVICE queries를 추가했다. 권한/서비스 선언을 추가하지 않는다. 연결 시 Manifest 변경과 동작은 팀장 리뷰에 함께 제시한다.

공식 근거: [TextToSpeech](https://developer.android.com/reference/android/speech/tts/TextToSpeech), [UtteranceProgressListener](https://developer.android.com/reference/android/speech/tts/UtteranceProgressListener). 요청 수락과 실제 발화 완료, shutdown 및 서비스 조회 요구를 구분한다.

## 빌드와 기기 테스트

android 폴더에서 실행한다. Windows는 `gradlew.bat`을 쓴다.

```text
./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease :app:lintDebug :app:assembleDebugAndroidTest
```

AndroidSpeechOutputEngineTest는 실제 소리가 나는 명시 실행 전용이다. 기본 기기 테스트에서는 `ttsProbe` 플래그가 없어 생략된다. 이는 지원/재생 성공이 아니다. 플래그로 실행했을 때 한국어 엔진이 없으면 실패한다.

기기 설치 전에 활성 세션을 종료한다. `install -r`로 앱/테스트 APK를 설치하고 앱 삭제/데이터 초기화를 하지 않는다.

```text
adb -s <serial> shell am instrument -w -r -e class com.barohelp.app.speech.AndroidSpeechOutputEngineTest -e ttsProbe true com.barohelp.app.test/androidx.test.runner.AndroidJUnitRunner
```

자동 점검: 빈/긴 입력 실패, 초기화 전/중 취소 후 재요청, 한국어 onDone 완료, 시간 기반 긴 요청 취소·대기 요청 취소 격리·후속 재생 성공. 초기화 단계 정확한 취소 타이밍이나 실제 스피커 음량/발음·물리적 중단은 자동 테스트로 확정하지 않는다.

사용자 수동 확인: 한국어가 실제로 들림, 긴 안내가 약 3초 후 끊김, '이 대기 문장은…'이 들리지 않음, 중단 후 새 안내가 들림. 앱 통합 후에는 세션 종료/음성 입력 시작 시 발화 중단도 별도 확인한다. S23+와 기준 S23을 구분한다.

### 승차권 취소 안내 청취 (#43)

테스트용 실제 예약이 없을 때는 합성 예약 카드·확인창·취소 후 빈 목록을 `KorailFlowRules`에 전달해 T03~T05 안내를 얻는다. Android TTS가 세 문장을 재생하고 완료 콜백을 확인한다. 코레일톡 앱 화면이나 실제 예약 데이터는 읽지 않는다.

```text
adb -s <serial> shell am instrument -w -r -e ttsProbe true -e ticketTtsProbe true -e class com.barohelp.app.speech.AndroidSpeechOutputEngineTest#speaksSyntheticReservationCancellationPrompts com.barohelp.app.test/androidx.test.runner.AndroidJUnitRunner
```

도움 세션을 닫은 뒤 기기의 ‘안내 듣기’를 누르고 숫자·따옴표 읽기와 문장 끝의 끊김을 청취한다. `ticketTtsCompleted`는 엔진 완료 콜백이며, 자연스러움은 청취 결과로 판단한다. 실제 코레일톡 예약 취소 경로와는 별도 검증이다.

## 검증 상태 (2026-11-09)

엔진 단독 구현과 1차 검증을 마쳤다. 수치와 조건은 [검증 지침](../verification/verification.md)의 Android TTS 절, 첫 실기기 실패(NOT_AVAILABLE)와 Samsung `kor/KOR` 원인은 [2026-11-09 리포트](../../../reports/2026-11-09.md)를 따른다.

- 확인: Unit 133개 실패/오류/생략 0, Debug/Release/androidTest APK 생성, Lint 오류 0. S23+ SM-S916N/API 34 기본 Samsung TTS에서 지정 기기 테스트 3개 통과. 사용자가 실제 음성, 긴 안내 중간 중단, 취소한 대기 문장 미재생, 중단 후 새 안내 재생을 청취로 확인했다. 네트워크를 끈 상태에서도 설치된 한국어 음성으로 같은 3개가 통과했다.
- 2026-11-12 debug 연결 후 SM-X520: 앱 세션의 입력 안내·첫 확인 문장이 재생됐다(logcat 재생 시작·종료, `tts.failed` 없음). 상태 진입부터 재생까지 첫 문장 약 1.4초, 이후 약 0.3초. 이 기기의 Samsung TTS는 제3자 앱 연결을 거부해 플랫폼이 Google TTS 한국어 로컬 음성으로 대체했다. 접근성 용도 재생이지만 독립 접근성 음량이 꺼져 있어 미디어 음량을 따른다.
- 미검증: 사용자 청취와 음성 입력·세션 종료 연동, 코레일톡 전체 흐름의 발화, 서비스/한국어 데이터 미설치·오류의 기기 재현, 다른 엔진·초기 음성 설치, 기준 기기 S23.

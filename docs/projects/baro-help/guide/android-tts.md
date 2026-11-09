# Android 한국어 TTS 엔진 인계

## 구현과 연결 경계

speech/AndroidSpeechOutputEngine.kt는 기존 SpeechOutputEngine을 구현한다. 새 라이브러리/모델을 추가하지 않고 기기 기본 Android TextToSpeech 서비스를 사용한다. 특정 Samsung 패키지를 하드코딩하거나 다른 서비스로 직접 재시도하지 않는다. 기기의 기본 엔진 변경은 사용자가 한다.

현재 Debug/Release 팩토리는 바꾸지 않았다. 앱 담당이 AppComponents의 speechOutput에 AndroidSpeechOutputEngine(context)를 전달하면 된다. 문장·호출 시점·취소·전체 제한시간은 기존 세션이 소유한다. 기존 OCR/STT 브랜치 머지는 필요 없다. 최종 통합은 최신 main 반영 후 별도 검증한다.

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

이 worktree의 android에서 Windows PowerShell로 실행한다. 이번 main 기반 엔진은 Whisper 소스를 요구하지 않는다.

```powershell
$env:JAVA_HOME = 'C:/Program Files/Android/Android Studio/jbr'
.\gradlew.bat '-Pandroid.overridePathCheck=true' :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease :app:lintDebug :app:assembleDebugAndroidTest --console=plain
```

AndroidSpeechOutputEngineTest는 실제 소리가 나는 명시 실행 전용이다. 기본 기기 테스트에서는 ttsProbe 플래그가 없어 3개가 생략된다. 이는 지원/재생 성공이 아니다. 플래그로 실행했을 때 한국어 엔진이 없으면 실패한다.

기기 설치 전에 기존 APK를 Git 제외 artifacts에 보존하고 활성 세션을 종료한다. 이 main 기반 APK에는 Whisper 연결이 없으므로 현재 STT APK와 구분한다. install -r로 앱/테스트 APK를 설치하고 앱 삭제/데이터 초기화를 하지 않는다. 테스트 후 기존 STT 앱을 복원할 수 있다.

```text
adb -s <serial> shell am instrument -w -r -e class com.barohelp.app.speech.AndroidSpeechOutputEngineTest -e ttsProbe true com.barohelp.app.test/androidx.test.runner.AndroidJUnitRunner
```

자동 점검: 빈/긴 입력 실패, 초기화 전/중 취소 후 재요청, 한국어 onDone 완료, 시간 기반 긴 요청 취소·대기 요청 취소 격리·후속 재생 성공. 초기화 단계 정확한 취소 타이밍이나 실제 스피커 음량/발음·물리적 중단은 자동 테스트로 확정하지 않는다.

사용자 수동 확인: 한국어가 실제로 들림, 긴 안내가 약 3초 후 끊김, '이 대기 문장은…'이 들리지 않음, 중단 후 새 안내가 들림. 앱 통합 후에는 세션 종료/음성 입력 시작 시 발화 중단도 별도 확인한다. S23+와 기준 S23을 구분한다.

## 검증 상태

구현 및 1차 검증 완료 상태다. 수정 후 Unit 133개 실패/오류/생략 0, Debug/Release/androidTest APK 생성, Lint 오류 0/경고 14/힌트 2를 확인했다. S23+의 Samsung TTS에서 지정 기기 테스트 3개가 모두 통과했다. 사용자는 실제 음성과 후속 청취에서 중단 순간·대기 문장 미재생·새 안내 재생을 모두 확인했다. 설치된 한국어 음성의 오프라인 재생도 아래 조건에서 확인했다. 초기화/한국어 데이터 없음/서비스 오류의 기기 재현, 다른 엔진·초기 음성 설치·S23·최종 앱 통합은 후속이다.

에이전트 빌드 시도는 권한 확장 실행에서도 Gradle 루프백 연결 오류로 컴파일 전에 중단됐다. 사용자 PowerShell 빌드가 필요하다. 현재 정상 재생·취소·오프라인 한국어 선택이 동작한다고 확정하지 않는다. 구현 점검에서 완료 deferred의 요청별 격리와 mutex 해제 전 정리, 기존 팩토리 불변을 확인했으며 정식 review는 빌드·기기 검증 후 수행한다.

### 첫 기기 실행 (2026-11-09)

사용자 빌드·Lint 재분석 성공 후 보고서에서 오류 0/경고 14/힌트 2를 확인했다. 초기 Unit XML은 130개 실패/오류/생략 0이다. S23+ SM-S916N/API 34, 기본 Samsung TTS에서 3개 테스트 중 입력 검사는 통과했고 재생을 요구하는 2개는 NOT_AVAILABLE로 실패했다(전체 0.168초). 실제 재생·취소 성공은 확인하지 못했다.

플랫폼 TextToSpeech 로그에서 Samsung 서비스 bind/connection/setup을 확인했고 설치된 Manifest의 TTS queries도 확인했다. 이 로그만으로 onInit 성공·한국어 voice 사용 가능을 확정하지 않는다. 원인 구분을 위해 재생 테스트 시작 전에 TTS_PLATFORM_DIAGNOSTIC을 출력하도록 추가했다. 초기화 상태/전체 음성 수/언어 코드/한국어 voice의 네트워크 요구 및 미설치 표시만 출력하며 문장·음성 이름은 내보내지 않는다. 추가 진단의 컴파일·재실행은 아직 대기 중이다. 제품 선택 조건은 바꾸지 않았다.

### 언어 코드 원인 확인 및 수정

사용자 재빌드 후 지정 재생 테스트의 플랫폼 진단에서 initStatus=0(SUCCESS), 전체 voice 9개, 언어 eng/kor, 한국어 6개가 모두 requiresNetwork=false/notInstalled=false임을 확인했다. voice.locale은 kor/KOR였고 기존 구현은 ko만 허용해 설치된 한국어를 제외했다. 이는 한국어 데이터 미설치가 아니라 구현의 언어 판정 오류다. 수정 전 테스트는 여전히 NOT_AVAILABLE로 실패했다.

ko/kor와 국가 KR/KOR을 함께 인정하도록 최소 수정하고 JVM 회귀 테스트 3개를 추가했다. 수정 후 Unit·빌드·기기 재생 검증은 대기 중이다. 진단 후 기존 STT APK는 복원했다.

### 수정 후 검증 결과

사용자 빌드 성공 후 Unit XML에서 133개 실패/오류/생략 0, Lint 오류 0/경고 14/힌트 2를 확인했다. S23+ SM-S916N/API 34에서 AndroidSpeechOutputEngineTest는 OK (3 tests), 13.166초였다. 사용자 요청으로 재생/취소/후속 안내 테스트만 다시 실행해 OK (1 test), 9.735초를 확인했고 사용자가 음성을 확인했다고 보고했다. 총 테스트 시간은 초기화/개별 발화 성능 실측값이 아니다.

테스트 뒤 백업한 STT APK를 install -r로 복원했고 Whisper 모델은 유지했다. 앱 팩토리는 그대로이므로 실제 TTS 엔진이 최종 앱에 연결된 상태로 해석하지 않는다. 최초 실행에서는 음성 청취만 확인받았으며, 아래 후속 실행에서 중단과 대기 문장 미재생의 청감을 보완했다.

자기 검토에서 완료/취소·후속 요청 격리, 원본 소유권, 제품 계약·팩토리 보존, 진단 출력 범위를 점검했다. 차단 발견 없음. 검증하지 않은 오류 경로와 최종 통합은 위 후속 항목을 따른다.

### 취소 청취 보완 (2026-11-09)

같은 S23+에서 koreanCompletionCancellationAndQueuedRequestIsolation을 다시 실행해 OK (1 test), 9.934초를 확인했다. 사용자는 ① 긴 안내가 중간에 끊김 ② '이 대기 문장은 재생되면 안 됩니다'가 들리지 않음 ③ '중단 후 새로운 안내가 재생됩니다'가 들림을 모두 확인했다. 3초는 테스트가 취소를 요청하는 대기값이며 청취로 측정한 정확한 중단 지연이 아니다.

실행 직전 설치 앱을 새로 백업하고 종료 후 그 APK를 복원했으며 Whisper 모델 유지도 확인했다. 코드·의존성·앱 구성 변경은 없다. 결과/백업은 Git 제외 artifacts/tts/cancel-listening에 보존한다. 최종 앱의 STT 시작·세션 종료와 연동된 취소는 별도 통합 검증이다.

### 오프라인 기기 검증 (2026-11-09)

사용자가 Wi-Fi와 모바일 데이터를 끈 뒤 ADB에서 wifi_on=0, mobile_data=0, Active default network: none을 확인했다. 설정을 바꾸지 않고 S23+ SM-S916N/API 34, 기본 Samsung TTS의 동일 지정 테스트 3개를 실행해 모두 통과(13.625초)했고, 사용자가 한국어 안내가 실제로 들렸다고 확인했다. 실행 후에도 기본 네트워크 없음 상태와 기존 STT APK 복원·Whisper 모델 유지를 확인했다.

이는 한국어 음성 데이터가 이미 설치된 해당 기기/엔진에서의 결과다. 초기 설치·다운로드의 오프라인 지원, 모든 TTS 엔진의 동작이나 서비스의 수집 정책을 검증한 것이 아니다. 원시 실행 결과와 실행 직전 APK 백업은 Git 제외 artifacts/tts/offline에 보존했다. 네트워크 설정은 사용자가 끈 상태로 유지했다.

동일 오프라인 검증의 후속으로 복원된 STT 앱에서 사용자가 마이크 입력을 수행해 확정문 '내일 서울에서 부산가는 표 찾아줘.'를 보고했다. 기준 발화와 띄어쓰기·문장부호 제외 일치 1회다. TTS와 STT를 각각 검증한 결과이며 실제 요청 해석·코레일톡 진행까지 오프라인으로 검증한 것은 아니다.

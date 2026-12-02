# STT 내용 A/B 평가 (개발 전용)

## 범위

한 번 녹음한 PCM을 메모리에서 재사용해 main 9b31a95와 같은 greedy 기준선과 beam size 5 후보를 비교한다. 실험 코드는 Debug와 명시 실행 androidTest에만 있으며, 결과를 앱 세션·AI·화면 조작에 넘기지 않는다. 제품의 STT 정확도를 개선했다고 확정한 기능이 아니다.

두 방식 모두 VAD를 적용하지 않고 동일 전체 PCM을 사용한다. PR #22의 VAD 회귀 검증과 분리한다. 각 호출은 새로운 CPU context/한국어/4스레드다. 기본 beam 비교는 strategy·beam size만 바꾸며 initial_prompt를 사용하지 않는다. 별도 어휘 힌트 비교에서는 두 모드 모두 Greedy를 유지하고 initial_prompt만 바꾼다.

## 준비

- Whisper 소스 경로를 지정해 Debug 앱과 androidTest APK를 빌드한다. Release에는 평가 Kotlin/JNI가 없다.
- 평가용 기기에 내부 files/ggml-base.bin, 사용자가 직접 허용한 마이크 권한이 필요하다. 모델이 없거나 native 없이 빌드하면 명시 실행은 준비 실패로 끝난다.
- 앱의 도움 세션을 닫아 Idle으로 둔다. 평가 테스트는 녹음 전 MainActivity를 띄운다. 녹음은 명시 실행할 때만 시작하며 다른 앱의 소리·개인정보가 섞이지 않게 합성 문장을 사용한다.
- 평가 APK 설치 전에 현재 설치된 앱·테스트 APK와 모델 상태를 확인하고 백업·복원 계획을 정한다. 과거 평가의 백업을 현재 앱으로 간주하지 않는다. connectedDebugAndroidTest는 앱·모델을 제거할 수 있어 임의 실행하지 않는다. 이 문서는 현재 설치 승인이나 실기기 검증 완료를 의미하지 않는다.

빌드(Windows, JDK/SDK 환경 설정 후):

```powershell
./android/gradlew.bat -p android '-PwhisperCppDir=<whisper.cpp 절대 경로>' :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease :app:lintDebug :app:assembleDebugAndroidTest
```

## 명시 실행 spec

caseId(영문·숫자·_.-), buildRef(실제 커밋과 필요시 +dirty), accepted(사전 고정 허용 전사형 목록), recordMs(1000~15000, 기본 6500), beamFirst를 사용한다. 한 번의 호출이 한 번 녹음과 두 번 디코딩이다. 다음 회차에는 beamFirst를 바꿔 순서 효과를 관찰한다.

accepted에는 평가 결과를 보고 정답을 추가하지 않는다. 두 시/2시 등 허용할 표기만 실행 전에 명시한다. 공백·끝 문장부호만 정규화하고 숫자·오전/오후·이전/이후·부정 표현을 자동 치환하지 않는다. 합성 평가 원본과 회차별 결과는 Git 제외 artifacts/에 둔다.

설치 후 아래 명령을 실행한다. 평가 창에서 ‘준비됐어요’를 직접 누르면 3초 카운트다운 뒤 지정 길이로 녹음한다. Android 녹음 표시도 함께 확인한다. 앱의 일반 듣기 패널을 조작하는 테스트가 아니다.

```powershell
$spec = @{
    caseId = 'time-am-r1'
    buildRef = (git rev-parse --short HEAD)
    recordMs = 10000
    beamFirst = $false
    checks = @{ am = @('오전'); relation = @('이후'); time = @('아홉시반', '9시반') }
    accepted = @(
        '내일 오전 아홉 시 반 이후 서울에서 부산 가는 기차표 찾아줘',
        '내일 오전 9시 반 이후 서울에서 부산 가는 기차표 찾아줘'
    )
}
if (git status --porcelain) { $spec.buildRef += '+dirty' }
$encoded = [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes(($spec | ConvertTo-Json -Compress)))
& C:/Android/Sdk/platform-tools/adb.exe -s <기기> shell am instrument -w -r -e sttContentProbe true -e probeSpecBase64 $encoded -e class 'com.barohelp.app.speech.SttContentProbeDeviceTest#compareSameRecording' com.barohelp.app.test/androidx.test.runner.AndroidJUnitRunner
```

## 출력·판정

- probePhase는 WAITING_FOR_USER/COUNTDOWN/CANCELLED/RECORDING/DECODING_<mode>다. probeResult JSON에는 사례 ID·빌드·모델 SHA-256·샘플 수·샘플레이트·실행 순서·입력 불변 확인·각 방식 상태와 허용 전사형 일치 여부·모델 로딩 포함 경과 시간, startTrigger='user-button'·startWaitMs를 담는다. 준비 대기·카운트다운은 디코딩 경과 시간에 포함하지 않는다.
- ERROR(null), EMPTY, TEXT를 구분한다. accepted=false도 결과이며 테스트 자체를 실패시키지 않는다. 테스트 통과는 마이크·JNI 호출 완료를 뜻하고 내용 정확도 향상을 뜻하지 않는다.
- 인식 텍스트와 PCM은 메모리에서만 사용하며 로그·파일·외부 서버에 보내지 않는다. 실패·빈 결과도 평가 분모에서 임의 제외하지 않는다.
- 모델 로딩 포함 시간은 순수 디코딩 시간과 다르다. 새 context를 사용해도 OS 캐시·온도·순서 효과는 남으므로 순서를 교차한다. 통계가 확보되기 전 faster/better라고 결론내리지 않는다.
- 내용 오류의 상세 원인과 의미 슬롯의 보존은 허용 전사형 일치만으로 확정하지 않는다. 시간 관계·날짜·역명 회귀를 따로 평가하고 승인 없이 원문 로깅을 켜지 않는다.

## 검증 한계

Unit은 정규화의 의미 훼손 방지를 확인한다. 빌드·androidTest APK 생성은 실제 녹음·동일 PCM A/B의 기기 실행 증거가 아니다. 기기 실행 전 평가 앱·원래 앱 백업/복원과 실제 발화 가능 시간을 확인한다. 공개 engine/·세션·UI 수정이 필요한 경우 앱 담당과 먼저 정한다.
선택적 checks는 영문 키에 표현 대안 배열을 지정한다. termPresence에는 키별 단순 포함 여부만 출력하며 검사한 표현이나 전사 원문은 출력하지 않는다. 예를 들어 일부 시각 문자열은 다른 숫자 안에서도 검출될 수 있고 부정 문맥도 해석하지 않으므로 이 값을 의미 슬롯 정확도로 해석하지 않는다. 전체 허용 전사형 일치와 함께 평가한다.

## 발화 시점 안내 보완
채팅 안내 지연으로 녹음 시간을 놓친 사례가 있어 기기 테스트 자체의 안내 창을 사용한다. 휴대폰 잠금을 해제하고 준비 창에 표시된 합성 문장을 확인한 뒤 ‘준비됐어요’를 누른다. 버튼은 한 번 누르면 숨겨지며 3→2→1 카운트다운 뒤 실제 AudioRecord가 시작된 다음에만 ‘지금 말하세요’를 표시한다. 그때 문장을 한 번 말한다. 무발화는 ‘지금은 말하지 마세요’ 안내를 따른다. 화면에 표시한 정답을 모델 프롬프트로 넣지 않는다.

준비 또는 카운트다운 중 ‘취소’를 누르거나 창을 떠나면 `CANCELLED`로 끝난다. 이때 `RECORDING`, 디코딩 단계, `probeResult`가 없으며 정확도 표본에 포함하지 않는다. 120초 동안 버튼 입력이 없으면 이전과 같이 준비 실패로 끝낸다. 안내 창은 종료 시 닫는다. 녹음 시작 후에는 발화 안내를 표시하고, 녹음 종료 뒤에는 처리 중으로 바꾼다. 발화 시점을 놓치거나 안내 창이 보이지 않았다면 정확도 평가로 사용하지 않는다.

별도 무발화 녹음에서 ADB로 홈 이동·약 2초 뒤 복귀를 수행해 평가 완료·PCM 불변·마이크 사용 종료를 확인했다. 제품 도움 세션의 이탈 처리나 배경 실제 음성 보존 검증과는 다르다. 기기·재현·예상 준비 실패 및 제외 시도는 [일일 보고](../../../reports/2026-11-22.md)의 CUE-01/02를 따른다.

## 고정 어휘 힌트 비교

[실험 계획](../../../plan/archive/stt-prompt-evaluation.md)의 후속 후보다. comparison을 생략하면 기존 beam5 비교가 유지된다. comparison='rail-vocab-v1'이면 Greedy와 고정 힌트를 넣은 Greedy만 비교한다. 임의 프롬프트를 spec에서 받지 않으며, 정답 문장을 힌트로 주입하지 않는다. candidateFirst로 실행 순서를 바꾸고, 이전 beamFirst는 호환을 위해 유지한다(candidateFirst가 우선).

rail-vocab-v1의 UTF-8 SHA-256은 `139fc8861bf6495a589da6c965097032a21e171974a3c3b56b64e706726d5fec`다. 고정 문자열은 SttContentProbe.RAIL_PROMPT와 계획에 기록했다. 힌트 내용/순서가 바뀌면 새 후보로 구분한다. native는 호출 동안 문자열 수명을 유지하며, Beam과 힌트를 동시에 쓰는 요청은 거부한다. 제품 transcribe에는 적용하지 않는다.

#43의 `comparison='ticket-vocab-v1'`은 기존 동일 PCM Greedy 평가에서 `승차권, 기차표, 예약, 결제, 취소, 환불, 반환, 티켓`을 고정 힌트로 사용한다. UTF-8 SHA-256은 `90783ed9f5b78a356caf53215771422ed8a5901cfa0df76723478e542d01b553`이다. [승차권 평가 계획](../../../plan/stt-ticket-phrases.md#승차권-어휘-힌트-선별-비교)의 두 목표·네 대조·무발화 회차를 실행한다. 두 방식의 전사 판정과 무발화 `unexpectedText`를 비교하며 결과는 회차별로 남긴다.

기존 발화 spec에 다음 필드를 추가한다. accepted의 명시적 숫자 대안과 판정은 기존과 같다.

```powershell
$spec.comparison = 'rail-vocab-v1'
$spec.candidateFirst = $false  # 다음 회차는 $true
$spec.inputKind = 'speech'
```

무발화는 별도 spec으로 실행한다. 사용자에게 5초 동안 말하지 않도록 안내하고 inputKind='silence', recordMs=5000, accepted=@(), checks=@{}로 지정한다. 기기 안내는 ‘지금은 말하지 마세요’로 바뀐다. inputKind 생략 시 speech이며, speech는 비어 있지 않은 정답, silence는 빈 정답 목록만 허용한다. 알 수 없는 모드/입력 종류는 녹음 전에 거부한다.

결과의 comparison/inputKind/promptId/promptSha256으로 설정을 식별한다. results의 키는 greedy와 rail-vocab-v1이다. 무발화 accepted는 null이며 unexpectedText는 TEXT이면 true, EMPTY면 false, ERROR면 null이다. ERROR를 무발화 차단 성공으로 세지 않는다. 발화의 unexpectedText는 null이다. 초기 준비 실패나 예외로 결과가 없는 실행도 별도로 보고한다.

실제 음성·전사 원문은 출력하지 않는다. 짧은 답변의 확장·정상 시간/역명 회귀와 무발화 임의 출력을 함께 확인해야 한다. 빌드 통과나 단일 smoke 통과는 개선 효과의 증거가 아니다.

## 온도 재시도 설정 비교

[계획과 고정 표본](../../../plan/stt-fallback-evaluation.md)에 따라 comparison='greedy-no-fallback-v1'을 지정하면 기본 Greedy와 온도 재시도 증가분만 0으로 바꾼 Greedy를 비교한다. initial_prompt·Beam·VAD는 양쪽 모두 미적용이다. candidateFirst와 inputKind, accepted, checks의 규약은 기존과 같다. comparison 생략 시 beam5가 유지된다.

고정 whisper.cpp 리비전의 기본 temperature는 0, temperature_inc는 0.2, greedy.best_of는 5다. 실패 조건에서 온도를 올려 다시 디코딩할 수 있고 양의 온도에서는 여러 decoder를 사용한다. 후보는 temperature_inc=0만 바꾼다. 재시도를 끄면 정상 전사를 잃을 수도 있으며, 이 비교는 기존 오류에서 실제 재시도가 일어났음을 입증하지 않는다.

결과 comparison과 results 키에 후보 ID가 남고 promptId/promptSha256은 null이다. ‘5전’·‘2요’를 checks로 검사할 수 있지만 원문을 교정하지 않는다. 기존 결과와 정확도를 합산하지 않고 새 고정 표본의 일치·누락·오류·지연을 비교한다. [2026-11-22 평가](../../../reports/2026-11-22.md)에서 시작 버튼 보완 후 누락 회차를 채워 고정 8회(발화 7·무발화 1)를 확보했다. 발화 일치는 양쪽 4/7로 개선 효과를 확인하지 못했다. 제품 transcribe에는 적용하지 않는다.

## 마이크 없는 기존 JNI 호환 확인

```powershell
& C:/Android/Sdk/platform-tools/adb.exe -s <기기> shell am instrument -w -r -e sttLegacyProbe true -e class 'com.barohelp.app.speech.SttContentProbeDeviceTest#legacyModesDecodeSyntheticPcm' com.barohelp.app.test/androidx.test.runner.AndroidJUnitRunner
```

명시 별도 테스트가 16kHz 합성 0 PCM 16000 samples로 Greedy·Beam5·고정 힌트를 기본 noFallback=false 인자로 호출한다. 반환 null 없음·입력 불변·세 가지 복합 설정 거부를 검사한다. probeCompatibility에는 입력 종류·샘플 수·모드별 TEXT/EMPTY 상태만 나오고 원문은 출력하지 않는다. VAD를 적용하지 않으며 TEXT가 나와도 합성 입력의 정확도 성공으로 세지 않는다. 실제 발화 표본과 합산하지 않는다.

## 고정 정답 구간 진단

spec에 referenceSet='fixed-eight-v1'을 명시하면 기존 status/accepted/checks 결과를 보존하고 mode별 fieldErrors를 함께 출력한다. 고정 8회의 caseId·inputKind·정답 대안을 녹음 전에 검사하며 생략 시 기존 임의 평가와 결과 형식은 유지한다. 무발화·모호함·분류 상한 밖 입력은 별도로 구분한다. 구간 정의와 실행·해석은 [연결 안내](stt-field-evaluation.md)를 따른다.

## 승차권 문장의 앱 엔진 확인

[이슈 #43의 07·08·11](../../../plan/stt-ticket-phrases.md#stt-고정-문장-세트-v1)은 실제 앱과 같은 `WhisperSpeechRecognitionEngine`의 녹음·종료·전사 경로에서 별도 발화로 확인한다. 도움 패널을 닫고 원문 기록을 끈 상태에서 Whisper 포함 Debug 앱과 계측 APK를 설치해 실행한다.

```powershell
adb -s <기기> shell am instrument -w -r -e ticketSpeechProbe true -e class 'com.barohelp.app.speech.TicketSpeechEngineDeviceTest#checkTicketPhrasesThroughAppEngine' com.barohelp.app.test/androidx.test.runner.AndroidJUnitRunner
```

‘준비됐어요’ → ‘지금 말하세요’에 맞춰 화면의 지정 문장만 한 번 말한 뒤 ‘다 말했어요’를 누른다. 전사 화면에서는 ‘다음’ 또는 ‘마치기’를 누른다. 전사와 녹음을 저장하지 않으며 화면을 닫으면 전사를 다시 읽을 수 없다. `ticketSpeechResult`는 확정·실패 상태와 허용 전사 일치, 지정 표현 포함 여부만 출력한다. 이 시험은 실제 앱의 전사 엔진을 호출하지만 앱 세션의 요청 분류·화면 조작과 기존 평가기의 동일 PCM A/B는 별도다.

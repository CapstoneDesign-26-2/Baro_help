# debug 진단 로그와 현재 상태 표시

2026-11-08 사용자 요청([리팩토링 계획](../../../plan/app-resilience-refactor.md) 단계 1)으로 추가한 개발 빌드 전용 진단이다. 앱을 멈추거나 소스를 고치지 않고, 실패 카드를 닫은 뒤에도 **왜 어디서 끝났는지** 확인하기 위한 것이다. 화면 원문을 저장하라는 승인이 아니다.

## 구성과 소유

| 요소 | 위치 | 역할 |
|---|---|---|
| 진단 허브·스냅샷 | `main/.../diagnostics/SessionDiagnostics.kt` | 순서 번호(seq)·세션 ID·단계·재시도·캡처/인식 횟수를 한 곳에서 관리한다. 세션과 게이트웨이가 같은 인스턴스를 쓴다. 상태 전이를 결정하지 않는다. |
| 기록 지점 | `HelpSessionController`(전이·판단·조작·종료), `AccessibilityScreenGateway`(관찰·캡처·OCR 호출) | 발생 지점에서 바로 기록한다. StateFlow 구독이 아니므로 빠른 전이나 같은 상태 반복(Thinking)도 빠지지 않는다. |
| 파일 writer | `debug/.../dev/DiagnosticFileWriter.kt` | debug만 연결한다. release는 `diagnosticSink=null`로 기록하지 않는다. |
| HUD 문구 | `debug/.../dev/DiagnosticHud.kt` | 앱 패널 머리글 아래와 오버레이 카드 제목 위에 1~2줄로 표시한다. release에는 문구 생성기가 없고 빈 표시 자리만 남는다(2026-11-08 사용자 결정). |
| 원문 기록 스위치·adb 명령 | `debug/.../dev/DebugCommandReceiver.kt`, `AppComponentsFactory.kt`(`DevTools.rawTextLogging`) | 기본 꺼짐. adb로 켜고 끄며 SharedPreferences `debug_tools`에 남아 재시작·`install -r` 뒤에도 유지된다. 요청 글 주입·세션 시작·상태 조회도 같은 수신기가 받는다. |
| 모델 출력 기록 | `debug/.../dev/TracingTripInterpreter.kt` | 실제 Gemma 엔진을 감싸 공개 값(`lastRawOutput`·`backendName`)만 읽는다. 엔진 내부(`ai/`)는 바꾸지 않는다. |

세션이 값의 소유자이고 writer는 기록만, UI는 표시만 한다. HUD 갱신(0.5초)은 세션 상태·음성·화면 버전·재시도 예산을 바꾸지 않는다.

## 기록하는 것과 하지 않는 것

`observation.changed`에는 이전 관찰이 있을 때 `nodeCountChanged`·`labelsChanged`·`geometryChanged`·`interactionChanged`를 추가한다. 각각 노드 수, 텍스트/설명 목록, 영역 목록, checked/clickable/enabled 목록의 변경 여부다. 실제 글자·좌표·지문은 넣지 않는다. 이전 관찰이 없으면 네 값은 false이며, 이를 화면이 같다는 근거로 사용하지 않는다. 관찰/실행 정책은 변경하지 않는다.

복구 오버레이의 사용자 뒤로 가기 명령은 `recovery.back`에 `result`(SENT/SCREEN_CHANGED/FAILED), `kind`(SYSTEM/CLOSE), `observationVersion`만 남긴다. 복귀 후 재개는 `recovery.resume by=BACK`으로 구분한다. 화면 문구·대상 라벨은 넣지 않는다. 복귀를 보내고도 전환을 확인하지 못하면 `RECOVERY_BACK_NO_PROGRESS`와 결과 미확인 복구 대기로 남기며 같은 관찰에서는 다시 보내지 않는다.

- 기록: 이벤트 이름, 고정 이유 코드(`OCR_EMPTY`, `TARGET_WAIT_TIMEOUT` 등), 화면 종류 코드(`results`, `login` 등 `HelpFlowRules.screenKind`), 단계(`DiagnosticPhase`), 관찰 버전·창 ID·노드 수·잘림 여부, frameId, 소요 시간, 재시도 번호/상한, 빌드(versionName·versionCode·설치 시각)·OS/API·기기 모델·엔진 구분(FAKE/NOT_AVAILABLE/REAL)·시간 정책값. 2026-11-10부터 요청 해석의 원문 없는 값도 남긴다: `interpret.finished`의 `travelDateSet`·`departureAfterSet`, `interpret.model`의 모델 백엔드(`gpu`/`cpu`)·새 출력 여부·출력 글자 수, 질문 상태(`state`)의 질문 항목(`field`), `process.start`의 원문 기록 스위치 값(`rawText`). 2026-11-19부터 `schedule.chosen`에 화면에서 고른 날짜·시간의 반영 여부(`accepted`)와 채운 항목(`dateFilled`·`timeFilled`)을 남기며 날짜·시각 값은 남기지 않는다.
- 기록하지 않음: 접근성/OCR 글자, 화면 이미지·지문, 역명이 든 화면 안내·좌석·예약번호·계정, 다른 앱 패키지 이름(대상 밖은 `EXTERNAL_APP`), `HelpStep` 문구·`Failed.detail`·예외 메시지, 음성 녹음. 요청 글(음성 요청의 STT 확정문 포함)·모델 응답은 아래 원문 기록 스위치를 켠 동안에만 남는다.
- 강제 방식: 일반 이벤트(`SessionDiagnostics.event`)의 문자열 값은 `[A-Za-z0-9_.:-]{1,64}` 코드 형식만 남고 나머지는 `REDACTED`로 바뀐다. 한글 원문은 형식상 들어갈 수 없다. 원문은 별도 경로(`SessionDiagnostics.rawText`)로만 들어가며 외부 전송은 없다.

## 요청·모델 원문 기록 (debug, 기본 꺼짐)

2026-11-10 사용자 결정으로 2026-11-08의 "요청 글·모델 응답 미기록"을 이 범위에서만 바꿨다. "12시" 같은 출발 시각이 모델 출력·파싱·질문·확인 중 어디서 사라졌는지 원문 없이는 확정할 수 없었기 때문이다([계획](../../../plan/archive/departure-time-trace.md)). 실제 사용자(데모·사용자 테스트)의 요청이 기기에 남지 않도록 기본은 꺼짐이고, 켜진 동안 HUD에 `원문 기록 중`이 항상 보인다.

| 이벤트 | 내용 |
|---|---|
| `raw.interpret.input` | 요청·답변 글(`text`), 질문 항목(`answeringField`) |
| `raw.interpret.model` | 모델 출력 전문(`output`). 고정 선택지 지름길·실패처럼 모델을 부르지 않으면 남지 않는다. |
| `raw.interpret.result` | 앱이 받은 작업 종류(`task`), 조건 전체(미언급은 `"null"`)와 `unresolved` |
| `raw.display` | 요청 단계 패널 문구: 첫 확인(`ConfirmGoal`) 문장, 질문·안내·선택지, 최종 확인 rows |

- 화면·OCR 글자, 안내 단계 문구, 실패 문구는 스위치를 켜도 남기지 않는다. 값 하나는 4,000자에서 자른다. release는 진단 sink가 없어 켜도 기록하지 않는다.
- 스위치를 꺼도 이미 쓴 파일은 지워지지 않는다. 보존 상한은 위와 같고, 바로 지우려면 `adb exec-out run-as com.barohelp.app sh -c 'rm files/diagnostics/*.jsonl'`을 쓴다. 파일은 저장소·이슈에 올리지 않는다.

```sh
R=com.barohelp.app/.dev.DebugCommandReceiver
adb -s <기기> shell am broadcast -n $R --es cmd raw-text --ez enabled true   # 끄기: false
adb -s <기기> shell am broadcast -n $R --es cmd begin                        # B 버튼처럼 세션 시작·패널 열기
adb -s <기기> shell am broadcast -n $R --es cmd submit --es text "'서울에서 부산으로 가는 12시 열차'"
adb -s <기기> shell am broadcast -n $R --es cmd state                        # 결과 data: 예) Question:departureAfter
adb -s <기기> shell am broadcast -n $R --es cmd screen-dump                  # 화면 추론 실험용 접근성 덤프(아래 절)
adb -s <기기> shell am broadcast -n $R --es cmd fixed-replies --ez enabled true  # 요청 해석만 고정 응답으로(끄기: false)
adb -s <기기> shell am broadcast -n $R --es cmd confirm-goal --ez yes true   # 첫 확인 '네, 맞아요'(false는 '아니에요')
adb -s <기기> shell am broadcast -n $R --es cmd answer --es text "'아직 안 했어요'"  # 질문의 선택 버튼
adb -s <기기> shell am broadcast -n $R --es cmd confirm-plan --ez yes true   # 최종 조건 확인
adb -s <기기> shell am broadcast -n $R --es cmd choose-mode --es mode automate  # guide | automate
adb -s <기기> shell monkey -p com.korail.talk -c android.intent.category.LAUNCHER 1  # 모드 선택 뒤 코레일톡을 앞으로
adb -s <기기> shell am broadcast -n $R --es cmd stop                         # 그만하기
adb -s <기기> shell am broadcast -n $R --es cmd resume                       # 복구 카드의 다시 확인
adb -s <기기> shell am broadcast -n $R --es cmd recovery-back                # 복구 카드의 뒤로 가기
adb -s <기기> shell am broadcast -n $R --es cmd reset                        # 결과 카드의 확인
```

- 수신기는 DUMP 권한(셸·시스템)을 요구해 일반 앱은 보낼 수 없다. `submit`은 입력·질문 상태에서만 패널의 보내기와 같은 `HelpSessionController.submitText`를 호출하고 그 밖에서는 `IGNORED`를 돌려준다. `adb shell input text`는 한글을 입력하지 못해 이 경로를 쓴다. 키보드 입력 자체는 검증하지 않는다.
- `fixed-replies`는 모델 파일이 있어도 요청 해석만 개발용 응답표(`TestTripReplies`)로 바꾼다. AI의 작업(`task`) 해석이 연결되기 전 승차권 흐름을 실기기에서 재현하는 용도다. 설정은 재설치·재시작 뒤에도 유지되며 `process.start`의 `engineKind`는 바뀌지 않는다. 켠 동안에는 `interpret.model` 이벤트가 남지 않는다.
- `confirm-goal`·`answer`·`confirm-plan`·`choose-mode`·`stop`·`resume`·`recovery-back`·`reset`은 패널·안내 카드 버튼과 같은 세션 명령만 부른다. 안내 카드는 접근성 오버레이 창이라 `uiautomator` 덤프에 보이지 않고, `uiautomator`를 실행하면 Baro Help 접근성 서비스가 잠시 끊겨 진행 중인 도움이 `SERVICE_LOST`로 끝난다. 도움 중에는 이 명령들과 `screen-dump`를 쓴다. `choose-mode`는 백그라운드 실행 제한으로 코레일톡을 띄우지 못하므로 위 `monkey` 명령으로 앞으로 가져온다. 직접 조작 단계에서 규칙이 누를 대상 하나를 강조하면 `state` 결과에 `WaitingForUser:highlight`처럼 붙는다.
- 명령마다 `debug.command`(명령·결과 코드·현재 상태)가 일반 이벤트로 남는다. 요청 글은 원문 스위치를 켠 경우에만 `raw.interpret.input`으로 남는다.
- frameId는 성공 캡처 번호다. OCR 호출 수는 `ocr.started`/`ocr.finished`(HUD의 `인식 완료/시작`)로 따로 센다.

## 화면 추론 실험용 접근성 덤프 (debug, adb 1회)

2026-11-15 팀장 요청으로 [화면 추론 실험](../../../plan/screen-reasoning-eval.md) 입력을 만들기 위해 접근성 글자 저장을 허용했다. 진단 로그(`files/diagnostics/`)의 기록 범위는 그대로이며, 덤프는 별도 파일이다.

- `screen-dump` 명령을 받으면 게이트웨이를 한 번 `refresh`한 뒤 현재 `ScreenObservation`(앱이 실제로 읽어 규칙에 넘기는 값)과 500노드 상한 잘림 여부를 `files/screen-dumps/screen-<시각>-v<관찰 버전>.json`에 쓴다. 세션 상태를 바꾸지 않고 클릭하지 않는다. 기본은 OCR을 포함하지 않는다.
- `--ez ocr true`를 더하면 게이트웨이 `readOcr`(세션과 같은 캡처·인식·프레임 검증)를 거친 관찰을 저장한다. 원본에 `ocrFrameId`·`ocrNodes` 또는 `ocrFailure`가 더해지고 결과에 `:OCR_<OK|FAILED|NONE>`이 붙는다. `NONE`은 캡처 전후 화면이 바뀌는 등으로 OCR 결과를 버린 경우다. 캡처·인식을 기다리므로 broadcast가 최대 십수 초 걸린다. API 34 미만은 캡처하는 동안 우리 안내를 잠시 숨긴다. 게이트웨이 OCR 캐시를 바꾸므로 도움 세션이 진행 중이면 `SESSION_ACTIVE`로 거부한다.
- 같은 이름의 `…-input.json`도 함께 쓴다. [입출력 형식](../../../plan/screen-reasoning-io.md)의 `screen` 부분(요소 목록 `e1…`·문맥 글자)과 이름이 없어 뺀 요소 수다. 사례를 만들 때는 여기에 `caseId`·`goal`을 더한다([실험 도구](screen-reasoning-eval-tools.md)의 `make-case`). 변환은 `ScreenReasoningInput`이 한다.
- 결과 data: `SAVED:<파일 이름>`, 대상 화면이 아니거나 우리 앱 화면이 떠 있으면 `NO_OBSERVATION:<OWN_UI|OTHER_APP|TRANSITION|NO_SERVICE>`, 쓰기 실패는 `WRITE_FAILED`.
- 노드의 `i`는 읽은 순서이며 모델용 요소 ID가 아니다. 접근성 서비스가 켜져 있어야 한다.
- 가져오기: `adb -s <기기> exec-out run-as com.barohelp.app cat files/screen-dumps/<파일 이름> > <PC 경로>`. 튜닝용은 main의 `data/screen-reasoning/dumps/`, 봉인셋용은 Git 제외 `artifacts/screen-reasoning/sealed/`에 둔다(2026-11-17 팀장 결정, [실험 도구](screen-reasoning-eval-tools.md)). 지우기: `adb -s <기기> exec-out run-as com.barohelp.app sh -c 'rm files/screen-dumps/*.json'`. 자동 삭제·용량 상한은 없다.
- release에는 수신기가 없다.

## 파일 위치·형식·상한

- 앱 내부 `files/diagnostics/diag-<시작시각>-p<pid>-<n>.jsonl`. 한 줄이 독립 JSON이며 `schemaVersion`, 기기 시각 `ts`, 프로세스 기준 `elapsedMs`, `processRunId`, `seq`, `sessionId`, `event`를 담는다.
- 결과 확인·Idle 전환·새 세션·프로세스 재시작으로 지우지 않는다. 시작 표식(`active-session`)이 남은 채 다시 시작하면 다음 파일에 `session.abandoned`를 남긴다. 조작을 자동 재개하지 않는다.
- 초기 제안값(`DiagnosticLogConfig`): 파일당 1MiB, 전체 10MiB, 7일, 큐 4,096개. 승인된 보존 정책이 아니며 실측 후 이 설정에서만 조정한다. 오래된 닫힌 파일부터 지운다.
- 단일 백그라운드 스레드가 순서대로 쓰고 배치마다 flush한다. 강제 종료 시 유실은 아직 큐에 남은 이벤트로 한정된다. 큐가 차면 일반 이벤트를 버리고 `diagnostic.drop_summary`로 개수를 남기며 세션 시작·종료는 보존한다.
- 저장 실패는 HUD에 `로그 기록 실패`, logcat `BaroDiag`에 고정 코드만 한 번 남기고 30초 뒤 다시 시도한다. 도움 진행을 막지 않는다.
- 도움 중 10초 동안 이벤트가 없으면 `heartbeat`를 남긴다.
- 스크롤 뒤 정지 대기는 `visual.still`(멈춤 확인)·`visual.unsettled`(끝내 움직임), 반복해도 해결되지 않는 캡처 거부는 `ocr.discarded`의 `CAPTURE_DENIED`로 남긴다.

## 확인 방법

```sh
adb -s <기기> exec-out run-as com.barohelp.app ls -la files/diagnostics
adb -s <기기> exec-out run-as com.barohelp.app sh -c 'cat files/diagnostics/*.jsonl' > diag.jsonl
```

`diag.jsonl`도 기기 정보·시각이 들어 있으므로 저장소에 올리지 않는다. 마지막 종료는 `"event":"session.end"` 줄의 `outcome`·`reasonCode`·`lastPhase`·`retryIndex/retryLimit`로 본다.

## HUD 읽는 법

- 1줄: `재시도 i/N · 단계 · 경과[/제한]초`. i는 같은 화면 OCR 복구의 추가 재시도 번호(0은 최초 읽기라 표시하지 않음), N은 `SessionTiming.screenReadRetryCount`(단계 2부터 기본 5)다. 고정 숫자가 아니다. 전환 대기는 `화면 안정화 중 · 경과/15.0초`, 사용자 선택 대기는 `복구 대기(사용자 선택)`로 표시한다.
- 2줄: `stepId(화면종류.단계) · 이유 코드 · v관찰버전 · f프레임 · 캡처 성공/요청 · 인식 완료/시작 · 엔진 구분`.
- 끝난 뒤: `직전 종료 결과 · 이유 코드 · stepId · 재시도 i/N`. 결과 확인으로 Idle이 돼도 스냅샷과 파일에 남는다.
- 마지막 줄 `원문 기록 중`: 요청·모델 원문 기록 스위치가 켜져 있다. 세션이 없어도 표시한다.
- TalkBack이 읽지 않게 했다. `WaitingForUser`(직접 로그인)는 현재 오버레이 카드가 없어 HUD도 없다(계획 단계 5 F07).

## 한계와 남은 것

- 기준 git commit은 기록하지 않는다(BuildConfig 미사용). 설치 시각·버전으로 구분한다.
- 2026-11-10 원문 기록·adb 명령: Unit·빌드·release DEX 제외와 SM-X520에서 명령 응답·원문 이벤트 기록을 확인했다. HUD 표시를 눈으로 본 확인, 스위치의 재시작 뒤 유지는 남아 있다. [검증 기록](../verification/verification.md)을 본다.
- 검증: Unit(허브·writer·HUD·세션 연결)과 2026-11-08 SM-X520 테스트 화면에서 HUD 표시, 대상 이탈 60초 실패 → 결과 확인 → 파일 보존, 원문 미포함을 확인했다. 코레일톡 OCR 재시도 경로·프로세스 재시작·저장 실패의 실기기 확인은 남아 있다. [검증 기록](../verification/verification.md)을 본다.

## STT 수명주기 재현 명령 (2026-11-16)

기기 잠금을 해제하고 입력 패널을 화면에 표시한 뒤 실행한다. 마이크 권한과 Whisper 모델이 준비돼 있어야 한다. 기존 debug 전용 DUMP 권한 수신기로 실제 세션 명령만 호출하며 release에는 포함하지 않는다.

```sh
adb -s <기기> shell am broadcast -n com.barohelp.app/.dev.DebugCommandReceiver --es cmd voice-start
adb -s <기기> shell am broadcast -n com.barohelp.app/.dev.DebugCommandReceiver --es cmd voice-finish
adb -s <기기> shell am broadcast -n com.barohelp.app/.dev.DebugCommandReceiver --es cmd voice-cancel-restart
```

voice-start는 Input/Question에서만 시작한다. voice-finish는 실제 녹음 상태에서만 종료하고 준비/처리 중에는 IGNORED를 반환한다. voice-cancel-restart는 처리 표시 중 취소와 재시작을 한 Main 콜백에서 호출한다. 실제 추론 진행 여부는 speech.phase의 PROCESSING과 함께 대조한다. 명령이 상태를 강제 설정하거나 녹음을 주입하지 않는다. 원문 기록 스위치는 켜지 않는다. speech.phase의 PREPARING/RECORDING/PROCESSING과 limitMs, speech.finished의 결과 코드·elapsedMs로 단계 시간을 대조한다. 화면 표시와 물리적 발화 확인은 사용자 검증을 병행한다.

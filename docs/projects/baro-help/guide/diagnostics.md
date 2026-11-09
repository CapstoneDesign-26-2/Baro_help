# debug 진단 로그와 현재 상태 표시

2026-11-08 사용자 요청([리팩토링 계획](../../../plan/app-resilience-refactor.md) 단계 1)으로 추가한 개발 빌드 전용 진단이다. 앱을 멈추거나 소스를 고치지 않고, 실패 카드를 닫은 뒤에도 **왜 어디서 끝났는지** 확인하기 위한 것이다. 화면 원문을 저장하라는 승인이 아니다.

## 구성과 소유

| 요소 | 위치 | 역할 |
|---|---|---|
| 진단 허브·스냅샷 | `main/.../diagnostics/SessionDiagnostics.kt` | 순서 번호(seq)·세션 ID·단계·재시도·캡처/인식 횟수를 한 곳에서 관리한다. 세션과 게이트웨이가 같은 인스턴스를 쓴다. 상태 전이를 결정하지 않는다. |
| 기록 지점 | `HelpSessionController`(전이·판단·조작·종료), `AccessibilityScreenGateway`(관찰·캡처·OCR 호출) | 발생 지점에서 바로 기록한다. StateFlow 구독이 아니므로 빠른 전이나 같은 상태 반복(Thinking)도 빠지지 않는다. |
| 파일 writer | `debug/.../dev/DiagnosticFileWriter.kt` | debug만 연결한다. release는 `diagnosticSink=null`로 기록하지 않는다. |
| HUD 문구 | `debug/.../dev/DiagnosticHud.kt` | 앱 패널 머리글 아래와 오버레이 카드 제목 위에 1~2줄로 표시한다. release에는 문구 생성기가 없고 빈 표시 자리만 남는다(2026-11-08 사용자 결정). |

세션이 값의 소유자이고 writer는 기록만, UI는 표시만 한다. HUD 갱신(0.5초)은 세션 상태·음성·화면 버전·재시도 예산을 바꾸지 않는다.

## 기록하는 것과 하지 않는 것

- 기록: 이벤트 이름, 고정 이유 코드(`OCR_EMPTY`, `TARGET_WAIT_TIMEOUT` 등), 화면 종류 코드(`results`, `login` 등 `HelpFlowRules.screenKind`), 단계(`DiagnosticPhase`), 관찰 버전·창 ID·노드 수·잘림 여부, frameId, 소요 시간, 재시도 번호/상한, 빌드(versionName·versionCode·설치 시각)·OS/API·기기 모델·엔진 구분(FAKE/NOT_AVAILABLE/REAL)·시간 정책값.
- 기록하지 않음: 접근성/OCR 글자, 화면 이미지·지문, 요청 글·음성·STT 결과, 모델 응답, 역명·일정·좌석·예약번호·계정, 다른 앱 패키지 이름(대상 밖은 `EXTERNAL_APP`), `HelpStep` 문구·`Failed.detail`·예외 메시지.
- 강제 방식: 문자열 값은 `[A-Za-z0-9_.:-]{1,64}` 코드 형식만 남고 나머지는 `REDACTED`로 바뀐다. 한글 원문은 형식상 들어갈 수 없다. 외부 전송은 없다.
- frameId는 성공 캡처 번호다. OCR 호출 수는 `ocr.started`/`ocr.finished`(HUD의 `인식 완료/시작`)로 따로 센다.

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
- TalkBack이 읽지 않게 했다. `WaitingForUser`(직접 로그인)는 현재 오버레이 카드가 없어 HUD도 없다(계획 단계 5 F07).

## 한계와 남은 것

- 기준 git commit은 기록하지 않는다(BuildConfig 미사용). 설치 시각·버전으로 구분한다.
- 검증: Unit(허브·writer·HUD·세션 연결)과 2026-11-08 SM-X520 테스트 화면에서 HUD 표시, 대상 이탈 60초 실패 → 결과 확인 → 파일 보존, 원문 미포함을 확인했다. 코레일톡 OCR 재시도 경로·프로세스 재시작·저장 실패의 실기기 확인은 남아 있다. [검증 기록](../verification/verification.md)을 본다.

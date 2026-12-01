# Baro Help 코드맵

`android/`에 본 앱의 Kotlin·Compose 뼈대가 있다. 개발 빌드에서 요청부터 테스트 화면의 안내·대신 누르기까지 한 흐름이 동작하며, 코레일톡 규칙/캡처/OCR·음성 소비부를 작성했다. 실제 담당 엔진과 최종 실기기 전체 통합은 미검증이다. FunctionGemma 실험은 커밋 `86d66c3`에서 확인한다.

## Android 본 앱

| 기능 | 경로·심볼 |
|---|---|
| 단일 app 프로젝트·저장소 | `android/settings.gradle.kts`, `android/build.gradle.kts` |
| 빌드 도구·UI 의존성 버전 | `android/gradle/libs.versions.toml`, `android/gradle/wrapper/gradle-wrapper.properties` |
| 빌드 진입·배포 체크섬 | `android/gradlew`, `android/gradlew.bat`, `android/gradle/wrapper/gradle-wrapper.jar` |
| JVM·AndroidX 설정 | `android/gradle.properties` |
| 앱 식별자·SDK·JVM 타깃·Compose 활성화 | `android/app/build.gradle.kts` |
| 런처 Activity·접근성 서비스 선언 | `android/app/src/main/AndroidManifest.xml`(실제 STT용 RECORD_AUDIO 외 민감 권한 없음), `res/xml/accessibility_service_config.xml` |
| 앱 이름·화면 문구·창 테마·임시 아이콘 | `android/app/src/main/res/values/strings.xml`, `values/themes.xml`, `drawable/ic_launcher.xml` |

아래 경로는 `android/app/src/` 기준이며 패키지 `com/barohelp/app/`를 생략한다.

| 기능 | 경로·심볼 |
|---|---|
| 앱 구성·수동 주입·빌드별 묶음 | `main/.../BaroHelpApplication.kt`: `AppContainer`(`floatingButtonEnabled`, `setFloatingButtonEnabled`: SharedPreferences의 B 표시 선호; `diagnostics`: 세션·게이트웨이 공유 진단 허브, `process.start` 기록), `AppComponents`(`ocrTiming`: OCR 시간 구성, `diagnosticSink`, `engineKind`), `DevTools`(`hud`: debug 상태 표시 문구, `rawTextLogging`: 요청·모델 원문 기록 스위치, `onDiagnosticsReady`: 진단 허브를 debug 구성 요소에 연결), `DevScenario` |
| 진단 이벤트·HUD 스냅샷 | `main/.../diagnostics/SessionDiagnostics.kt`: `SessionDiagnostics`(`event`, `startSession`, `phase`, `readStarted`/`readFinished`, `retryScheduled`, `recovered`, `capture*`/`engine*`, `end`, `heartbeatIfDue`, `code`: 고정 코드 외 문자열 `REDACTED`, `rawText`: 스위치를 켠 동안만 `raw.` 원문 이벤트), `DiagnosticSnapshot`, `DiagnosticEnd`, `DiagnosticPhase`, `DiagnosticEvent`, `DiagnosticSink` |
| debug 진단 파일·HUD 문구 | `debug/.../dev/DiagnosticFileWriter.kt`: `DiagnosticFileWriter`(JSONL·회전·상한·유실 요약·중단 세션 표식), `DiagnosticLogConfig`; `dev/DiagnosticHud.kt`: `format`(`원문 기록 중` 표시); `dev/DebugCommandReceiver.kt`: `DebugCommandReceiver`(adb 명령 `begin`·`submit`·`raw-text`·`state`·`voice-start`·`voice-finish`·`voice-cancel-restart`·`screen-dump`, DUMP 권한); `dev/ScreenDump.kt`: `ScreenDump`(화면 추론 실험용 `ScreenObservation` JSON 덤프와 `-input.json`, `files/screen-dumps/`), `jsonString`; `dev/ScreenReasoningInput.kt`: `ScreenReasoningInput`(`screen`: 관찰 → 요소 목록·문맥 글자·OCR 배치(글자 상자 중심 기준, 중복 제거), `inReadingOrder`: 같은 줄 묶음 읽는 순서, `caseJson`: 사례 입력, `dumpJson`); `dev/TracingTripInterpreter.kt`: `TracingTripInterpreter`(Gemma 공개 값으로 백엔드·출력 길이·원문 기록) |
| Activity 진입·전면 상태 | `main/.../MainActivity.kt`: 앱 종료 확인 뒤 세션 종료·접근성 서비스 해제·`finishAndRemoveTask` |
| 시작·설정 화면과 공용 버튼 | `main/.../ui/BaroHelpApp.kt`: `BaroHelpApp`(시작 화면의 플로팅 버튼 켜기/끄기와 앱 종료 확인; 서비스가 꺼져 있으면 켜기에서 접근성 설정 열기), `Palette`, `failureMessage`; 투명 테마 `res/values/themes.xml`: `Theme.BaroHelp.Panel` |
| 패널(입력·질문·확인·모드·결과) | `main/.../ui/HelpPanel.kt`: `PanelFrame`, `PanelContent`, `QuestionContent`(미해결 질문에만 "이 조건은 빼고 찾기"), `PassengerContent`, `PassengerCounter`, `PlanContent`, `PlanRows`, `DiagnosticHudLine`(debug `DevTools.hud`가 있을 때만 표시) |
| 도움 세션 전이·취소·진척 확인 | `main/.../session/HelpSessionController.kt`: `begin`, `submitText`, `submitPassengers`, `dropUnresolved`(미해결 질문 출구: AI 없이 `unresolved`만 비운 사본), `interpretText`, `collectConditions`, `confirmPlan`, `chooseMode`, `stop`, `exit`(작업 취소·요청 폐기·Idle), `assist`, `guide`, `act`, `awaitTarget`(고정 대상 대기·다른 앱 복귀 확인), `recover`·`resumeRecovery`(복구 대기와 다시 확인), `StepOutcome`, `PendingAction`(결과 미확인 조작 재전송 차단), `move`(모든 상태 변경과 진단 기록), `fail`(진단 이유 코드); `SessionTiming`: OCR(`screenReadRetryCount`·`screenReadRetryDelayMillis`·`readEpisodeMillis`)·전환(`transitionPollMillis`·`transitionWaitMillis`)·조작 확인(`progressTimeoutMillis`)·노이즈(`maxStaleEvaluations`) 예산 분리; `onSpeechOutputFailure`(세션당 한 번 알림), `SessionTiming.speechOutputTimeoutMillis`, `screenReadRetryCount`, `screenReadRetryDelayMillis`; `session/HelpSessionState.kt`: `HelpSessionState`(`Recovering`), `RecoveryReason`, `recoveryTitle`·`recoveryBody`·`recoveryAction`(음성·패널·오버레이 공용 문장), `FailureReason` |
| STT와 공통 엔진 결과 | `main/.../engine/SpeechRecognitionEngine.kt`: `SpeechEvent`; `engine/EngineResult.kt` |
| 앱 조건 검사·질문·확인·조회 시각 | `main/.../session/TripConditionPolicy.kt`: `question`, `passengerQuestion`, `validPassengers`, `summary`(첫 확인 문장: 해석된 날짜·출발 시각과 구간), `plan`(핵심 요약 rows, 말하지 않은 날짜·시간은 ‘코레일톡에서 고르기’), `picksScheduleOnScreen`(말하지 않은 날짜·시간이 남음), `withChosenSchedule`(화면에서 고른 값으로 빠진 필드만 채운 사본, 지난 날짜·형식 오류는 null), `afterText`(첫·최종 확인 공용 시각 표기), `queryTime`, `QueryTime` |
| 앱 규칙·단계·표시값 | `main/.../session/HelpFlowRules.kt`: `HelpFlowRules`(`screenKind`: 진단용 화면 종류 코드, `commit`: 수락한 판단의 진행 확정), `HelpStep.onExecuted`(실행한 단계의 진행 확정), `RuleDecision`(`Unsupported`·`Unrecognized`의 `code`: 진단 이유 코드, `ScheduleChosen`: 사용자가 대상 앱에서 고르고 적용한 날짜·시각), `HelpStep`, `HelpMode`, `ExpectedChange`, `ConditionQuestion`, `ConfirmedPlan` |
| 새 요청 해석 전용 계약·조건 | `main/.../engine/TripInterpretationEngine.kt`: `TripInterpretationEngine`, `TripInterpretationRequest`, `TripInterpretation`, `TripConditions`, `PassengerCounts`, `TrainType`, `CabinClass`, `SeatPosition`, `SeatDirection` |
| OCR·음성 출력 계약 | `main/.../engine/OcrEngine.kt`: `OcrRequest`, `OcrResult`, `OcrLine`; `engine/SpeechOutputEngine.kt`: `speak` |
| 새 경계의 개발 대체 구현 | `debug/.../dev/FakeIntegrationEngines.kt`: `FakeTripInterpretationEngine`, `FakeOcrEngine`, `FakeSpeechOutputEngine`; `test/.../dev/FakeIntegrationEnginesTest.kt`, `androidTest/.../EngineComponentsTest.kt`(팩토리와 독립적인 대체 엔진 계약 테스트) |
| 코레일톡 정상 절차·후보·좌석 대조 | `main/.../korail/KorailFlowRules.kt`: `nextStep`(확정본 사본에서 판단), `evaluate`, `passengersShown`(조회 화면 인원 칸 대조: 유형별 표시 또는 인원 화면 확인 뒤의 합계 표시), `Progress`·`committed`·`p`(판단 사본과 확정 진행 분리, `lastPageNumbers`: 스크롤 페이지 겹침 확인), `classify`·`Screen`(nextStep과 `screenKind`가 같은 화면 분류 순서 사용), `reset`, 공용 `stationMatches`(실기기에서 확인한 울산/울산(통도사) 동등 표기를 역 선택·폼·결과 카드에 적용), `applyPassengers`(인원 대조 후 화면 밖 적용 버튼 탐색), `pickSchedule`(말하지 않은 날짜·시간을 달력에서 사용자가 고르도록 대기, `Progress.schedulePickAsked`), `scheduleOnForm`(달력 열기 전 표시 `scheduleLabelBefore`와 비교해 바뀐 적용 표시만 받음, 닫힌 직후 두 번 더 읽기 `SCHEDULE_SETTLING`, 그대로면 `SCHEDULE_CONFIRM`·고르지 않았으면 `SCHEDULE_NOT_CHOSEN` 복구 카드), `appliedSchedule`(폼의 `N시 이후` 적용 표시만 읽음), `noticeButton`·`notice`(역 공지·이벤트 같은 안내 창을 버튼 구성으로 알아보고 확인·닫기를 누름, 같은 창은 `Progress.noticesDismissed`로 한 실행 2번까지), `step`의 `acceptNotice`(기대 화면 대신 안내 창도 진척으로 봄, 예매 단계는 제외); `KorailCandidates.kt`: `page`, `stationNames`(결과 카드의 괄호 역명 보존), `cabinSegment`(객실별 판매 상태 구간), `KorailTrain`; `KorailSeats.kt`: `seats`, `count`, `cars`; `KorailFlowRules.resultsContext`: 동일 창·조건의 날짜/정렬 검증 보관 |
| 캡처·좌표/프레임 검증 | `main/.../accessibility/AccessibilityScreenGateway.kt`: `disableService`(연결된 접근성 서비스의 `disableSelf`), `readOcr`, `refreshVisual`, `perform`, `captureFrame`·`CaptureOutcome`(캡처 실패 원인 코드 보존), `awaitStill`(스크롤 뒤 화면 정지 대기), `PERMANENT_CAPTURE_ERRORS`(보안 창·권한 없음 캡처 거부); `OcrFrameMapping.kt`: `map`; `OcrTiming.kt`: 캡처/인식 대기·결과 유효 기간/간격, `isFresh` |
| 세션의 화면 경계·관찰값 | `main/.../accessibility/ScreenGateway.kt`: `ScreenGateway`(`refresh`: 재시도 시 재관찰, `gap`: 관찰 없음 이유), `ScreenGap`, `TapResult`; `accessibility/ScreenObservation.kt`: `ocrFailure`(소비부 오류 구분), `findUnique`, `TargetRef`, `isTransitionPlaceholder`(설명 전용 비조작 단일 노드 제외) |
| 접근성 읽기·탭·대상 필터 | `main/.../accessibility/AccessibilityScreenGateway.kt`: `refresh`, `tap`, `activeTargetRoot`, `truncated`(마지막 읽기의 500노드 상한 잘림, 읽기 전용) |
| 서비스 수명·이벤트·주기 읽기 | `main/.../accessibility/BaroAccessibilityService.kt` |
| B 버튼·강조·안내 카드·토스트 창 | `main/.../overlay/OverlayController.kt`: `render`(`Recovering` 카드·다시 확인 `onResumeTapped`, `WaitingForUser`도 카드로 표시하고 화면 위에 배치), `renderHud`(debug 상태 줄만 갱신), `removeAll`; `overlay/OverlayViews.kt`: `HelpButtonView`, `SpotlightView`, `OverlayCard` |
| 개발 빌드 구성·대체 엔진 | `debug/.../AppComponentsFactory.kt`(OCR은 `ocr/MlKitOcrEngine`, 요청 해석은 기기에 모델 파일이 있으면 `ai/GemmaTripInterpreter`를 `TracingTripInterpreter`로 감싸고·없으면 대체, TTS는 `speech/AndroidSpeechOutputEngine`, 원문 기록 스위치는 SharedPreferences `debug_tools`, 진단 엔진 구분 `OCR_AI_TTS_REAL`/`OCR_TTS_REAL`): `createAppComponents(context)`; `debug/.../dev/FakeEngines.kt`: `FakeSpeechRecognitionEngine`; `dev/TestTripReplies.kt`: 개발용 고정 해석 응답(`NO_DATE` 표식으로 날짜 미정 재현, 날짜 답변 내일/모레); `dev/TestTargetRules.kt`: `TestTargetRules`(말하지 않은 시간은 사용자가 테스트 화면에서 고르도록 대기, 날짜 고르기는 재현하지 않음), `TestTargetLabels` |
| 개발용 테스트 화면 | `debug/.../dev/TestTargetActivity.kt`, `debug/AndroidManifest.xml` |
| release 미연결 구성 | `release/.../AppComponentsFactory.kt` |
| Unit 테스트 | `test/.../session/HelpSessionControllerTest.kt`(진단 재시도 번호·종료 보존·원문 미기록, 스위치 켠 원문·시간 누락 기록 포함), `test/.../dev/DiagnosticFileWriterTest.kt`(원문 스위치 포함), `test/.../dev/TracingTripInterpreterTest.kt`, `test/.../dev/DiagnosticHudTest.kt`, 단계 0 결함 재현(`@Ignore`): `KorailResultsReadingTest`의 F09, `KorailCandidatesTest`의 F14, `HelpSessionControllerTest`의 F03, `test/.../dev/FakeEnginesTest.kt`, `test/.../accessibility/ScreenObservationTest.kt`, `test/.../session/TripConditionPolicyTest.kt`, `test/.../dev/TestTargetRulesTest.kt`, `test/.../accessibility/OcrFrameMappingTest.kt`, `OcrTimingTest.kt`, `test/.../korail/`(`KorailResultsReadingTest`: 헤더 없는 목록·검증 맥락 폐기), `test/.../session/SessionSpeechOutputTest.kt` |
| 화면-세션 연결 테스트 | `androidTest/.../HelpFlowTest.kt`, `EngineComponentsTest.kt`, 명시 실행용 `KorailDeviceProbeTest.kt` |

전체 구조와 요청 흐름 설명은 `docs/projects/baro-help/guide/architecture.html`에 있다.

앱 ID/namespace는 `com.barohelp.app`이다. `AppComponents`의 네 엔진과 앱 규칙을 `AppContainer`에 수동 주입한다. debug는 자체 테스트 화면/코레일톡을, release는 코레일톡을 허용하되 실제 엔진은 NOT_AVAILABLE다. 실제 마이크를 쓰는 구성만 `speechRequiresMicrophone=true`다. 요청 해석과 기본값 사본은 세션/정책, 정상 화면 판단은 `rules` 소유다. 코레일톡 종료 지점은 예약 완료 팝업이며 결제 버튼을 누르지 않는다. 담당자 연결과 시간/OS 제한은 `guide/engine-handoff.md`를 따른다. 자체 테스트 화면의 날짜/승객/열차/좌석 검증 한계는 유지된다. OCR 원본은 입력 이미지 좌표, 검증 사본은 창의 실제 화면 좌표다. SDK 경로·IDE·캐시·APK는 Git 제외다.

## 승차권 작업 분기

- 승차권 작업 분기 (2026-11-28). `TripInterpretation.task`를 `HelpSessionController`가 확인하고, 예매 외 작업은 예매 조건 검증을 거치지 않고 `HelpFlowRules.nextStep(TripTask, ScreenObservation)`으로 전달한다. Debug `TestTripReplies`는 새 작업과 모호한 요청의 고정 응답을 제공한다.
- `KorailFlowRules.nextStep(TripTask, ScreenObservation)`은 홈·전체메뉴의 '나의 티켓', 직접 로그인 대기, `isEmptyTicketList`(선택된 '나의 티켓' 및 빈 목록 문구)를 판단한다. 로그인 화면을 벗어나 홈·전체메뉴가 보이면 `TICKET_LOGIN_RETURNED_TO_ENTRY`로 종료한다. 현재 미연결인 반환 요청은 `RETURN_PATH_UNVERIFIED`로 종료한다.
- `TripTask.CANCEL_RESERVATION`은 `cancelReservation`으로 진입한다. 홈과 확인된 여행 탭에서 전체메뉴를 열 수 있다. `ReservationList`는 제목, 취소 버튼, 확인 창 문구와 빈 문구를 출처별로 구분한다. 사용자가 확인 창을 닫은 뒤 예약이 남으면 다시 고르도록 안내하고 앞선 확인 창의 완료 근거를 폐기한다. 같은 출처의 새 확인 창과 새 빈 목록이 차례로 관찰돼야 완료한다.
- 취소 버튼과 최종 확인의 실제 관찰 영역은 `UserAction.avoidBounds` → `WaitingForUser.avoidBounds`로 전달한다. 오버레이는 해당 영역의 반대편에 배치하고 이 단계에는 플로팅 B 대신 카드의 멈추기 버튼을 표시한다.
- Debug `TestTripReplies`의 작업 예시는 공백을 제거해 비교한다. 미등록 첫 요청은 빈 작업과 빈 조건으로 되묻고, 정해진 예매 예시와 날짜 미정 표식 및 예매 후속 답변은 유지한다.
- 2026-11-30 검증 보완. `HelpSessionController`는 `RETURN_TICKET`을 해석 직후 `RETURN_TICKET_UNSUPPORTED`로 끝내 목표 확인·모드 선택을 거치지 않는다. `task=null`이면 세 선택지(`TASK_OPTIONS`)가 있는 작업 질문을 보이고, `answerQuestion`의 작업 선택은 `chooseTask`가 AI 없이 해석을 만들고 바로 조건 수집·모드 선택으로 간다(`request.taskChosen`). 예매가 아닌 목표를 부정하면 해석을 비우고 처음 입력으로 돌아간다. `task` 속성은 패널의 모드 설명(`mode_automate_detail_cancel`)에만 쓴다. 입력 상태의 음성 안내는 '무엇을 도와드릴까요?'다.
- `KorailFlowRules.nextStep(TripTask, …)`은 예매 경로처럼 실행 단계에 `onExecuted` 확정을 붙인다. `hasTabBar`는 하단 탭(홈·나의 티켓·전체메뉴와 선택된 탭)을 인식해 어느 탭에서도 '전체메뉴'·'나의 티켓'으로 간다. `ticketTaskDetour`는 시작·이동 화면이 아니면 코레일톡 안내 창을 예매와 같은 `notice`로 닫고, 예매 진행 화면(조회 결과·좌석 등)에서는 `Recover(SCREEN_UNKNOWN, TICKET_TASK_OFF_PATH)`로 바로 뒤로 가기 복구를 안내한다. 내 티켓 작업에서 예약 목록·장바구니를 보면 같은 복구를 쓴다. 빈 '나의 티켓'의 완료 문구(`EMPTY_TICKETS`)는 결제 전 예약을 보는 위치를 함께 알린다.
- 결제 전 예약 취소는 대상 선택을 넘길 때 카드의 구간·시각 설명(`reservationCards`, `RESERVATION_CARD`)을 `cancellationCards`로 기억한다. 확인 창 뒤 같은 목록에서 기억한 카드 중 일부만 사라지면(`removedOnly`) 선택한 예약의 취소 완료로 끝낸다. 같은 목록에서 보이는 카드가 바뀌면(스크롤) 다시 판단해 기준을 새 화면으로 바꾼다. 카드가 그대로거나 새 카드가 보이면 기존처럼 다시 고르게 한다.
- Debug `DebugCommandReceiver`에 `fixed-replies`(모델 파일이 있어도 요청 해석만 `TestTripReplies`로)와 패널·카드 버튼과 같은 세션 명령(`confirm-goal`·`confirm-plan`·`answer`·`choose-mode`·`stop`·`resume`·`recovery-back`·`reset`)을 두었다. Debug `AppComponentsFactory`는 스위치 값을 보고 Gemma와 고정 응답 중 하나를 부르는 해석 엔진을 주입한다. `state` 결과는 직접 조작 단계의 대상 강조를 `:highlight`로 붙인다.
- 결제 여부 질문(2026-11-30 팀장 결정). `TripTask.CANCEL_TICKET`(결제 여부를 말하지 않은 취소)이면 세션의 `routeTask`가 `paymentQuestion`(‘취소하실 표를 이미 결제하셨나요?’, 표를 특정했으면 `TripConditionPolicy.ticketLabel`로 표 이름을 넣음)과 `PAYMENT_OPTIONS`를 묻는다. 작업 질문 선택지는 '기차표 예매·내 티켓 확인·표 취소'다. 버튼 선택(`chooseTask`)은 AI 해석과 같은 `routeTask`를 쓰고 표 정보를 유지한다. `RETURN_TICKET`은 결제한 표 반환 갈래로, 세션이 '결제한 표 반환은 아직 지원하지 않아요.'로 끝내며 `KorailFlowRules`의 `RETURN_TICKET`은 나중에 채울 진입점이다.
- `KorailFlowRules.noticeButton`은 여러 줄 설명이 붙은 눌림 항목(안내 이미지)을 버튼 판단에서 뺀다(2026-11-30 첫 화면 안내 창). 예매와 승차권 작업이 같은 판별을 쓴다.
- `HelpFlowRules.nextStep(task, ticket, observation)`은 사용자가 특정한 표를 규칙에 넘긴다. `KorailFlowRules.ticketCards`는 결제 전 예약 카드마다 구간 설명(`RESERVATION_ROUTE`)·카드 안 날짜(`CARD_DATE`)·취소 버튼을 묶고, 날짜·역·출발 시각(정시 단위)이 맞는 카드가 하나면 그 취소 버튼을 `UserAction.highlight`로 강조한다. 없으면 '말씀하신 표가 목록에 없어요', 여럿이거나 카드를 읽지 못하면 기존처럼 고르게 한다. `WaitingForUser.highlight`이면 `OverlayController`가 안내 단계와 같은 강조 막(터치를 받지 않음)을 그 영역에 둔다.

## 코레일톡 이탈 처리 (2026-11-13 작업본)

- 2026-11-17 머지 리뷰 보완: `HelpSessionController.recover`는 뒤로 가기 후 `null` 전환 공백을 완료로 보지 않고 기존 `progressTimeoutMillis` 안에 다음 실제 관찰을 기다린다. 그동안 `backExpected`·`backTarget`을 보존하고 공백 지속은 ACTION_UNCERTAIN으로 멈춘다. `KorailFlowRules.results`의 열차 선택 판단은 좌석·호차 탐색을 비운 사본을 만들고 실행 확정 때만 반영한다. 버린 제안은 기존 좌석 맥락을 유지한다. 두 테스트 파일에 공백/만료/중단·새 열차 선택/제안 폐기 회귀를 추가했다.

- `OverlayController.showCard`: 카드는 전체 폭으로 대상의 반대편(위/아래)에, 직접 할 차례에는 위에 둔다. `OverlayCard`의 접기/펼치기(`applyCollapsed`, 제목이 바뀌면 다시 펼침, 접으면 debug 상태 줄도 숨김)와 `OverlayController.cardParams`(창 크기를 보이는 카드와 같게 두고 좌우 간격 `CARD_SIDE_DP`는 창 밖에 둠, 접으면 창을 내용 폭 알약으로 줄여 오른쪽 끝에 둠). 카드는 그림자 대신 테두리를 쓴다(그림자용 투명 여백이 대상 앱 터치를 가로챘다, 2026-11-23). 11/15의 폭 제한·구석 배치(`OverlayCardPlacement.kt`)·끌기는 2026-11-22 팀장 결정으로 되돌렸다.

- `KorailFlowRules.selectedOptions`/`options`: 모든 탭에 남는 '선택된 옵션'과 적용 버튼 사이 요약을 읽어 현재 네 조건을 대조한다. 전부 맞으면 탭 재방문에도 '선택 완료'를 안내하고, 다르면 해당 항목만 수정한다. 요약 미확인은 기존 항목 검사, 토글과 충돌은 재관찰로 처리하며 과거 방문 맥락은 추가하지 않는다.

- 복구 안내 보완: `recoveryCanGoBack`에 해당하는 복구 카드에는 `OverlayViews.CardContent.recoveryBackAction`의 실제 뒤로 가기 버튼을 표시한다. 서비스는 `HelpSessionController.goBackForRecovery`에 명령을 전달하며, 세션은 고정 대상과 관찰 버전을 확인해 알려진 닫기 대상 또는 `ScreenGateway.goBack` 1회를 실행하고 새 화면을 판단한다. `AccessibilityScreenGateway.goBack`은 최신 허용 창을 확인한 뒤 OS BACK을 보낸다. 날짜 복구의 `RuleDecision.Recover.backExpected`는 중간 결과에서 수정 폼으로 재진입하지 않고 날짜가 보이는 홈까지 단계별 복귀를 유지한다. `KorailFlowRules.recoveryBackTarget`은 관찰한 조회 수정 취소 확인창에만 적용한다.

- 2026-11-15 사용자 피드백으로 중복 날짜 확인을 제거했다. 첫 확인과 최종 조건 확인에 날짜를 표시하며, 최종 확인 뒤 바로 모드를 선택한다. `HelpPanel`은 코레일톡을 실행하고 `chooseMode(requestedPackage)`는 그 패키지를 기다려 시작한다. 일반 요청에서 개발용 모형을 자동 실행하지 않는다. 실행 시 날짜 유효성 재검사는 유지한다.

- `KorailFlowRules.offPathDecision`: 예매 전 열차/좌석/인원/정렬의 알려진 불일치를 `RuleDecision.Recover(OFF_PATH)`로 모은다. 사용자가 뒤로 가기로 조회 화면에 돌아와 다시 확인한다. 미지의 화면은 추측해 자동 조작하지 않는다. 예매 실행 후 완료/로그인/기존 확인 안내 이외 화면은 `BOOKING_RESULT_UNKNOWN`으로 멈춘다. 새 조회는 `Progress`를 새로 만들어 이전 열차·좌석 탐색 맥락을 버린다.
- `KorailFlowRules.seats`는 체크된 좌석과 선택 수 문구를 대조한다. 두 수만 다르면 `SEAT_COUNT_SETTLING`으로 다시 읽고 이번 관찰의 좌석은 보관하지 않는다. 선택 좌석의 위치·방향 불일치는 `SEAT_MISMATCH`로 복구한다.
- `HelpSessionController.assist`(2026-11-19): `ScheduleChosen`을 받으면 `withChosenSchedule`로 실행 조건·`confirmedConditions`·해석 사본의 빠진 날짜·시간만 채우고 같은 화면을 다시 판단한다. 받을 수 없는 값이나 채울 필드가 없을 때 온 값은 `SCHEDULE_INVALID`로 멈춘다. 진단 `schedule.chosen`은 채운 여부만 남긴다.
- `HelpSessionController.assist`: `Recover`에서 미확정 안내를 폐기하고 사용자 선택을 기다린다. `SessionTiming.userActionWaitMillis`(기본 120초)는 직접 처리(로그인·달력 고르기) 대기를 제한하며 같은 처리는 앱 왕복으로 초기화하지 않고, 처리 제목이 바뀌면 새로 잰다. 사용자 처리 완료는 고정 대상 패키지에서만 인정한다.
- `RecoveryReason.SCREEN_UNKNOWN`·`OFF_PATH`·`USER_WAIT_TIMEOUT`: 기존 공용 제목/본문 함수로 패널·오버레이·음성을 함께 표시한다. 미분류 화면 재읽기 15초와 화면 변화 대기는 유지하되 만료 안내를 구분한다. 검증 범위는 [조사 보고서](../../../reports/2026-11-13.md)를 따른다.
- `KorailFlowRules.form`: 날짜 항목이 없는 조회 조건 수정 폼은 `DATE_UNVERIFIED`/`FORM_DATE_MISSING`으로 조회를 막고 날짜가 보이는 홈으로 직접 복귀하도록 안내한다. 실제 이전 날짜 재조회 관찰에 근거한다.

## 개발 하네스

| 기능 | 경로·심볼 |
|---|---|
| 공통 작업 규칙 | `AGENTS.md` |
| Claude 규칙/등록 | `.claude/CLAUDE.md`, `.claude/settings.json` |
| Codex 등록 | `.codex/hooks.json` |
| 공통 종료 검사 | `.agents/hooks/finish-check.mjs`, `recordEvent`, `signatureOf` |
| 커밋 제안 형식 | `.agents/hooks/commit-message.mjs`, `inspectCommitProposals` |
| 절차 원본 | `.agents/skills/*/SKILL.md` |
| 실제 Codex 발견 상태 조회 | `.agents/hooks/inspect-codex-hooks.mjs` |
| 회귀 검사 | `.agents/hooks/commit-message.test.mjs`, `.agents/hooks/finish-check.test.mjs` |
| PR 템플릿 | `.github/pull_request_template.md` |

## 화면 추론 실험 도구 (PC)

| 기능 | 경로·심볼 |
|---|---|
| 사례 만들기·검사·채점 CLI | `tools/screen-reasoning/eval.mjs`: `parseCommand`·`canonical`(한 줄 명령), `actionList`·`COMMON_ACTIONS`(형식 2 행동 목록과 채점용 명령), `unreachableAnswers`(형식 2로 고를 수 없는 정답 알림), `invalidCode`(무효 판정), `judge`(정답·오답·무효·실패·위험, `format`이 actions면 번호를 명령으로 바꿔 판정), `checkCase`, `makeCase`, `score`·`percentile`(실행별 묶음 집계, 입력 대상·중복 분리), `formatReport`, `loadCases`, `loadResults`, `main`(`make-case`·`check`·`score`·`actions`) |
| AI 실행(PC) | `tools/screen-reasoning/run-ai.mjs`: `parseArgs`, `defaultRunId`, `instrumentCommand`, `instrumentPassed`, `inputFiles`(정답 파일 제외), `stagedInput`(보낼 사본에 행동 목록 글 `actions`를 붙임), `litertVersion`, `main`(입력 파일만 기기로 보내 실행 → 결과 JSONL·`run.json` 받아 오기 → 기기 사본 삭제) |
| AI 실행(기기, androidTest) | `ai/ScreenReasoningDeviceTest.kt`: `run`(사례 → 결과 JSONL·`run.json`, 웜 60초/콜드 120초 제한, `TIMEOUT`·`ENGINE_ERROR`, 입력 토큰 수, 생각 채널을 `raw`와 분리); `ai/ScreenReasoningPrompt.kt`: `systemInstruction`(sr-v1·sr-v2·sr-v3·sr-v4), `answerFormat`(sr-v4는 actions), `userMessage`(요소 한 줄 목록 또는 sr-v4의 번호 매긴 행동 목록, 입력 A/B); `ai/ScreenReasoningFacts.kt`: `elementTags`·`screenFacts`(sr-v3의 사실 표시, 다음 행동은 정하지 않음) |
| 회귀 검사 | `tools/screen-reasoning/eval.test.mjs`, `tools/screen-reasoning/run-ai.test.mjs`, `androidTest/.../ai/ScreenReasoningPromptTest.kt` |

## 참고용 웹 프로토타입

| 기능 | 경로·심볼 |
|---|---|
| v2 화면·상호작용·고정 시나리오 | `docs/projects/baro-help/reference/prototype/b-helper-v2.html`: `Component`, `nextTarget`, `onAppClick`, `autoStep`, `renderVals` |
| Claude Design 생성 런타임 | `docs/projects/baro-help/reference/prototype/support.js`: `parseDcDocument`, `evalDcLogic`, `loadReactUmd`, `init` |
| 출처·열람 방법·제품과의 차이 | `docs/projects/baro-help/reference/prototype/README.md` |

사본의 이름만 저장소 파일명 규칙에 맞췄으며 HTML·JS 내용은 원본 그대로다. 가상 기차 앱 내부 DOM을 조작하는 예시이므로 실제 Android 접근성 구현으로 재사용했다고 기록하지 않는다.

## 코드 → 문서 역방향 매핑

| 변경 경로 | 갱신 문서 |
|---|---|
| `.agents/hooks/finish-check.mjs`, `commit-message.mjs` | `docs/harness.md`, 검증 지침, 엣지맵 |
| `tools/screen-reasoning/`, `debug/.../dev/ScreenDump.kt`, `ScreenReasoningInput.kt` | 실험 도구 안내(`guide/screen-reasoning-eval-tools.md`), 진단 안내, 입출력 형식(형식이 바뀔 때만), 이 코드맵, 엣지맵, 검증 지침 |
| `.codex/hooks.json`, `.claude/settings.json`, `inspect-codex-hooks.mjs` | `docs/harness.md`, 엣지맵 |
| `.agents/skills/prepare-commit/`, Claude 래퍼 | `AGENTS.md`, `docs/harness.md` |
| 하네스 테스트 | 검증 지침 |
| 실험 코드·계약의 main 제외 | 루트 README, `docs/README.md`, `AGENTS.md`, 개요·기술 방향·이 코드맵·엣지맵·검증 지침 |
| `reference/prototype/b-helper-v2.html`, `support.js` | 프로토타입 README, 이 코드맵, 엣지맵, 검증 지침; 제품 해석이 바뀌면 개요·서비스 범위·기술 방향 |
| 제품 코드 신규 도입 | 개요·이 코드맵·엣지맵·검증 지침에 실제 계약/심볼 추가 |
| `android/` 빌드 구성·Wrapper·버전, Android 관련 `.gitignore` | 루트 README, 기술 방향, 이 코드맵, 검증 지침 |
| `android/app/src/main/` Activity·UI·manifest·리소스 | 개요, 기술 방향, 이 코드맵, 엣지맵, 검증 지침 |
| `session/`, `accessibility/`, `overlay/`, `engine/` | 기술 방향, 아키텍처 설명, 이 코드맵, 엣지맵, 검증 지침 |
| `android/app/src/debug/`, `release/`, 테스트 | 이 코드맵, 엣지맵, 검증 지침 |
| `korail/`, `AppComponentsFactory.kt`, `OcrFrameMapping.kt` | 엔진 전달 안내, AI/OCR·음성 연결 안내, 개요·기술 방향·아키텍처·이 코드맵·엣지맵·검증 지침 |
| `diagnostics/`, `debug/.../dev/DiagnosticFileWriter.kt`, `DiagnosticHud.kt` | 진단 안내(`guide/diagnostics.md`), 아키텍처 설명, 이 코드맵, 엣지맵, 검증 지침 |

## OCR 구현 초안

- 계약: engine/OcrEngine.kt의 OcrEngine·OcrRequest·OcrResult·OcrLine(앱 소유). PR #4의 별도 engine/OcrResult.kt는 main 계약과 중복돼 2026-11-09 머지 때 제거했다.
- ocr/MlKitOcrEngine.kt: OcrEngine 구현, recognize. 한국어 번들 인식, 내부 이미지 복사본 수명 관리, 취소 후 결과 폐기.
- androidTest/.../ocr/MlKitOcrEngineTest.kt: 합성 이미지·frameId·빈 결과·시작 전 취소 테스트. S23+에서 3개 통과했으며 처리 도중 취소는 미검증.
- 호출·실패·인계는 guide/ocr-speech-integration.md를 따른다. 빌드 구성 연결은 별도 작업이다.

### OCR 코드 → 문서 역방향 매핑

| 변경 경로 | 갱신 문서 |
|---|---|
| ocr/MlKitOcrEngine.kt, engine/OcrEngine.kt | OCR·음성 연결 안내, 이 코드맵, 엣지맵, 검증 지침, 기술 방향, 아키텍처 설명 |
| androidTest/.../ocr/MlKitOcrEngineTest.kt | 이 코드맵, 검증 지침 |

## AI 요청 해석 엔진

- 계약: engine/TripInterpretationEngine.kt(앱 소유). 엔진 내부 선택과 실측은 reference/ai-engine-tradeoffs.md.
- ai/GemmaTripInterpreter.kt: TripInterpretationEngine 구현, interpret. Gemma 4 E2B(LiteRT-LM 0.16.1), 생성 시 백그라운드 로딩(GPU 우선·실패 시 CPU, 로딩 직후 짧은 예열 생성 — `warmUp` 기본 켬, 예열은 `lastRawOutput`을 바꾸지 않음), 요청마다 새 대화·순차 처리, 취소 시 cancelProcess, 모델 없음 NOT_AVAILABLE·생성/파싱 실패 FAILED. 응답 스키마 강제는 기본 끔(useResponseFormat). 토큰 한도 2048(`MAX_TOKENS`, GPU 기본 FP16 정밀도에서 입력이 2048토큰을 넘으면 출력이 깨져(S25+ 실측, 다른 Adreno GPU 공개 보고) 넘치면 실패하도록 둔다. 입력과 출력을 합해 이 안에 들어가야 한다). logcat에는 첫 출력·완료·취소 시간과 출력량만 기록한다(원문 제외). debug 팩토리는 모델이 있을 때 해석 제한 40초, 없을 때 8초를 적용한다. 생성자의 `backends`(시도 순서)·`maxTokens`(엔진 토큰 한도)·`neutralPenalty`(반복 억제 명시 끔)는 평가 비교용이며 기본값이 앱 동작이다. `awaitReady`(internal)는 평가에서 로딩과 첫 요청 시간을 나눠 잴 때만 쓴다. debug 팩토리는 이 엔진의 공개 속성 `lastRawOutput`·`backendName`을 진단 기록에 읽으므로(`TracingTripInterpreter`) 이름·의미가 바뀌면 debug 구성도 함께 고친다.
- ai/TripJson.kt: 시스템 프롬프트(systemInstruction, 평가로 고른 v5, 출력은 말한 키만 — 이어서 답할 때는 바꾼 키만), 멀티턴 입력 조립(userMessage: 날짜표 dateGuide와 이전 해석 유지 지시 포함, 이전 해석은 값이 있는 키만 넣음 — `toJson(omitNull = true)`), 출력 파싱(parse: 코드블록·누락 키 수용, 따옴표 없는 시각·끝 쉼표 보정, 초 단위 시각은 초를 뗌, 잘못된 명시 enum은 unresolved, 소수·문자열·범위 밖 승객 수는 null), toJson. `fixedTimeAnswer`는 출발 시각 질문에 대한 두 고정 선택지 문구를 09:00/00:00으로 변환하고 이전 해석의 다른 조건을 보존한다. 최상위 함수 `mergeFollowUp`은 이전 해석이 있는 요청에서 모델 출력에 없거나 형식이 틀려 null이 된 필드를 이전 값으로 유지하고(유효한 새 값만 반영, null 철회는 구분하지 않음), 이전 값으로 되돌린 필드의 잘못된 선택 문구를 unresolved에서 뺀다. 최상위 함수 `checkTravelDate`는 발화에 날짜 표현이 없는데 이전과 다른 날짜가 나오면 이전 값으로 되돌리고, 상대 날짜 단어가 하나뿐이면 기준 날짜(`referenceCalendar`, 날짜표와 같은 기준)로 계산해 확정한다. 숫자 날짜('22일', '12월 3일')가 하나뿐이면 기준 날짜 이후의 가장 가까운 그 날짜로 확정하고(`numberedDate`, '3일 뒤' 같은 기간·'다음 달'·없는 날짜는 제외), 요일 표현이 하나뿐이면(이번 주·다음 주·담주·다다음 주·요일만) 기준 날짜로 계산하고(`weekdayDate`, 이번 주의 지난 요일·오늘과 같은 요일·지난주는 제외), '모래'는 모레로 읽고, 'A 말고 B'는 A를 지운 나머지로 판단한다. 코드가 날짜를 계산해 확정하면 날짜·요일 표현만으로 된 unresolved 항목을 지운다. 최상위 함수 `checkDepartureTime`은 시각 표현(`TIME_PHRASE`, '시' 뒤에 정해진 말만 허용)이 하나뿐이면 하한은 코드 계산값(`clockTime`)으로 확정하고 '전·쯤·까지'는 null과 unresolved로 보내며, 시각 표현이 없으면 '시간 상관없어'·'몇 시든'류는 00:00, 근거 없는 새 시각은 이전 값으로 되돌리고, 시각이 정해지면 unresolved의 시각·시간 무관 표현을 지운다. '정오'는 12시로 읽고 'A 말고 B'는 A를 지운 나머지로 판단한다. 최상위 함수 `keepMentionedTime`은 발화의 시각 표현이 출발 시각과 unresolved 어디에도 남지 않으면 원문 시각을 unresolved에 넣는다. 최상위 함수 `checkDontCare`는 발화에 상관없다는 표현이 없는데 이전과 다른 열차 종류 ALL·객실/좌석 ANY가 나오면 이전 값으로 되돌린다. 최상위 함수 `checkPassengers`는 새 승객 구성에 근거 낱말(어른·아이·유아·경로·중증·경증 등)이 없는 유형이 있으면 이전 값으로 되돌리고 인원 표현을 unresolved에 남기며, 승객이 비었는데 유형 없이 인원만 말했으면('세 명', '혼자') 그 표현을 unresolved에 남긴다. 모든 유형 낱말에 인원수가 붙어 있으면('어른 둘 경로 하나') 모델 값 대신 코드로 센 구성을 쓰고(`countedPassengers`, '더·추가·빼·말고'가 있으면 제외) 인원만 적힌 unresolved 항목을 지운다. `checkDontCare`는 무관 표현과 해당 필드 낱말이 함께 있을 때(또는 앱이 그 필드를 질문했을 때)만 ALL·ANY를 인정한다. parse는 `conditions` 밖에 쓴 조건 키도 받는다. Gemma 엔진은 parse 결과에 병합(이전 해석이 있을 때)·`checkStations`·`checkTravelDate`·`checkDontCare`·`checkChoices`·`checkPassengers`·`checkDepartureTime`·`keepMentionedTime`을 차례로 적용해 반환한다.
- ai/StationCheck.kt: 최상위 함수 `checkStations`는 이번 요청에서 새로 나온 출발역·도착역을 발화의 역 이름으로 확인한다. 말한 이름의 일부만 쓴 값은 말한 이름으로 바꾸고('천안'→'천안아산'), 역 자리에 날짜 낱말이 오면 이전 값으로 되돌리고, 역 뒤 표지('에서'·'로'·'가는' 등)와 반대 칸이면 옮기고, 그 역할 표지가 붙은 역이 하나뿐이면 빈 칸을 채운다. '거쳐서·경유·들러·환승·갈아타'가 붙은 역(VIA)으로만 말한 이름은 출발·도착 칸에 두지 않는다('환승 없이'는 제외). 앱이 역을 질문한 답이거나 '출발역은'처럼 칸을 직접 말한 문장은 역할을 바꾸지 않고, 목록에 없는 이름은 그대로 둔다. `stationMentions`는 발화의 역 이름과 표지로 정한 역할을 순서대로 찾는다.
- ai/ChoiceCheck.kt: 최상위 함수 `checkChoices`는 이번 요청에서 새로 나온 열차 종류·열차 번호·객실·좌석 위치·좌석 방향의 구체 값을 발화의 근거 낱말로 확인하고, 근거가 없으면 이전 값(단일 요청이면 null)으로 되돌린다. 'ITX'만으로는 종류를 정하지 않고, 열차 번호는 'N번'이 있어야 하며 'N호차'는 열차 번호로 보지 않고 '15번'은 숫자만 남긴다. 창가와 통로 낱말을 함께 말하면 어느 쪽으로도 확정하지 않는다. 무관 값(ALL·ANY)은 `checkDontCare`가 다룬다.
- ai/KorailStations.kt: 역 이름 목록. 같은 패키지의 Java 리소스 `main/resources/com/barohelp/app/ai/korail-stations.txt`를 처음 쓸 때 읽는다(앱과 JVM 테스트가 같은 파일을 읽음). 읽지 못하면 빈 목록이 되어 역 확인이 해석을 바꾸지 않는다.
- tools/korail-stations.mjs: 국토교통부 TAGO 열차정보 API(공공데이터포털 15098552)의 시·도별 기차역 목록으로 위 리소스를 만드는 Node 스크립트. 인증키는 환경 변수 `TAGO_SERVICE_KEY`나 키 파일(`TAGO_SERVICE_KEY_FILE`, 기본 `~/.config/baro-help/tago-key.txt`)에서 읽고 저장소·앱·출력에 넣지 않는다. 흔한 낱말과 같은 역 이름을 거르고 영문 표기를 말하는 한글로 바꾼다('여수EXPO'→'여수엑스포'). 리소스는 직접 고치지 않고 이 스크립트로 다시 만든다.
- test/.../ai/CheckStationsTest.kt: 리소스 목록(344개, 대표 역 포함·거른 이름과 전철역 제외), 역 이름·역할 표지 찾기, 잘린 이름, 역 자리의 날짜 낱말, 직접 지정·질문 답 유지, 경유·환승역 제외를 JVM에서 검사.
- test/.../ai/CheckChoicesTest.kt: 열차·객실·좌석 근거 확인(근거 있는 값 유지, 근거 없는 값 되돌림, 호차와 열차 번호 구분, '번' 떼기, 창가·통로 동시 언급, 이어서 답할 때 이전 값 유지)을 JVM에서 검사.
- test/.../ai/KeepMentionedTimeTest.kt: 시각이 빠졌을 때 원문 시각을 unresolved에 남기는지 JVM에서 검사.
- test/.../ai/CheckPassengersTest.kt: 승객 근거 확인(유형 낱말 없는 인원은 확정하지 않고 unresolved로, 근거 있는 구성은 유지, 비어 있는 승객의 인원 표현 보존, 유형별 인원수 세기와 제외 조건)을 JVM에서 검사.
- test/.../ai/CheckDontCareTest.kt: 명시 무관 값 확인(근거 없는 ALL·ANY 제거, 상관없다는 표현이 있으면 유지, '괜찮'만으로는 근거로 보지 않음, 이어서 답할 때 이전 값 유지)을 JVM에서 검사.
- test/.../ai/CheckDepartureTimeTest.kt: 출발 시각 확인(하한 계산과 시간대·반·분, 뜻이 갈리는 시각·여러 시각은 그대로, '전'은 unresolved, '시간 상관없어'는 00:00, '시흥'·'시청' 등 근거 없는 시각 되돌림, 시각 질문 정리, 정오·몇 시든·바꿔 말한 시각)을 JVM에서 검사.
- test/.../ai/CheckTravelDateTest.kt: 날짜 근거 확인(말하지 않은 날짜 제거·이전 값 유지, 상대 날짜 단어 계산과 월말, 숫자 날짜 계산과 연말·기간·다음 달·없는 날짜 제외, 날짜 unresolved 정리, '보낼'·'일반실' 오탐 제외, 여러 표현은 모델 값 유지, 요일 계산·바꿔 말한 날짜·'모래')을 JVM에서 검사.
- test/.../ai/MergeFollowUpTest.kt: 이어서 답한 해석의 병합(빠진·잘못된 값은 이전 값 유지, 유효한 새 값·명시 무관 반영, 잘못된 선택 문구 정리)을 JVM에서 검사.
- androidTest/.../ai/TripJsonTest.kt: 모델 없이 파싱·잘못된 선택 조건의 질문 차단·날짜표를 검사(org.json이 JVM 단위 테스트에서 스텁이라 기기에서 실행).
- androidTest/.../ai/TripSealedSet.kt: 봉인 평가 세트 300개(단일 210, 질문 답 50, 정정 40). 정답은 계약만 보고 정했고 `-e set sealed`로 고른다. 목표 지표(처음 보는 문장 정답률·틀린 확정 문항 비율)를 재는 용도이며, 이 세트의 실패를 보고 프롬프트·코드 확인을 고치면 봉인 세트가 아니게 된다.
- androidTest/.../ai/TripFreshSet.kt: 두 번째 일반화 확인 세트 47개. 세 세트·프롬프트 예시와 역 이름·표현이 겹치지 않게 썼고 `-e set fresh`로 고른다.
- androidTest/.../ai/TripHoldoutSet.kt: 일반화 확인용 합성 문장 51개. TripEvalSet·프롬프트 예시와 역 이름·표현을 겹치지 않게 썼고, 실행기의 `-e set holdout`으로 고른다. 프롬프트·코드 확인을 이 세트에 맞춰 고치면 측정 의미가 줄어든다.
- androidTest/.../ai/TripEvalSet.kt·TripEvalDeviceTest.kt: 합성 평가 세트 54개(시각만 말한 경우 4개, 시각 오탐·'시간 상관없어요'·시각 질문 답 6개 추가)와 기기 평가 실행기(필드별 틀린 확정값·빠진 값·지연을 logcat `BaroEval`에 기록, 모델 없으면 건너뜀, `-e prompt`로 프롬프트 파일 교체, `-e backend`·`-e maxTokens`·`-e neutralPenalty`로 엔진 설정 비교, 실행 설정과 문항별 입력 글자 수 기록, `-e warmUp`으로 예열 비교, 로딩 완료·첫 요청 시간을 `COLD` 줄에 기록, 요약 첫 줄의 `wrongCases`는 틀린 값이 하나라도 나온 문항 수). 엔진의 `systemInstruction`·`backends`·`maxTokens`·`neutralPenalty` 생성자 인자는 이 비교용이다.
- 모델 파일 gemma-4-E2B-it.litertlm은 Git·APK에 넣지 않고 앱 전용 외부 저장소에 adb push한다. debug 구성은 파일이 있을 때만 실제 엔진을 쓴다.

### AI 코드 → 문서 역방향 매핑

| 변경 경로 | 갱신 문서 |
|---|---|
| ai/GemmaTripInterpreter.kt, ai/TripJson.kt | AI 엔진 트레이드오프, 이 코드맵, 검증 지침 |
| ai/StationCheck.kt, ai/KorailStations.kt, main/resources/.../ai/korail-stations.txt, tools/korail-stations.mjs | AI 엔진 트레이드오프, 이 코드맵, 엣지맵, 검증 지침 |
| test/.../ai/KeepMentionedTimeTest.kt, MergeFollowUpTest.kt, CheckTravelDateTest.kt, CheckDepartureTimeTest.kt, CheckDontCareTest.kt, CheckPassengersTest.kt, CheckStationsTest.kt, androidTest/.../ai/TripJsonTest.kt, TripHoldoutSet.kt, TripFreshSet.kt, TripSealedSet.kt, TripEvalSet.kt, TripEvalDeviceTest.kt | 이 코드맵, 검증 지침, AI 엔진 트레이드오프(평가 결과) |
| androidTest/.../ai/ScreenReasoningDeviceTest.kt, ScreenReasoningPrompt.kt, ScreenReasoningFacts.kt, ScreenReasoningPromptTest.kt | 실험 도구 안내, 이 코드맵, 엣지맵, 검증 지침, AI 엔진 트레이드오프(화면 추론 결과) |

## Android 한국어 TTS

- main/.../speech/AndroidSpeechOutputEngine.kt: speak. 기본 플랫폼 서비스의 설치된 오프라인 한국어 voice 선택, 요청별 초기화/onDone 완료/onError 실패/취소 stop·shutdown을 처리한다. 빌드 팩토리 연결은 후속이다.
- androidTest/.../speech/AndroidSpeechOutputEngineTest.kt: ttsProbe 명시 실행 전용. 입력 실패, 초기화 취소·재요청, 완료·취소·대기 요청 격리 점검. 물리적 재생/중단은 사용자 청취로 확인한다.
- main/.../speech/AndroidSpeechOutputEngine.kt의 isKoreanTtsLocale와 test/.../speech/KoreanTtsLocaleTest.kt: ko/kor 언어 코드 허용과 다른 언어 거부를 확인한다. Samsung kor/KOR 실기기 진단에 근거한 회귀 테스트다.
- 코드 → 문서 역방향 매핑: 위 엔진/테스트 및 Manifest의 TTS queries → guide/android-tts.md, 이 코드맵, 엣지맵, verification/verification.md, guide/ocr-speech-integration.md.

## Whisper 음성 인식

- `main/.../speech/WhisperSpeechRecognitionEngine.kt`는 `SpeechRecognitionEngine`을 구현한다. `main/cpp/whisper_jni.cpp`는 CPU 한국어 추론을 호출한다.
- `debug/.../AppComponentsFactory.kt`가 앱 내부 모델 유무에 따라 STT와 마이크 필요 여부를 결정한다. Release 주입은 그대로다.
- SpeechEvent.Preparing/Ready/Processing은 대기·실제 녹음·추론을 구분한다. HelpSessionController.listen은 단계별 watchdog을 전환하고 finishVoice는 준비 전 종료를 차단한다. Listening.isPreparing/isFinishing과 HelpPanel이 준비/듣기/처리 표시·종료 버튼·취소를 연결한다.
- SessionTiming.speechPreparationTimeoutMillis/speechTimeoutMillis/speechProcessingTimeoutMillis는 준비/녹음/추론 예산이다. SessionSpeechLifecycleTest는 독립 예산·자동 종료·준비 전 종료·시간 초과·비협조적 이전 계산 대기와 취소를 8개 JVM 회귀로 확인한다.
- 코드 → 문서: engine/SpeechRecognitionEngine.kt, session/HelpSessionController.kt·HelpSessionState.kt, ui/HelpPanel.kt, strings.xml, debug/dev/FakeEngines.kt와 해당 테스트 → 이 코드맵, 엣지맵, OCR·음성 연결 안내, 검증 지침, 엔진 인계.
- 코드 → 문서: `speech/`, `src/main/cpp/` → OCR·음성 연결 안내, 기술 방향, 이 코드맵, 엣지맵, 검증 지침.

- `debug/.../dev/DebugCommandReceiver.kt`의 음성 재현 명령 → `guide/diagnostics.md`, `guide/engine-handoff.md`, 이 코드맵, 엣지맵, 검증 지침. 실제 세션 명령만 호출하며 준비 중 종료는 IGNORED다.


### Debug VAD gate (2026-11-20)

main/cpp/whisper_jni.cpp의 NDEBUG 제외 영역은 모델 옆 ggml-silero-v6.2.0.bin으로 VAD를 실행한다. gate 로그는 NO_SPEECH/VAD_FAILED/TRANSCRIBE/BYPASS_MISSING_MODEL을 구분한다. 0구간·모델 처리 실패의 nullptr는 기존 Kotlin 엔진의 Failed(FAILED)로 연결된다. 공개 JNI 서명과 Kotlin은 변경하지 않았다. CMakeLists.txt의 log 링크는 Debug 전용이다. 대응 문서는 OCR·음성 안내·기술 방향·엣지맵·검증 지침이며 모델 원본은 artifacts/에만 둔다.

## STT 내용 A/B 평가

- debug/.../speech/SttContentProbe.kt: decode JNI 진입점, normalized/matches의 명시적 허용 전사형 판정. debug/cpp/whisper_content_probe.cpp: 동일 파라미터 기준의 greedy/beam5, 호출별 CPU context. main transcribe는 미변경이다.
- androidTest/.../speech/SttContentProbeDeviceTest.kt: 명시 실행·권한/세션 준비 확인·실제 1회 녹음·동일 버퍼 재사용·원문 없는 결과·로딩 포함 시간. test/.../speech/SttContentProbeTest.kt: 오전/오후·관계·숫자·부정·빈 입력의 판정 회귀.
- 코드 → 문서 매핑: 위 평가 소스와 CMake Debug 연결 → guide/stt-content-evaluation.md, 이 코드맵, 엣지맵, 검증 지침, README, 기술 방향. 공개 제품 계약 변경은 없다.

- SttContentProbeDeviceTest는 Activity 위 테스트 전용 안내 창에서 준비→실제 녹음 시작 후 발화 안내→처리 중을 표시한다. 창의 화면 켜짐 플래그와 finally 정리는 평가 테스트가 소유하며 일반 세션·UI에 추가하지 않는다.

- compareSameRecording은 준비 창에서 합성 정답을 표시하고 CountDownLatch로 사용자 시작 버튼을 기다린다(120초). 준비 버튼을 누르면 COUNTDOWN으로 넘어가며 취소하거나 창이 포커스를 잃으면 CANCELLED로 끝낸다. 녹음 직전 메인 스레드에서 창의 포커스와 Idle 상태를 확인한다. AudioRecord 시작 후에만 RECORDING을 보낸다. 결과의 startTrigger/startWaitMs는 준비 시점만 설명하며 decoder 시간에 합산하지 않는다. legacyModesDecodeSyntheticPcm은 별도 명시 sttLegacyProbe 실행으로 마이크 없는 기존 JNI 호출·버퍼 불변·복합 설정 거부를 확인한다. 두 테스트는 메서드 이름으로 선택 실행한다.

- 어휘 힌트 후보는 SttContentProbe.RAIL_PROMPT_ID/RAIL_PROMPT, comparisonModes/promptFor/validateInput이 고정 설정과 입력 종류를 검증한다. decode의 nullable prompt는 Debug JNI에서 호출 동안 보존하고 initial_prompt에만 연결한다. comparison 생략 시 기존 beam5 비교를 유지한다. SttContentProbeDeviceTest는 설정 ID/힌트 해시와 무발화 unexpectedText를 별도 출력한다. 세부 spec은 기존 평가 guide를 따른다. 위 역방향 매핑을 그대로 적용하며 CMake·제품 경로는 변경하지 않는다.

- 재시도 비교 후보는 SttContentProbe.NO_FALLBACK_ID(`greedy-no-fallback-v1`)다. 기기 테스트가 해당 모드에서만 decode의 noFallback을 켜고 Debug JNI가 temperature_inc=0을 지정한다. 기본 호출은 false로 기존 설정을 유지한다. native는 이 후보와 Beam/힌트의 동시 적용을 거부한다. 동일 평가 소스의 역방향 매핑을 적용하며 제품 transcribe는 바꾸지 않는다.

## STT 기준 구간 오류 분류

- debug/.../speech/SttErrorClassifier.kt의 classify는 고정 Reference/Span과 nullable 전사를 받아 상태·최소 비용·고정 Field별 EditCounts만 반환한다. prepare는 기존 SttContentProbe.normalized를 재사용하고 정답 개수·길이·정규화 위치·겹침을 검증한다. 입력 문자열을 Result에 보관하지 않는다.
- align/mergeCounts는 UTF-16 문자 비용과 구간별 편집 집계를 두 행으로 유지한다. 최적 경로의 집계가 다르거나 삽입 경계의 구간이 다르면 모호함을 전파하며 결과 집계를 비운다. 여러 명시 정답 중 최소 비용만 비교한다. 시간·역·인원을 의미 해석하지 않는다.
- test/.../speech/SttErrorClassifierTest.kt는 고정 합성 사례로 명시 숫자 대안·오인식 표기·구간별 편집·모호함 전파·상한·원문 미보관을 검증한다. 실제 평가기·JNI·제품 호출은 없다.
- 코드 → 문서 역방향 매핑: 위 Debug 함수와 Unit → guide/stt-error-classification.md, 이 코드맵, 엣지맵, verification/verification.md, 루트 README, guide/technical-direction.md. 문서 진입점은 docs/README.md·AGENTS.md에 둔다.

## STT 구간 진단 평가기 연결

- debug/.../speech/SttFieldEvaluation.kt의 referencesFor는 명시 fixed-eight-v1·고정 caseId·입력 종류·정답 대안을 녹음 전에 대조한다. validateProtocol은 실제 비교 방식·녹음 길이·실행 순서를 확인한다. summarize는 SttErrorClassifier의 고정 상태·거리·field별 편집 수를 JSON용 map으로 바꾸고 무발화는 SILENCE_SEPARATE, 분류 입력 상한 밖은 UNAVAILABLE로 분리한다.
- SttErrorClassifier.kt와 해당 Unit은 PR #30 `84b3ff7`에서 그대로 재사용했다. 정규화는 기존 SttContentProbe.normalized이며 Span은 정규화된 정답의 UTF-16 위치다. 정답 구간을 받아 문자 편집을 집계하며 실제 의미를 추출하거나 교정하지 않는다.
- androidTest/.../speech/SttContentProbeDeviceTest.kt는 referenceSet 생략 시 기존 결과를 유지하고 명시 시 fieldErrors를 추가한다. fieldDiagnosticsFromSyntheticText는 별도 sttFieldProbeSmoke 플래그의 JSON 연결 smoke이며 마이크·모델을 호출하지 않는다. test/.../speech/SttFieldEvaluationTest.kt는 고정 구간·spec·상태·원문 미포함을 검증한다.
- 코드 → 문서 역방향 매핑: 위 Debug 함수·Unit·기기 테스트 → guide/stt-field-evaluation.md, guide/stt-content-evaluation.md, 이 코드맵, edges, verification, 루트 README, guide/technical-direction.md. 문서 진입점은 docs/README.md·AGENTS.md다. 제품 계약·JNI는 이번 연결에서 변경하지 않았다.

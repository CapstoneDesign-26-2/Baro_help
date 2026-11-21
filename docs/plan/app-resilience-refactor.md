# 앱 관찰·복구·디버깅 리팩토링 계획

## 0. 이 문서의 성격과 작업 기준

- 작성일: 2026-11-08. 대상 독자: 후속 구현 에이전트. **이 문서 작성 작업은 조사·계획뿐이며 앱 구현 변경이 아니다.**
- 기준 커밋: `5fb23d36e748c8234182f2e58b8f16205dec50cf` (`[Fix] 조회 목록 스크롤 판별과 유한 읽기 재시도 보완`). 이 계획은 해당 커밋 이후의 보완 계획이다. 기존 계획을 구현 완료로 재해석하지 않는다.
- 기준 작업 브랜치: `fix/korail-results-reading(seojin)`. 문서 브랜치: `docs/app-resilience-refactor(seojin)`.
- 구현 착수 전 실제 checkout의 변경·최신 main·팀원 계약 변경을 다시 대조한다. 기존 미커밋 변경을 덮지 않는다. 이 문서의 파일/심볼이 달라지면 대응 관계부터 갱신한다.
- 점검 범위: `android/app/src`의 Kotlin **47개 파일, 6,607줄**(main 24, debug 6, release 1, Unit 13, androidTest 3), manifest·리소스·Android 빌드 구성, 코드맵·edges·verification·엔진 인계 문서. 생성물/Wrapper 바이너리/과거 모델 실험/참고 웹 프로토타입은 제품 코드 전수 점검 범위에서 제외한다. 파일 목록은 부록에 있다.
- 전수 정적 점검이 모든 기기·레이아웃·실제 엔진 동작을 검증했다는 뜻은 아니다. 아래에서 **실기기 관찰 / 소스 확인 / 합성 재현 / 추가 실측 필요**를 구분한다.
- 재실행한 기준 검증: Unit 101개 실패·오류·생략 0, debug/release APK·lintDebug·androidTest APK 빌드 성공. 이번 문서 작업에서 기기 테스트는 재실행하지 않았다. 기존 화면/세션 10개 통과·명시 프로브 1개 생략 기록은 verification의 2026-11-08 기록을 따른다.

## 1. 의도와 확정 요청

사용자가 화면 전환·스크롤·실수로 다른 탭 이동·로그인 중 외부 인증을 수행해도 잠깐의 관찰 실패로 도움 전체가 끝나지 않게 한다. 진행이 보이지 않는 상황에서도 **개발자가 앱을 멈추거나 소스를 고치지 않고 현재 상태와 종료 원인을 확인**할 수 있게 한다.

2026-11-08 사용자 요청으로 이번 계획에 포함하는 요구:

1. 화면 읽기 재시도·대기·이탈/복귀·스크롤 후 재검증을 코드 전체 관점에서 재설계한다.
2. debug 앱의 안내문 옆에 실제 재시도 번호/상한·현재 처리 단계를 표시한다. 예: `재시도 중 1/5`.
3. debug에서는 화면/상태가 바뀌거나 실패 카드를 닫아도 나중에 볼 수 있도록 진단 로그를 계속 파일에 기록한다.
4. 디버깅·UI/UX의 기본 요건 누락을 근거와 수용기준으로 정리한다.
5. 다른 에이전트가 구현한다. 이 문서만으로 범위·순서·검증·금지사항을 이해할 수 있어야 한다.

### 유지할 제품 계약

- 자연어→조건은 AI 엔진, 화면별 정상 실행은 앱 규칙 소유다. 팀원 엔진 내부 구현과 입출력 계약을 임의로 바꾸지 않는다.
- 안내 모드에서는 사용자가 조작한다. 자동 수행은 정상 흐름에서 앱이 선택·조작하며 매 단계 후보 선택을 요구하지 않는다.
- 편도·직통·일반 좌석·어른/경로 지정석, 승인된 기본값, 원래 시간 조건 보존, 조건을 만족하는 가장 이른 출발편 선택을 유지한다.
- 종료는 이번 요청의 **예약 완료 팝업**이다. 결제·장바구니 버튼을 누르지 않는다. ‘바로 예매’로 좌석 조건 대조를 생략하지 않는다.
- 사용자 삭제 요청이 있었던 최종 확인 화면의 ‘승객 수 변경’·‘세부 조건 보기’ 버튼이나 장황한 개발 설명을 다시 넣지 않는다. 진단은 debug 영역에 분리한다.
- 전체 미지 화면 자동 복구, 임의 뒤로 가기/다른 앱 클릭, 계정·비밀번호 입력, 프로세스 재시작 후 예약 자동 재실행은 이번 구현에 넣지 않는다.

## 2. 읽을 문서와 소유권

원본: [코드맵](../projects/baro-help/code/baro-help.code.md), [edges](../projects/baro-help/code/baro-help.edges.md), [verification](../projects/baro-help/verification/verification.md), [AI 계약](../projects/baro-help/guide/ai-integration.md), [OCR·음성 계약](../projects/baro-help/guide/ocr-speech-integration.md), [엔진 인계](../projects/baro-help/guide/engine-handoff.md), [라이브 데모](archive/korail-live-demo.md), [실기기 관찰](../projects/baro-help/reference/korail-flow-observation.md).

### edges에서 인용한 기준선

| 대상 | A표 소유권·규칙 인용 | B표 함께 확인할 항목 | C표 충돌 주의 인용 |
|---|---|---|---|
| 세션 | “도움 세션 상태·전이 … 유일한 소유자다. UI·서비스·오버레이는 명령만 전달하고 상태를 표시한다.” | “세션 상태 추가·전이” | “현재 minSdk 23은 시작 화면 구성의 설치 하한” |
| 화면 | “원본은 외부 화면, 복사본은 AccessibilityScreenGateway” | “접근성 읽기 방식” | “접근성 이벤트 없음은 화면 불변이 아니다.” |
| 단계 | “화면 단계·완료 결정 … HelpFlowRules” | “코레일톡 라벨·checked·호차/좌석·예약 안내” | “performAction의 참 반환은 OS 전달이지 작업 완료가 아니다.” |
| OCR | “엔진은 입력을 recycle하거나 반환 뒤 접근하지 않는다.” | “캡처/화면 좌표·스크롤” | “OCR 좌표 실행 전 지문을 비교” |
| 로그인 | “앱이 자격 증명을 입력하지 않는다. WaitingForUser로 화면을 가리지 않고 대기하며 B에서 중단한다.” | “세션 상태 추가·전이” | “실제 담당 엔진과 최종 전체 흐름 검증은 후속” |
| 음성 | “음성 출력 호출 … 앱의 호출 코루틴” | “마이크/TTS 소비부” | “실제 음성·OCR·모델 품질의 성공이 아니다.” |
| debug | “대체 엔진·테스트 화면 … debug source set … release에 포함하지 않는다.” | “새 해석·OCR·TTS 계약” | “대체 해석은 지정한 응답/응답표만 반환” |

신규 **진단 이벤트·진단 스냅샷·로그 파일**은 현재 edges에 별도 소유권이 없다(엣지 미기재 — 구현 시 추가). 소유자는 우리 앱이며 외부 화면 내용의 복사본으로 만들지 않는다. 세션이 진행 상태를 소유하고, writer는 기록만, UI는 표시만 한다. 기존 ‘화면 원문을 저장하지 않음’ 원칙과 충돌하지 않도록 허용 필드 목록으로 기록한다.

## 3. 관찰 사실과 검증 한계

- 실기기: 조회 결과를 스크롤하면 ‘출발 빠른 순’·‘가는날’이 보이지 않아 미분류로 종료됐다. `5fb23d3`에 헤더 없는 동일 조회 창 판별을 보완했지만 충분한 안정화·전체 스크롤 검증은 아직 아니다.
- 실기기/디버거: 화면 전환의 미분류 대기가 시작된 뒤 **첫 OCR 호출도 이미 `withTimeoutOrNull(remaining)` 안에서 실행**되는 스택을 확인했다. OCR 직전 정지로 복구 제한 시간이 소모되어 테스트 자체가 종료와 충돌했다. 모든 실패의 원인이 이것 하나라고 단정하지 않는다.
- 진단: 실패 카드를 닫으면 `Idle`로 바뀌고 당시 종료 원인을 보관·기록하지 않아 사후 확인이 어려웠다. frameId는 성공 캡처 횟수이며 실제 OCR 호출 횟수가 아니다.
- 최소 인계 실험: 사용자가 선택한 열차의 메타데이터를 디버거로 규칙에 1회 전달한 뒤 실제 ‘좌석 화면 열기’ 안내가 나왔다. 사용자 직접 좌석 선택 후 로그인 시 `WaitingForUser`, `bookingRequested=true`, `loginSeen=true`를 확인했다. 사용자는 로그인 후 예약 완료 화면 도달을 보고했다.
- 위 결과는 **수동 열차 인계·사용자 조작을 포함한 특정 경로**다. 실제 OCR/AI/STT/TTS 통합, 전체 자동 모드, 회원가입·간편 인증 외부 앱 왕복 성공으로 기록하지 않는다. 새 테스트 예약의 취소 여부도 확인되지 않았으므로 취소 완료라고 적지 않는다.
- 이번 계획 작성 중 임시 JVM 조사 코드는 임시 디렉터리에서만 실행하고 삭제했다. 앱 코드나 기기 예약 상태는 바꾸지 않았다.

## 4. 발견 목록

표의 ‘소스’는 해당 동작/누락이 코드에서 확인됐다는 뜻이다. ‘위험’은 미확인 실제 실패를 확정 버그로 단정하지 말고 재현 테스트를 먼저 추가한다. 경로의 Kotlin 파일은 부록에서 찾는다.

| ID | 우선 | 근거·현재 문제 | 변경 목표 / 검증 연결 |
|---|---|---|---|
| F01 | P0 | 소스·관찰: `HelpSessionController.fail/reset/clearRequest`에 단계/종료 기록이 없고 `BaroScreen`·`BaroKorail`은 노드 수/분류 요약뿐이다. | 종료를 UI 확인과 독립해 보존. 세션·단계·시도별 지속 이벤트. T01–T04 |
| F02 | P0 | 소스: `HelpSessionState`에 읽기 단계·재시도·경과 시간이 없고 `Thinking(mode)`은 값이 같으면 StateFlow 갱신도 없다. | 동일 세션 진단 스냅샷을 debug HUD와 로그가 공유. T02/T05 |
| F03 | P0 | 소스·스택: `assist`의 단일 `unrecognizedUntil`과 `progressTimeoutMillis`를 전환/미분류/OCR에 공유. 첫 OCR이 이전 실패의 남은 시간으로 잘린다. 2회×1초면 약 2초 후 종료 가능하다. | 단계별 복구 예산·중단 조건 분리. 일시 장애는 복구 대기 후 사용자 선택으로 이동. T06–T09 |
| F04 | P0 | 소스: `Unsupported`, `guide.refreshVisual=false`, `validTarget` 실패, `act`의 일부 이탈은 공통 복구를 거치지 않고 바로 실패한다. | 지원 불가·일시 관찰 실패·사용자 이탈·조작 결과 불명을 구분. 모든 경로에 명시적 이유 코드. T06/T10 |
| F05 | P1 | 소스: `awaitTarget`은 어떤 허용 패키지 관찰이든 받으며 `targetPackage`는 주로 테스트 화면 분기용이다. null은 own UI/로딩/외부 앱/서비스 문제를 구분하지 않는다. | 대상 앱 고정과 관찰 불가 사유. 자사 패널을 띄워 생긴 공백을 이탈로 오인하지 않음. T10/T11 |
| F06 | P1 | 소스: GUIDE 이탈은 최대 60초 대기하지만 AUTOMATE의 `SCREEN_CHANGED + null`/실행 후 null은 즉시 종료할 수 있다. | 조작 모드와 무관한 이탈/복귀 대기. 보낸 조작은 재전송하지 않음. T10/T12 |
| F07 | P1 | 소스·관찰: `WaitingForUser`는 오버레이 카드가 null이고 일회성 Toast뿐이다. 일반적인 ‘기다림’도 원인·다음 행동이 불명확하다. | 로그인/외부 인증 대기를 작은 지속 표시로 설명하고 중단 가능. T13/T18 |
| F08 | P1 | 소스: 로그인 판별은 ‘로그인+비밀번호’, 복귀 기대는 예약 완료/좌석 수 화면뿐이다. `first` 대기는 다른 복귀 화면을 재판정하지 않아 무기한 정체할 수 있다. | 사용자 인증 대기 유지와 알려진 복귀 화면 재분류. 미확인 화면에서는 설명·정지 선택. 회원가입/간편 로그인 실측. T13/T14 |
| F09 | P0 | **합성 재현**: `results`는 제안할 때 `pages++`; 같은 매진 관찰을 21회 평가만 해도 실제 스크롤 0회인데 `Reconfirm`이 된다. `train/seatMapOpened/bookingPrepared/checkedCars/scan sets`도 제안·관찰·실행 의미가 섞인다. | 평가 반복 멱등성, 실제 관찰 진척에만 탐색 횟수/단계 커밋. T15/T16 |
| F10 | P0 | 소스: `rules.nextStep`가 상태를 바꾼 후 세션이 최신 버전을 검사한다. 버린 제안의 내부 상태 변경은 되돌리지 않는다. | 오래된 평가가 진행 맥락을 바꾸지 않도록 평가/커밋 경계 분리. T15 |
| F11 | P1 | 소스: `resultsContext`는 조건·windowId만 보관하고 수정 버튼·스크롤 목록으로 하단 결과를 추정한다. 창 ID 재사용/재조회/다른 같은 창 시트를 완전히 식별하는 증거는 아니다. | 조회 세대와 명시적 화면 종류, 재등장 헤더/조건 변경 시 무효화. T11/T17 |
| F12 | P1 | 소스: 버전이 한 번 바뀌면 곧바로 판정한다. `perform`의 500ms delay는 정지 검증이 아니다. 움직이는 픽셀/OCR 한 프레임에 의존한다. | 안정화 관찰 후 읽기/강조/실행. 움직임과 stale 판정을 종료 대신 새 읽기로 연결. T17 |
| F13 | P0 | 소스·위험: 마지막 잘린 카드 번호만 이어 확인한다. 큰 수동 스크롤로 전체 카드를 건너뛰거나 위쪽 헤더가 잘리면 ‘가장 이른 편’의 탐색 연속성이 부족하다. | 마지막 확인 카드·범위 겹침·스크롤 방향으로 공백 검출. 증거 없으면 뒤 후보 선택 금지. T17/T19 |
| F14 | P0 | **합성 재현**: `KorailCandidates.page`의 `together`는 같은 y행의 객실을 합친다. 일반실 운임을 제거하고 같은 행에 ‘특실 120,000원’을 넣어도 STANDARD 후보 1개가 나온다. | 객실 라벨–해당 판매 상태/가격 연결을 영역별로 제한. 다른 객실 가격으로 보충 금지. T19 |
| F15 | P1 | 소스: `capture.onFailure(errorCode)`는 null로 소실된다. stale/창 변경/보안 거부/캡처 시간 초과·빈 OCR이 일부 같은 base 반환으로 합쳐진다. | 내부 타입으로 원인 보존·허용된 재시도만 수행·단계별 계측. T04/T20 |
| F16 | P1 | 소스·위험: `capturedAt`·캐시는 공유 필드이고 captureMutex는 캡처만 직렬화한다. 취소/중복 요청·회전·늦은 콜백의 프레임 소유권 실측이 부족하다. | 프레임별 시각/기하/조회 세대 소유권, 안전한 취소와 정확히 한 번 해제. T20 |
| F17 | P1 | 소스: `maxSteps`는 실제 실행뿐 아니라 버전 노이즈·재시도 iteration까지 센다. 진척 없이 예산이 소모될 수 있다. | 성공 단계/읽기 시도/무진척 시간을 분리해 각각 제한. T08/T15 |
| F18 | P1 | 소스: 네 엔진 소비 경계에 비취소 예외 처리·준비 상태가 없고 Application/Main scope에서 호출한다. 실제 엔진이 예외를 던지거나 초기화를 막으면 후속 상태 전이가 보장되지 않는다. | 계약 정상 실패와 예외를 분리 기록, 취소는 보존, Main 비차단 전달 조건·실측. T21 |
| F19 | P1 | 소스: STT/해석 오류는 질문 중에도 전체 Failed로 가며 UI 확인 후 조건·입력이 지워진다. TTS 실패는 일회성 Toast뿐이다. | 복구 가능한 입력 오류는 원래 질문/조건을 보존하고 글 입력·재시도 제공. 진단 기록은 남김. T22 |
| F20 | P1 | 소스: `PanelContent.ChooseMode`는 targetPackage가 null이면 debug 자체 테스트 화면을 연다. 일시적으로 대상 관찰을 못한 경우와 사용자가 개발 화면을 선택한 경우가 섞인다. | 테스트 화면 진입을 명시적 dev 명령으로 한정. 외부 앱 도움에서 자동 전환 금지. T11/T23 |
| F21 | P1 | 소스: OverlayController.keepCard는 Thinking 동안 직전 카드 제목을 유지한다. 실제 상태/중단/재시도와 표시가 어긋날 수 있다. | 카드 위치 안정성과 상태 신선도를 분리. 제목/대기 사유/HUD는 매번 갱신. T05/T18 |
| F22 | P1 | 소스·위험: OverlayCard는 높이 제한/스크롤이 없고 top/bottom 반쪽 기준으로만 배치한다. 큰 글자/가로/IME에서 버튼·강조 가림을 확인하지 않았다. | 실제 카드·대상·안전 영역 교차 검증, 중단 버튼 항상 접근 가능. T18/T24 |
| F23 | P2 | 소스·위험: B의 지원 여부는 녹색 점에 의존한다. 커스텀 View/클릭 TextView의 역할·상태 설명, 오버레이 제목·체크리스트 상태의 접근성 전달이 부족하다. | TalkBack 버튼 역할·지원/대기 상태·변경 알림, 대비/확대/포커스 수동 검증. T24 |
| F24 | P1 | 소스: TestTripReplies는 입력과 무관하게 구간·내일을 채워 날짜 질문을 가린다. 표현표 외 응답은 unresolved로 쌓이며 개발 화면은 조회까지만 있다. | 대체 엔진임을 debug에서 명시하고 날짜 누락/질문·후속 상태 fixture를 재현 가능하게 준비. 실제 모델 파서 작성 금지. T23 |
| F25 | P1 | 소스: `reset` 이후 마지막 실패/중단 설명이 사라지고 프로세스 재시작 시 맥락은 없다. 서비스 해제도 즉시 Failed다. | 진단은 별도 보존, 전제 상실은 안내·명시 재확인. 재시작 후 예약 자동 재실행 금지. T01/T12/T25 |
| F26 | P1 | 소스·위험: 노드마다 Main에서 refresh IPC, 500ms 주기, MAX_NODES=500에서 잘림 표시 없음. 긴 순회가 중단 반응을 막거나 부분 트리를 완전 화면으로 오인할 수 있다. | 소요 시간/잘림 계측, 완전성 표시와 조작 제한. Main 응답성 먼저 측정하고 최소 변경. T20/T26 |
| F27 | P1 | 소스: 테스트는 합성 화면·대체 엔진 중심이며 지속 로그/HUD/15초 전환/간편 인증 왕복/스크롤 안정화의 통합 검증이 없다. | 아래 행렬을 단계별로 추가. 짧은 테스트 시간만 맞춰 제품 제한을 결정하지 않음. T01–T26 |
| F28 | P2 | 문서: 라이브 데모 일부에 AssistantEngine·예매 이후 미확인 등 과거 표현이 남아 있고 verification 일반 manifest 기준은 마이크 권한 없음으로 적혀 있다. | 역사 기록은 보존하되 현재 계약/검증 표는 최신 구현과 구분해 갱신. T27 |

### 합성 재현을 영구 회귀 테스트로 옮길 절차

- F09: `KorailResultsReadingTest`의 primed 조건·상단 매진 OCR·동일 version 관찰을 사용한다. 어떤 `perform`도 실행하지 않고 `nextStep`만 21회 호출한다. 현재는 마지막이 Reconfirm이다. 수정 후에는 동일한 ‘다음 열차 확인’ 제안이고 실제 진행/탐색 횟수는 증가하지 않아야 한다. 프레임 버전만 바꾸고 내용이 같은 경우도 확인한다.
- F14: `KorailCandidatesTest.row`의 완전 카드에서 일반실 운임 노드를 제거한다. 일반실 라벨 `(700,90)-(790,110)`과 같은 y행에 특실 운임 `(900,90)-(990,110)`을 추가한다. 조건은 STANDARD다. 현재 후보 1개다. 수정 후에는 일반실 판매 상태 미확정으로 선택하지 않아야 한다. 일반실 매진/특실 가능, 그 반대, 객실 세로 배치/가로 배치를 모두 확인한다.
- 둘 다 실제 ML Kit 출력 재현이라고 적지 않는다. 제품 소비부에 들어올 수 있는 합성 입력에 대한 논리 결함 재현이다.

## 5. 구현 원칙과 최소 구조

새 플랫폼을 만들지 않는다. 기존 SessionController / 규칙 / ScreenGateway / 두 UI / 빌드별 팩토리를 유지한다. 거대한 범용 FSM 프레임워크, Repository·UseCase 계층, 반사 기반 운영 테스트, 불특정 외부 앱 조작기는 추가하지 않는다.

필요한 명시 경계는 다음 정도로 제한한다. 명칭은 구현 에이전트가 기존 패턴과 맞춰 정하되 의미를 유지한다.

1. **관찰 결과**: Ready, Transition/Partial, OwnUi, ExternalApp, ServiceUnavailable, CaptureFailure/Stale 등을 구분. 원문 노드는 허용 앱에서만 수집한다. ‘외부 앱’ 사유를 알기 위해 해당 앱 트리를 읽지 않는다.
2. **복구 종류**: 화면 안정화, OCR 재시도, 원래 화면 복귀 대기, 사용자 인증 대기, 결과 확인 필요, 전제 상실, 지원 불가를 구분한다.
3. **진행 맥락**: 요청 revision·조회 generation·단계/후보·검증한 열차/좌석·미확인 실행 이력을 세션 범위로 관리한다. UI와 writer는 이를 수정하지 않는다.
4. **진단 스냅샷/이벤트**: 세션이 소유한 값으로 HUD/로그를 만든다. 로그와 HUD가 별도 카운터·별도 타이머를 계산하지 않는다.
5. **평가→커밋**: 화면 분류/제안 계산은 반복해도 상태가 변하지 않게 하고, 검증한 관찰·실행 전달/후속 관찰에 따라 진행을 확정한다. 후보를 발견한 것과 클릭 완료, 예매를 제안한 것과 실제 예약 결과를 구분한다.

별도 정책 헬퍼/진단 writer는 실제 책임을 분리하는 최소 파일로 둔다. 단일 구현마다 팩토리·어댑터·인터페이스를 증식하지 않는다. debug 파일 writer와 release 미기록 구현처럼 실제 빌드 경계가 있는 경우에만 적절한 주입 경계를 둔다.

## 6. 지속 진단 로그: 첫 구현 단계

### 6.1 로그 계약

- debug에서는 기본 켬. 외부 터미널의 logcat 저장 명령 없이 앱이 직접 기록한다. UI 확인/화면 전환/새 세션/프로세스 재시작으로 이미 기록한 로그를 지우지 않는다.
- 위치 제안: 앱 내부 `files/diagnostics/`의 JSONL. 각 행은 독립 JSON이고 schemaVersion을 둔다. cacheDir·외부 저장소·공용 Downloads를 기본 위치로 사용하지 않는다.
- 최소 이벤트: process.start, service.bind/unbind, session.start, request.confirmed(원문 제외), state.changed, observation.changed/unavailable, rule.evaluated, read.attempt.started/finished, capture.requested/succeeded/failed, ocr.started/finished, retry.scheduled/started/exhausted, wait.enter/reminder/resume, action.proposed/sent/observed/uncertain, session.completed/stopped/failed, diagnostic.io_failure/drop_summary.
- 판단/조작/종료 이벤트는 발생 지점에서 기록한다. StateFlow collector만 구독하면 빠른 전이가 conflation으로 사라질 수 있다. 특히 `Thinking(mode)` 반복과 동일 오류 재시도를 중복 제거하면 안 된다.
- 전체 이벤트 순서를 위한 processRunId, sessionId, stepId, attemptId, 단조 증가 seq. 세션을 시작하지 않은 서비스 이벤트에는 sessionId=null을 허용한다. 요청 수정은 requestRevision으로 연결한다.
- 벽시계 ISO 시각(기기 시각)과 process 기준 monotonic elapsed를 함께 남긴다. 기준 빌드 commit/버전/OS/API·engineKind(REAL/FAKE/NOT_AVAILABLE)·사용 정책값을 시작 이벤트에 기록한다. 개인 기기 식별번호·사용자 계정은 기록하지 않는다.
- 관찰은 version, windowId, 안전한 화면 kind, 수집/노드 수·잘림 여부, 안정 여부, geometry 변경 여부, frameId, 캡처/추론/파싱/실행 확인 소요 시간과 원인 코드로 표현한다.
- frameId/성공 캡처 수를 OCR 호출 횟수라고 부르지 않는다. 캡처 요청·성공·실제 engine.recognize 시작·완료를 따로 센다.

허용된 형태의 예시(제품 자료형 확정이 아니라 로그 의미 예시):

```json
{"schemaVersion":1,"processRunId":"p-demo","seq":42,"sessionId":"s-demo","requestRevision":1,"stepId":"results.read","attemptId":"a-2","event":"retry.started","phase":"CAPTURE","retryIndex":1,"retryLimit":5,"observationVersion":34,"windowId":7,"frameId":null,"engineKind":"FAKE","source":"LIVE","reasonCode":"OCR_EMPTY","elapsedMs":2400}
```

### 6.2 수집하지 않을 것

접근성/OCR 원문, 화면 이미지, 사용자 글/음성/STT 확정문, 프롬프트/모델 응답 전문, 역명·여행 일정·좌석·예약번호·전화번호·로그인 계정/인증 정보, 다른 앱의 내용/설치 앱 목록을 기본 진단에 저장하지 않는다. `state.toString()`, `HelpStep.description`, `Failure.detail`, 예외 message/전체 stack 객체를 그대로 기록하면 동적 원문이 섞일 수 있으므로 금지한다. 고정 stepId/이유 enum·예외 클래스명·허용된 내부 호출 지점으로 대체한다. 알려진 대상 패키지 구분은 TARGET/OWN/EXTERNAL 등으로 표현한다.

이 요청은 **디버그 메타데이터의 지속 기록 승인**이다. 화면 원문을 무제한 저장하라는 승인으로 해석하지 않는다. 외부 전송은 추가하지 않는다.

### 6.3 수명·용량·장애

- 초기 제안값: 파일당 1MiB, 전체 10MiB, 최대 7일. 저장 위치/상한/정리 시점을 한 설정으로 명시하고, 오래된 닫힌 파일부터 정리한다. 이는 구현 초깃값 제안이며 승인된 제품 보존 정책은 아니다.
- 단일 순서 writer·bounded queue·백그라운드 I/O. 매 500ms 동일 관찰을 모두 쓰기보다는 변경 이벤트와 약 10초 간격 heartbeat/요약으로 양을 제한한다. 중요한 시도/실패/종료는 단순 텍스트 중복 필터로 없애지 않는다.
- 정상 종료/실패/중단은 writer flush 완료를 확인할 수 있게 한다. 임의 kill/전원 차단 직전의 미완료 버퍼까지 보장한다고 쓰지 않는다. 목표 유실 구간·flush 주기를 문서화하고 테스트한다.
- 저장 공간 부족·권한/I/O 실패·queue 포화가 UI/Main을 막거나 예약 로직을 실행시키지 않아야 한다. debug HUD에 ‘로그 기록 실패’를 표시하고 logcat에는 원문 없는 고정 코드만 남긴다. 반복 실패 무한 로그 루프 금지.
- testtarget 별도 프로세스/기기 테스트 프로세스가 같은 파일에 섞어 쓰지 않게 프로세스 파일을 분리하거나 writer 소유 프로세스를 제한한다. 모든 프로세스 파일을 합친 용량 상한을 적용한다.
- 화면의 결과를 확인해 Idle이 되어도 마지막 종료 메타데이터와 파일은 남는다. 앱 재시작 후 이전 미완료 세션을 ‘중단된 세션’으로 추적하되 조작을 자동 재개하지 않는다.
- 최초 확인 경로는 문서화한 `adb exec-out run-as com.barohelp.app ...`로 충분하다. 로그 뷰어/공유 서버/새 파일 선택 UI는 이번 필수 범위가 아니다. 사용자용 새 기능으로 확대하지 않는다.

## 7. debug 현재 상태 표시

- **debug 빌드의 앱 패널과 오버레이 모두** 같은 진단 스냅샷을 표시한다. source set/빌드별 주입으로 release에서는 숨긴 정도가 아니라 writer·debug UI 구현이 포함되지 않는지 검증한다. 현재 Gradle에 명시하지 않은 BuildConfig 생성 여부를 가정하지 않는다.
- 안내 제목 옆/바로 아래 한두 줄의 작은 영역을 사용한다. 위치가 시도마다 바뀌거나 중단 버튼을 밀어내지 않는다.
- 예: `화면 재시도 1/5 · OCR 대기 · 2.4초`, `화면 안정화 중 · 6.0/15초`, `직접 로그인 대기 · 42초`, `원래 화면 복귀 대기`, `동작 전달 완료 · 결과 확인 중`.
- 아래 초기 정책에서는 retryIndex=0이 최초 시도, 1..5가 **추가 재시도 5회**다. ‘1/5’가 전체 5회인지 추가 5회인지 화면/코드/로그/문서를 일치시킨다. 구현에서 전체 5회로 결정하면 관련 명칭·검증을 함께 바꾸고 결정 근거를 적는다. 표시 숫자를 고정 5로 쓰지 않는다.
- CAPTURE/ENGINE/PARSE/WAIT와 실제 engine 호출 수를 구분한다. delay 중/화면 기다림을 OCR 호출 성공으로 표시하지 않는다. 개발자만 볼 부가 정보로 sessionId 짧은 값, stepId, observationVersion/frameId, engineKind, source(LIVE/FAKE/MANUAL_TEST_HANDOFF), 마지막 원인 코드를 제공할 수 있다.
- retry 숫자/경과 시간은 진단에서만 갱신한다. 그것이 HelpSessionState의 의미상 새 화면으로 오인되어 예산을 초기화하거나 TTS를 반복 발화하거나 캡처를 무효화하면 안 된다.
- OverlayController.keepCard가 직전 제목을 유지하더라도 현재 단계/이유/HUD는 새 상태를 반영해야 한다. ‘화면을 기다리고 있어요’가 실제 OCR/처리 상태로 잘못 남는 현상을 막는다.
- release에도 사용자에게 필요한 ‘로그인 중/복귀 대기/다시 읽는 중’ 설명은 남긴다. 개발 카운터·오류 코드·파일 경로는 제거한다. 녹색 B 점만으로 성공/준비 여부를 표현하지 않는다.
- 오류 결과에도 마지막 단계와 다음 행동을 짧게 보여준다. 메타데이터 보존은 UI 확인 버튼 동작과 독립한다.

## 8. 재시도·대기·복귀 정책

### 8.1 이유별 처리표

| 상황 | 원하는 동작 | 자동 조작 |
|---|---|---|
| 전환/로딩/부분 관찰 | 안정화를 기다리고 새 관찰을 읽는다. 이전 타깃 강조를 거둔다. | 금지 |
| 일시 캡처/OCR 실패·빈 결과·stale | 해당 읽기 단계의 예산 안에서 새 캡처로 재시도한다. | 금지 |
| 재시도/안정화 예산 소진 | 원인을 알리고 ‘다시 확인/계속 기다림’ 또는 ‘종료’를 선택할 수 있는 복구 대기로 간다. 기본값으로 전체 Failed 처리하지 않는다. | 금지 |
| 같은 앱 다른 탭/다른 앱 | 요청·확인 조건·pending action을 유지하고 원래 화면 복귀를 안내한다. | 임의 탭/뒤로 가기 금지 |
| 사용자 로그인/회원가입/외부 인증 | 작은 지속 대기 표시, 중단 가능. 필요한 외부 UI는 사용자가 처리한다. | 로그인·자격 증명 입력 금지 |
| 사용자 복귀 | 허용 대상·안정된 화면·현재 조건·진행 맥락을 대조한다. 자동 모드는 낯선 이탈 후 명시적 계속 확인을 거친다. | 검증 전 금지 |
| 엔진 NOT_AVAILABLE·지원 OS 불가·보안 캡처 거부 | 반복해도 해결되지 않는 사유를 분명히 알린다. 잘못된 임시 성공/보안 우회를 만들지 않는다. | 금지 |
| 조건 자체 지원 밖/날짜 경과 | 조건 재확인. 임의 기본값·다른 좌석/열차로 변경하지 않는다. | 금지 |
| 이미 전달한 조작의 결과 불명 | 같은 actionAttempt를 결과 확인 대기로 유지한다. 늦은 결과도 검증 가능하되 새 조작을 보내지 않는다. | **재클릭 금지** |
| 접근성 서비스/권한 상실 | 조작 중단·전제 복구 안내. 재연결 후 기존 실행을 무조건 재개하지 않는다. | 금지 |
| 사용자 중단 | 모든 읽기/음성/예약 관련 대기를 취소하고 늦은 결과를 폐기한다. | 금지 |

### 8.2 초기 구현 정책값 제안

아래 수치는 사용자가 확정한 제품 기준이 아니다. 재현 실험을 시작할 구성 초깃값이며 구현 에이전트는 근거/측정값을 기록해 조정할 수 있다. 숫자만 기존 필드에 대입하고 끝내면 수용하지 않는다.

| 구분 | 제안값/규칙 | 분리해야 할 이유 |
|---|---|---|
| 화면 안정화 | 500ms 관찰, 최소 2개 안정 샘플/총 500ms 이상, 연속 불안정 최대 15초 | 애니메이션/스크롤에 1초×2회만 주지 않음. 시계/광고의 무관한 픽셀 변화로 무한 대기하지 않도록 대상 영역/의미 변화 기준을 정의 |
| OCR 읽기 복구 | 최초 1회 + 추가 최대 5회, 추가 시도 간 2초, 복구 episode 최대 90초 | CAPTURE+ENGINE의 실제 비용을 포함. 전환 대기가 이 단계 첫 호출 예산을 소비하지 않게 함 |
| 기존 캡처/엔진 한 호출 | 캡처 3초·engine 10초를 출발점으로 실측 | episode와 한 호출의 timeout을 구분. 팀원 엔진 로딩과 취소 실측 반영 |
| OCR 좌표 유효 기간 | 기존 5초와 창/픽셀 재검증 유지, 무작정 늘리지 않음 | UX 대기를 늘린다고 오래된 좌표 실행을 허용하면 안 됨. 느린 실제 엔진이면 후속 새 캡처 대조 설계를 따로 검증 |
| 잘못된 탭/앱 | 첫 안내 약 10초 이내, 반복 알림은 최소 30초 간격. 사용자가 종료할 때까지 수동 복귀 대기 가능 | 사용자 조작 시간을 기계적 읽기 재시도 횟수로 소모하지 않음 |
| 로그인/외부 인증 | 자동 종료 제한 없이 수동 대기, 약 30초 후 상태 알림. 반복 발화 제한 | 가입/인증은 분 단위가 될 수 있음. 대기 동안 조작 0회 |
| 이미 보낸 동작 확인 | 15초 관찰 후 미확인 상태로 전환. 같은 조작을 보내지 않고 사용자가 재확인 가능 | 전송 성공과 업무 성공 분리. 예매 중복 방지 |

- 예산 키는 session/requestRevision/의미상 stage/recoveryEpisode로 정한다. 단순 observationVersion·HUD tick·같은 화면 재평가로 초기화하지 않는다.
- 로딩을 벗어나 정상 OCR 필요 화면을 확인하면 로딩 episode를 끝내고 OCR 첫 시도 예산을 시작한다. 오래된 미분류 사유를 새 OCR timeout 사유로 재사용하지 않는다.
- 같은 OCR 오류/빈 결과가 반복될 때는 동일 episode다. ‘다시 확인’을 명시적으로 누르면 새 episodeId를 부여하지만 pending 예약 actionAttempt는 유지한다.
- budget이 횟수보다 먼저 끝나면 HUD/로그에 어떤 제한이 끝났는지 표시한다. 초기값 예시는 최악의 캡처+인식 호출 비용과 양립하는지 가상 시계로 확인한다.
- targetWait, action progress, 안정화, OCR, 사용자 인증 시간을 분리한다. 횟수/시간/읽기 횟수/성공 단계를 각각 계측한다.
- UNKNOWN에서 기다린다고 임의의 화면 버튼을 누르지 않는다. 알려진 잘못된 탭은 사용자 복귀 안내만 한다. 새 미지 화면의 자동 복구는 별도 범위 결정이 필요하다.

## 9. 규칙 평가와 실제 진행의 분리

대상: `KorailFlowRules`, `HelpFlowRules`, `HelpSessionController`, debug `TestTargetRules` 및 관련 테스트.

1. `nextStep` 재평가만으로 pages/checkedCars/scan sets/bookingRequested 등을 소비하지 않는다. 동일 관찰·동일 맥락 평가 결과는 멱등이어야 한다.
2. 현재 제안/읽은 후보와 실제 선택된 후보를 구분한다. 후보 정보는 보관할 수 있지만 클릭/좌석 화면 진입 완료로 처리하지 않는다.
3. 앱이 OS에 보낸 조작은 SENT 기록 이후에만 ‘전달됨’으로 표시한다. 실제 성공은 새 관찰의 expected 조건으로 확인한다.
4. GUIDE의 사용자 조작은 앱 SENT가 아니다. 이번 세션의 직전 안내와 기대 화면으로 이어진 **사용자 전환 관찰**로 기록한다.
5. stale 평가가 세션에서 버려질 때 규칙의 진행 맥락은 바뀌지 않는다. 평가 결과/임시 변경과 커밋을 한 경계로 연결하거나 동등한 최소 구조를 구현한다.
6. 예약 직전 상태·예약 시도·새 로그인/예약 완료 증거를 별도로 관리한다. 예매를 제안한 것만으로 과거/다른 예약 팝업을 이번 성공으로 확정하지 않는다.
7. 로그인 취소 후 좌석으로 돌아오면 기존 예약의 불확실성을 보존한다. 자동 재예매 금지. 재확인/사용자 직접 처리로 안내한다.
8. 요청 수정/새 조회/뒤로 돌아가 재선택/다른 열차·호차 선택/다른 창 복귀 때 무효화할 상태를 표로 정한다. 좌석의 key는 열차·일자·호차·좌석 범위이며 같은 좌석 번호만으로 재사용하지 않는다.
9. maxSteps는 실제 의미상 진척의 가드로 재정의한다. 읽기 횟수는 별도 한도, 노이즈는 무진척 시간 한도로 관리한다.

완료 후 기존 ‘한 번 전송·새 관찰 확인·결과 불명 시 중복 조작 안 함’ 안전 조건을 약화시키지 않았는지 review한다.

## 10. 스크롤·후보 대조

- 스크롤 시작/진행을 관찰하면 이전 OCR/강조/후보 좌표를 잠정 무효화한다. 정지한 뒤 새 관찰·캡처를 만들고 같은 화면임을 검증한다.
- 버전 번호만 바뀌는 경우와 접근성 텍스트가 그대로인데 픽셀만 움직이는 경우 모두 시험한다. 기하·회전·창 변경·새로고침도 포함한다.
- 스크롤이 성공했다는 근거는 OS 전달/노드 수 증가만이 아니라 실제 목록 내용/앵커 변화다. 맨 끝에서 그대로인 경우와 캡처 실패를 구분한다.
- 가장 이른 편을 주장하려면 탐색 연속성이 필요하다. 이전 마지막 확인 카드/잘린 카드와 다음 페이지의 겹침을 확인한다. 빠른 수동 fling으로 겹침이 없으면 되돌려 확인하도록 안내하거나 복구 대기에 둔다. 뒤의 편을 그냥 고르지 않는다.
- 카드 단위 구간·시각·객실/판매 상태와 해당 클릭 영역을 연결한다. 한 행의 모든 객실 가격을 통합하지 않는다. 서로 다른 카드·객실의 줄을 보충 데이터로 사용하지 않는다.
- 위/아래 부분 카드, 배지·번호 분리, 시각·역명 결합, 읽기 중 판매 상태 변경, 매진 갱신, 동일 카드 재등장을 확인한다.
- OCR 성공이라도 파싱/판매 상태가 불명확하면 인식 성공과 후보 검증 실패를 구분해 재확인한다. 화면 헤더 구간을 개별 카드 구간으로 대신하지 않는다.
- 선택 직전 최신 화면 지문/기하·실제 번호/구간/시각·객실을 재대조하고, 변경되면 새 읽기로 돌아간다. 오래된 하이라이트를 유지한 채 사용자를 누르게 하지 않는다.
- 새 조회 세대에는 이전 목록의 정렬·중복 카드·탐색 앵커·후보를 폐기한다. 같은 windowId라는 이유로 다른 조회/시트를 인정하지 않는다.

## 11. 로그인·이탈·UI/UX·음성

### 11.1 로그인과 이탈

- 인증은 두 모드 모두 사용자 조작. 대기 상태가 유지된다는 것을 보이되 아이디/비밀번호/인증 버튼과 키보드를 가리지 않는다. 작은 B 상태표시/접기 가능한 최소 대기 표시를 우선한다.
- 로그인 중 B를 눌렀을 때는 새 요청으로 오해하지 않도록 ‘로그인 대기/도움 중단’ 현재 상태를 보여준다. 조건·모드·대기를 초기화하지 않는다.
- 외부 앱 왕복 때 targetPackage·요청 revision·pending actionAttempt를 유지한다. 외부 앱 내용은 읽거나 조작하지 않는다.
- 돌아온 뒤 예약 완료/좌석/조회/로그인/미확인 화면을 구분해 기록한다. `expected` 한 가지가 맞을 때까지 무조건 숨은 채 `first`로 기다리지 않는다.
- 일반 로그인, 간편 로그인, 가입, 인증 취소/뒤로 가기, 같은 앱 다른 탭, 외부 앱 진입, 화면 잠금, 서비스 해제, 프로세스 사망을 각각 검증한다. 관찰하지 않은 외부 경로를 지원 완료라고 기록하지 않는다.
- 예약 완료 팝업은 이번 세션 증거가 있을 때만 완료다. 결제 버튼은 항상 조작 대상에서 제외한다.

### 11.2 기본 UI/UX

- 진행/대기/복구/완료/중단을 한 눈에 구별한다. 사용자가 해야 할 다음 행동을 한 문장으로 표시한다. 같은 ‘더 진행하지 못했어요’ 아래 모든 상황을 끝내지 않는다.
- ‘다시 읽기/기다리기’는 읽기만 재실행한다. 이미 보낸 예매 동작을 재전송하는 버튼으로 연결하지 않는다.
- 모든 대기 상태에서 중단 가능. 중단 동작의 위치를 고정하되 직전 단계 문구를 잘못 유지하지 않는다.
- 패널 닫기/시스템 뒤로 가기/결과 확인의 상태 수명을 통일한다. 사용자가 닫아도 진단은 남고, 예상치 못한 완료 카드가 다른 화면에 재등장하지 않는지 확인한다.
- 입력 중 음성/해석이 실패해도 이미 확인한 조건·원래 질문·작성 중 글을 가능한 범위에서 보존한다. 빈 입력 전송은 비활성 또는 짧은 검증 표시를 제공한다.
- 마이크 권한 거부/영구 거부는 글 입력 경로를 유지하고 필요한 설정 안내를 제공한다. 늦은 권한 결과가 다른 세션에 음성을 시작하지 않아야 한다.
- 지원 밖 승객/조건은 짧고 구체적인 이유를 알려 명시적 변경을 받는다. 과거 사용자 요청으로 삭제한 일반적·장황한 설명을 복원하지 않는다.
- debug 대체 엔진의 고정 구간/내일·가짜 음성/무음·빈 OCR을 실제 지원으로 오해하지 않게 개발 상태 영역에서 표시한다. 날짜 질문·기본값·원본 조건 정책 자체를 바꾸지 않는다.

### 11.3 접근성·기하·엔진 수명

- TalkBack으로 B와 카드 조작이 버튼으로 인식되고, 지원/현재/완료 상태가 색상에만 의존하지 않는지 확인한다. 제목·단계 상태·변경 알림을 적절히 전달하되 1초 HUD 숫자를 계속 읽게 하지 않는다.
- 큰 글자/디스플레이 확대/폰·태블릿/가로·세로/IME에서 카드와 실제 대상이 겹치지 않고 중단 버튼이 화면 밖으로 밀리지 않아야 한다. 단순 화면 반쪽 배치 대신 측정한 카드 영역·대상·인셋으로 결정한다.
- 오버레이가 잘못 누르기를 차단하지 않는 현재 동작을 그대로 사실로 다룬다. 새 차단막으로 외부 앱 입력을 막는 기능은 별도 승인 없이 추가하지 않는다.
- `WindowManager` 창 수명/회전/서비스 해제와 연속 add/remove 중 예외가 Main을 죽이지 않도록 필요한 플랫폼 실패 경계를 테스트한다. 성능 개선을 이유로 안전 검증을 없애지 않는다.
- 엔진의 정상 Failure, CancellationException, 그 외 Exception을 구분한다. 취소는 재던지고 실제 인식/발화 정리가 끝난 뒤 다음 작업을 시작한다. 원문 exception message를 로그로 내보내지 않는다.
- STT 시작은 TTS 중단 완료 뒤, Final/Failed는 한 번 소비, 중단 후 늦은 콜백은 폐기. TTS 실패 때문에 화면 도움을 자동 중단하지 않는다.
- 실제 SDK/모델 초기화·추론의 Main 비차단·메모리·cold/warm latency는 담당 구현과 확인한다. on-device 엔진 내부 설계를 대신 구현하지 않는다.
- MAX_NODES 초과와 부분 트리를 알려 준다. 조작에 필요한 증거가 잘렸다면 완전 화면으로 간주하지 않는다. Main 순회 비용은 계측 후 줄인다.

## 12. OCR 없는 후속 단계 테스트 경계

전 제품의 임의 화면 재개 기능을 먼저 만들지 않는다. 이 실험을 반복하기 위해 제품 코드에 영구 수동 OCR 서버/파일 감시/방송 수신기/반사 스크립트를 넣지 않는다.

필요하면 **debug 전용의 명시적인 ‘수동 선택 인계’ 테스트 경계**를 작은 범위로 만든다. 구현 전 단계 1의 로그가 먼저 있어야 한다.

- 사용자가 실제 열차를 직접 선택하고 한 번 확인한 메타데이터만 인계한다. session/requestRevision과 현재 열차 번호·객실·구간/일정 등 검증 가능한 항목을 대조한다. 화면에서 확인할 수 없는 값은 검증 완료로 꾸미지 않는다.
- 출처는 MANUAL_TEST_HANDOFF로 HUD/로그에 유지하고 정상 OCR 성공률/전체 자동 성공률에 넣지 않는다. 실데이터를 고정값으로 몰래 덮어쓰지 않는다.
- 내부 private 플래그를 임의로 맞춰 ‘예약 시도 완료’로 만들지 않는다. 선택 후보 맥락만 전달하고 후속 좌석/예매/로그인 규칙은 그대로 실행한다.
- live OCR/실제 엔진 연결 시 자동 스킵되지 않는다. release에는 경계와 구현이 없어야 한다.
- 실제 예약 버튼을 자동으로 누르는 기기 테스트는 기본 비활성. 새로운 실제 예약이 생기는 리허설은 조건/범위에 대한 사용자 명시 승인 후에만 한다. 이 요구를 일반 제품의 매 단계 후보 확인 UI로 확대하지 않는다.
- 디버거는 읽기/상태 확인에만 사용하거나 시간 제한 시작 전의 명확한 인계 지점에서 짧게 사용한다. 비동기 timeout 안에서 사용자와 왕복 대기하는 테스트를 반복하지 않는다. 테스트 때문에 제품 시간 검사를 끄는 상시 debug 분기를 넣지 않는다.
- 개발 화면 확장이 필요하면 조회→선택→좌석→로그인 대기→완료의 합성 fixture만 추가한다. 실제 코레일톡 기능/문구를 모두 복제하는 앱은 만들지 않는다. 기존 화면-세션 테스트와 실제 엔진 테스트는 구분한다.

## 13. 작업 조각·반영 순서 (= 커밋 후보)

각 조각은 독립 검증 후 작은 커밋/PR로 진행한다. 실제 커밋 경계는 prepare-commit에서 diff 기준으로 판단하고 사용자 승인 후 실행한다. push는 별도 요청을 따른다. 기존 사용자 요구에 맞춰 브랜치에는 작업 의미와 `(seojin)`을 유지한다. 병렬 구현이 꼭 필요하지 않으면 같은 세션/규칙 파일을 여러 에이전트가 동시에 수정하지 않는다.

| 단계 | 작업/주요 파일 | 선행·완료 기준 |
|---|---|---|
| 0 | baseline 확인, F09/F14와 timeout 전이 재현 테스트 작성 | 기준 101개 통과 기록. 현재 잘못된 결과를 먼저 재현하고 분리 |
| 1 | 진단 이벤트·파일 writer·최근 종료 메타데이터·debug HUD; `AppComponents`, source set factory, 세션/게이트웨이/Overlay/HelpPanel 연결 | F01/F02/F15. 실패를 재현하면 원인·횟수·단계가 파일과 화면에서 일치. release 제외 검증 |
| 2 | 관찰 사유·복구 상태·독립 시간 정책; `ScreenGateway`, `ScreenObservation`, `HelpSessionState`, `HelpFlowRules`, `HelpSessionController` | F03–F06/F17. 단계 전환이 OCR 첫 호출 예산을 빼앗지 않음. 시간 소진 후 설명 있는 대기. 신규 상태의 양 UI when 처리 |
| 3 | 규칙 평가 멱등성·진행 커밋·예약 시도 추적; `KorailFlowRules` 중심 | F09/F10. stale/같은 관찰 21회로 페이지·호차·예약 상태가 바뀌지 않음. 중복 예매 0회 |
| 4 | 스크롤 안정화·탐색 연속성·객실 판매 상태 연결; gateway/candidates/seats | F11–F16. 두 합성 재현 회귀 통과, 픽셀만 움직이는 목록/큰 fling에서 누락 후보를 건너뛰지 않음 |
| 5 | 같은 앱 이탈·외부 인증·로그인 대기 UI/복귀; session/rules/overlay | F07/F08. 일반/간편/가입·취소/외부 앱 복귀 상태를 표로 검증. 미확인 화면은 안전 대기 |
| 6 | 입력 복구·접근성·레이아웃·엔진 실패/취소 경계; UI/voice/service | F18–F23/F25/F26. 글자 확대/TalkBack/권한/취소·서비스 수명 검증 |
| 7 | debug 후속 단계 fixture/명시 인계와 문서 갱신 | F24/F27/F28. 에이전트 수동 메모리 패치 없이 재현, 정상/수동 인계 결과를 구분 |

F14(객실 데이터 잘못 연결)의 회귀 테스트와 수정은 단계 4까지 실제 자동 예약 리허설을 보류하는 차단 조건이다. 로그/HUD부터 넣되 그 자체를 전체 리팩토링 완료로 표시하지 않는다. 단계 2–4는 강한 의존이 있어 분리 PR을 사용한다면 중간 상태를 최종 실기기 APK로 배포하지 않는다.

## 14. 검증 지목과 수용기준

### 14.1 계층별 명령

[verification](../projects/baro-help/verification/verification.md)의 Android 계층을 그대로 따른다.

- [ ] Unit: `./gradlew :app:testDebugUnitTest` 실패 0. 기존 기능 회귀와 아래 새 테스트를 함께 실행한다.
- [ ] Integration/빌드: `./gradlew :app:assembleDebug :app:assembleRelease :app:lintDebug :app:assembleDebugAndroidTest` 성공.
- [ ] Integration/화면-세션: **테스트용 에뮬레이터를 명시**해 `ANDROID_SERIAL=<test-emulator> ./gradlew :app:connectedDebugAndroidTest`. 갤탭의 사용자 앱을 제거/초기화하지 않는다.
- [ ] APK: manifest/DEX/리소스에서 release에 파일 writer·HUD·manual handoff·dev fixture/개발 Activity가 없는지 확인. 신규 외부 저장소/네트워크 권한이 없어야 한다. RECORD_AUDIO는 기존 실제 STT용 권한이며 ‘민감 권한 없음’으로 잘못 검사하지 않는다.
- [ ] App(E2E): 아래 실기기 행렬. 실제 엔진과 합성/수동 인계를 분리 기록한다.
- [ ] 미정의: 실제 엔진 자체 Unit/Integration, 코레일톡 전체 자동 E2E 명령 미정의. 해당 담당/수동 절차와 로그를 구체적으로 남기고 자동 통과로 적지 않는다.

이 환경의 기준 실행은 `android/`에서 JBR JAVA_HOME과 SDK ANDROID_HOME을 지정했다. 사용자별 절대 경로를 제품 Gradle에 커밋하지 않는다. 후속 에이전트는 검증 지침의 로컬 준비를 따른다.

### 14.2 필수 테스트 행렬

| ID | 계층·상황 | 수용기준 |
|---|---|---|
| T01 | Unit+기기: 실패→확인→Idle→새 세션→프로세스 재시작 | 이전 종료 이유 코드/단계/시도 파일이 남음. 새 sessionId, 자동 조작 재개 없음 |
| T02 | Unit: 빠른 상태 전이·동일 Thinking 반복 | 이벤트 seq 누락/중복 의미 오류 없이 실제 attempt와 HUD가 일치 |
| T03 | Unit/기기: 10MiB 초과·보존 기간·queue 포화·I/O 실패 | 경계 내 정리, 오류 표시, 메인/중단 지연 없음, 유실 요약과 terminal flush 정책 검증 |
| T04 | Unit/기기: 원문 sentinel이 섞인 요청·OCR·예외·로그인 | 로그 파일/출력에 sentinel 원문 없음. 안전 코드/숫자 metadata만 있음 |
| T05 | UI: 최초/추가 1..N/시간 상한/취소/HUD tick | 수치·단계 실제값. retry max를 바꾸면 UI도 변경. HUD 때문에 TTS/화면버전/예산이 초기화되지 않음 |
| T06 | 가상 시계: 전환 8~12초→정상 결과→첫 OCR 3초 | 이전 전환 제한이 OCR을 취소하지 않음. 성공/재시도 사유가 올바름 |
| T07 | Unit: 빈 OCR/실패→N번째 성공·NOT_AVAILABLE | 재시도 실제 횟수/새 frameId 확인. NOT_AVAILABLE 반복 0회. 예산 소진은 복구 대기 |
| T08 | Unit: 버전 노이즈·같은 관찰 반복·retry 수백 tick | 의미상 단계 카운터가 소모되지 않음. 무한 루프는 독립 한도로 막음 |
| T09 | Unit: 중단/새 세션 중 지연 캡처·OCR·TTS·STT 반환 | 모든 늦은 결과/추가 클릭 0회. Bitmap 해제와 취소 계약 유지 |
| T10 | 양 모드: 로딩/null/동일 앱 다른 탭/외부 앱→복귀 | 같은 요청 유지, 잘못된 탭에 조작 0회, 사유 표시 후 검증해 재개 |
| T11 | Unit+기기: own UI·허용 다른 앱·같은 windowId의 새 조회/시트 | 원래 대상 구분, 맥락 재사용 오인 없음. debug 테스트 화면 자동 실행 없음 |
| T12 | Unit+기기: action SENT 후 외부 앱/응답 지연·서비스 해제 | 결과 확인만 수행. 같은 예매/action 재전송 0회, 서비스 복구 후 명시 재확인 |
| T13 | Unit+기기: 일반 로그인 2분 대기·외부 인증 앱 왕복 | 대기 표시/중단 접근 가능, 조작 0회, 조건 보존, 알려진 복귀 재판정 |
| T14 | 기기: 회원가입·간편 인증 취소/뒤로·조회로 돌아옴 | 단순 무응답/즉시 종료 대신 설명 있는 대기/사용자 확인. 미실행 경로는 미검증 표시 |
| T15 | Unit: 같은 관찰 21회·버전만 바뀜·평가 중 stale | pages/호차/예약 플래그 진척 0. proposal과 실제 commit/관찰 수를 분리 |
| T16 | Unit: 예매 제안만 후 취소·완료 팝업·로그인 취소·오래된 팝업 | 이번 실행의 증거만 성공. 새 예매 중복 0회. 이미 전송한 불명 상태 보존 |
| T17 | Unit+기기: 천천히/빠르게 스크롤·픽셀만 변경·회전·header 재등장 | 정지 후 새 읽기. 이전 좌표/강조 폐기. 조건/정렬 변경 시 맥락 무효화 |
| T18 | UI/기기: 모든 대기/복구/인증/완료·실패 | 현재 단계·다음 행동·중단이 보임. stale 카드 제목 없음. release에는 진단 숫자 없음 |
| T19 | Unit: 위/아래 잘린 카드·큰 fling·객실 가로/세로·F14 fixture | 탐색 공백/객실 미확정을 건너뛰어 가장 이르다고 선택하지 않음 |
| T20 | Unit/명시 probe: capture error code·시간 초과·잘못된 frame·노드 잘림·동시 취소 | 원인 보존, 보안 실패 우회 없음, stale 클릭 0회, 정확한 자원 해제 |
| T21 | Unit+실엔진: engine throw/cancel/초기화 지연 | 취소를 실패로 삼키지 않음. 비취소 예외가 세션을 숨은 정체/크래시로 만들지 않음. raw message 미기록 |
| T22 | UI: 질문 중 STT/해석 실패·권한 거부·빈 입력 | 원래 질문/조건/글 경로 유지. 다른 세션에 늦은 권한 결과 적용 없음 |
| T23 | debug UI: 날짜 미지정·지원 밖 답변·중간 인계 | 날짜 질문 재현. 가짜 응답/수동 출처 표시. release에 테스트 경계 없음 |
| T24 | 기기: TalkBack·큰 글자/화면 확대·가로/세로·IME·폰/태블릿 | 조작 역할/상태 전달, 카드·대상·중단 버튼 가림 없음. 색상만으로 상태 구분하지 않음 |
| T25 | 기기: 앱 강제 종료/서비스 해제 후 재시작 | 진단만 이어 확인. 예약/인증 동작 자동 재실행 없음 |
| T26 | 기기: 최대 노드/이미지·로그 부하·중단 입력 | 순회/캡처/추론/기록 지연 계측. 중단/버튼이 막히는 구간 원인 기록 및 개선 확인 |
| T27 | 문서 | 아래 역방향 매핑 대상 현재 설명·검증 명령·실측 한계가 일치. 과거 기록과 최신 상태 구분 |

- 실기기 우선순위: 현재 사용 SM-X520/API 36에서 재현 → S23 휴대전화 화면/성능 → API 30~33 캡처 경로(지원할 경우). 에뮬레이터는 코레일톡 보안 차단 때문에 자체 fixture 회귀용이다.
- live 도움 중 기본 `uiautomator dump`는 접근성 서비스를 억제할 수 있으므로 사용하지 않는다. 명시 probe는 기존 FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES와 필요한 재연결 절차를 따른다.
- 새 예약/취소/결제를 자동 기기 테스트의 부수 효과로 만들지 않는다. 실제 예약 리허설은 승인한 조건·APK·방식·도달 지점을 기록하고 결제는 실행하지 않는다.
- 완료의 기준은 단순 테스트 개수 증가가 아니다. 사용자 재현에서 **오류 카드가 닫혀도 왜 끝났는지 로그로 재구성**할 수 있고, 임시 이탈을 기다리며 복귀 후 잘못된 조작 없이 이어지는지 확인해야 한다.

## 15. 문서 동기화와 완료 게이트

구현 후 update-docs의 코드→문서 역방향 매핑을 적용한다.

- session/accessibility/overlay/engine: 기술 방향·아키텍처·코드맵·edges·verification.
- korail/팩토리: 엔진 인계·AI/OCR 음성 안내·개요·기술 방향·아키텍처·코드맵·edges·verification. AI 계약 필드 불변이면 안내에 영향 있는 현재 동작만 반영하고 엔진 계약을 재작성하지 않는다.
- debug/release/테스트: 코드맵·edges·verification. 신규 진단 자산/설정은 소유권과 release 제외 검증을 추가한다.
- 제품 문구/manifest/resources: 개요·기술 방향·코드맵·edges·verification. 로그가 화면 원문 저장을 뜻하지 않으므로 접근성 설명을 거짓으로 바꾸지 않는다.
- 새로운 개념 안내가 길어지면 guide 문서에 진단 운용을 모으고 AGENTS 문서 선택 표에 진입점을 추가한다. 불필요한 문서 복제를 피한다.
- 실제 기기 오류는 `docs/reports/yyyy-MM-dd.md`로 원문/이미지 없이 코드·단계·시간·재현 조건·검증 한계를 남긴다.

완료 게이트:

- [ ] 이전 UI/요청 조건/모드·정지 기준 회귀 없음.
- [ ] F09/F14 재현이 수정된 회귀 테스트로 통과.
- [ ] debug HUD와 지속 파일이 동일 시도/원인/종료를 증명.
- [ ] release에는 debug writer/HUD/수동 인계 없음.
- [ ] 화면 전환·OCR·사용자 대기·실행 확인의 시간/횟수가 분리됨.
- [ ] 읽기 재시도·복구 대기로도 조작/예매가 중복되지 않음.
- [ ] 실기기 재현 행렬을 실행/미실행으로 구분해 기록.
- [ ] review → update-docs → prepare-commit, 사용자 승인 후 커밋. 별도 요청 전 push하지 않음.

## 16. 남은 결정·확인 필요

- 정책 초깃값과 로그 용량/보존 기간은 제안이다. 실측·사용자 확인으로 고정하되 구조 수정 없이 조정 가능해야 한다.
- 회원가입/간편 로그인별 실제 화면·복귀 경로, 다른 탭의 판별 표식, 모바일 객실 카드 레이아웃은 추가 실기기 관찰이 필요하다. 라벨을 추정해 자동 조작 규칙을 쓰지 않는다.
- 로그 공유 UI/원문 화면 저장/범용 중간 재개/프로세스 복원/외부 앱 자동 복구는 별도 범위 결정 사항이며 이번 필수 구현으로 확대하지 않는다.
- 실제 엔진 지연·수명/취소·지원 OS·모델 자산은 팀원 전달 후 확인한다. 실기기 입력/후속 흐름 관찰을 실제 모델 품질 검증으로 합치지 않는다.
- 세션 관련 핵심 파일이 여러 단계에서 바뀐다. 구현 에이전트는 중간 안전 상태를 보장할 수 있는 커밋 단위로 나누며, 로그부터 갖춘 뒤 원인 확인 없이 연속 패치를 하지 않는다.

## 17. 추가 발견(2026-11-09)

### F29 달력 전환 중 불완전 관찰을 지원 불가로 즉시 종료 (P0, 데모 전 수정 권장)

- **관찰(실기기 로그, SM-X520, debug, 안내 모드, 2026-11-09 00:08):** 조회 입력(v10, 102 노드) → 달력(v11 196, v12 197 노드)에서 안내 2회를 사용자가 수행. 직후 v13(79 노드)을 `calendar`로 분류하고 `Unsupported(DATE_UNAVAILABLE)`로 세션 종료. 2초 뒤 v14(102 노드)는 조회 입력 화면이다. 로그에 화면 글자가 없어 v13의 실제 항목은 미확인이다. 마지막으로 누른 안내(날짜·시각·선택 완료 중 무엇인지)는 사용자 확인 필요.
- **해석(추정, 확정 전):** 달력이 닫히는 전환 중 일부 노드만 남은 관찰에 아직 ‘가는날 선택’ 글자가 있어 달력으로 분류됐다. 요청 날짜 버튼(`"${월}월 ${일}일 ("`로 시작, enabled·clickable)이 보이지 않자 `KorailFlowRules.date()`가 일시 상황(`Unrecognized`)이 아니라 지원 불가로 끝냈다. 단계 2의 재시도·복구 대기를 거치지 않은 F04 잔여 사례다. 대체 해석 날짜(11/10)는 원인이 아닌 것으로 본다.
- **수정 방향:** `date()`에서 완전한 달력(표시 월의 날짜 항목이 한 달 분량 이상 보임)인데도 요청 날짜가 없을 때만 `Unsupported(DATE_UNAVAILABLE)`. 그 밖의 불완전한 달력, 그리고 월 표시 누락(`CALENDAR_MONTH_UNKNOWN`)은 `Unrecognized`(전환 예산 15초)로 다시 읽는다. 같은 원칙으로 다른 화면의 `TARGET_MISSING` 계열도 전환 중 불완전 관찰일 수 있는지 점검한다(범위를 넓히면 근거·테스트를 함께 둔다).
- **검증:** Unit — 일부 노드만 남은 달력 관찰은 `Unrecognized`이고 다음 정상 관찰로 이어짐, 완전한 달력에서 날짜가 없거나 비활성이면 `Unsupported(DATE_UNAVAILABLE)`. 기기 — 안내·자동 모드로 달력 날짜·시각·선택 완료 후 조회 입력 화면으로 이어지는지, 로그에 `DATE_UNAVAILABLE`·`SCREEN_UNSTABLE`이 없는지 확인.
- **금지:** 노드 수만으로 화면 완성 여부를 단정하는 상수 임계값을 근거 없이 넣지 않는다. 날짜를 임의로 바꾸거나 다른 날짜를 고르지 않는다.
- **구현(2026-11-09):** 임계값 대신 달력에서 필요한 항목이 안 보이는 모든 지점을 `Unrecognized`로 바꿨다. 성공 경로는 불변이다. 실제로 고를 수 없는 날짜는 15초 뒤 복구 대기로 간다. Unit·빌드 통과, 실기기 확인 대기. 다른 화면 점검은 2026-11-09 완료: 읽기 문제 6종을 다시 읽기로, 안전·지원 판단은 즉시 종료로 나눴다(edges 기록). 안내 카드가 대상 앱 버튼을 덮어 ‘안 보임’이 되던 문제도 게이트웨이에서 처리했다.

### F30 안내한 좌석과 다른 좌석을 골라도 그대로 진행 (P1, 미구현·결정 필요)

- **관찰(2026-11-09 12:08, SM-X520, debug·ML Kit OCR, 안내 모드, 사용자 보고):** 좌석 화면에서 안내한 좌석과 다른 좌석을 사용자가 골랐는데 다음 단계(예매→로그인)로 진행됐다. 로그상 `seats` 판단 Next 2회 뒤 `login` UserAction이다. 로그에 좌석 번호는 남지 않는다.
- **소스상 현재 동작:** `KorailFlowRules.seats()`는 화면에서 선택된 좌석들(`chosenSeats`)이 요청 위치·방향 조건(`satisfies`)과 선택 수를 만족하면 예매를 제안한다. 안내한 좌석과의 일치는 보지 않는다. 위치·방향이 ‘무관’이면 어떤 좌석도 조건을 만족한다.
- **결정 필요:** (a) 조건을 만족하는 사용자 선택은 허용(현재)하고 안내 문구만 보완, (b) 안내한 좌석과 다르면 다시 확인을 요구. 조건을 만족하지 않는 좌석은 지금처럼 `SEAT_MISMATCH`로 멈추는지 실기기로 확인한다.
- **검증:** Unit — 안내 좌석과 다른 조건 충족 좌석/조건 불충족 좌석 각각의 결정. 기기 — 안내 모드 좌석 단계에서 다른 좌석 선택 시 동작과 로그.

## 18. 진행 현황(2026-11-09)

브랜치 `refactor/app-resilience(seojin)`. 단계별 검증 기록은 [verification](../projects/baro-help/verification/verification.md), 경계·한계는 [edges](../projects/baro-help/code/baro-help.edges.md)를 본다.

| 범위 | 상태 | 커밋 |
|---|---|---|
| 단계 0 결함 재현(F09·F14·F03) | 완료. 세 재현 테스트 모두 해제 후 통과 | `073850e` |
| 단계 1 진단 로그·HUD(F01·F02·F15 일부) | 완료. 실기기 HUD·파일 보존 확인 | `6180710` |
| 단계 2 재시도·대기·복구 대기(F03–F06·F17) | 완료. 실기기 이탈→복구 대기→자동 재개 확인 | `7cb59d2` |
| 단계 3 판단·확정 분리(F09·F10, 예매 실행 추적) | 완료. 테스트 화면 자동 수행 회귀 확인 | `77b31da` |
| 단계 4 객실 운임·스크롤 누락·정지 대기·캡처 거부(F11–F15) | 완료(F16 제외). 코레일톡 OCR 경로 실기기 미확인 | `92dd9a5` |
| 단계 7 일부(F24 날짜 재현 응답·F28 문서) | 완료 | `92dd9a5` |
| F29 달력 전환·안내 카드 가림·즉시 종료 지점 점검 | 완료. 실기기 확인(조회 결과까지) | `88e0715` `f84e9cb` |
| 단계 5(F07·F08 로그인·외부 인증 대기 표시와 복귀 판별) | 미착수 | — |
| 단계 6(F18–F23·F25·F26 입력 실패 유지·접근성·배치·엔진 예외·수명) | 미착수 | — |
| F16 프레임별 캡처 시각 소유권, 단계 7 수동 선택 인계·합성 후속 화면 | 미착수 | — |

남은 항목의 선행 조건: 실제 OCR·AI 엔진 연결(로그인 화면까지 실기기 진행), 코레일톡 간편 인증·회원가입 화면 관찰, TalkBack·글자 확대 수동 확인. 수동 선택 인계는 release 제외 조건과 main 연결점의 설계 결정이 먼저 필요하다.

알려진 한계: 정책값(OCR 추가 5회·90초, 전환 15초, 조작 확인 15초, 이탈 60초)은 실측 전 초깃값이다. 목록 끝 조건 재질문까지 약 15초가 걸린다. 안내 모드 확정은 제안 시점 사본으로 덮어쓰므로 안내와 기대 화면 사이 다른 진행이 있으면 덮어쓸 수 있다. 처음 보는 화면의 첫 OCR 전 정지 확인은 넣지 않았다. `connectedDebugAndroidTest`는 테스트용 에뮬레이터가 없어 이번 작업에서 실행하지 못했다.

## 부록. 점검한 Kotlin 파일

아래는 기준 커밋의 전체 Kotlin 파일 목록이다. 리소스·빌드 구성은 0절의 범위와 본문 근거를 함께 본다.

### main (24개)

- [BaroHelpApplication.kt](../../android/app/src/main/java/com/barohelp/app/BaroHelpApplication.kt)
- [MainActivity.kt](../../android/app/src/main/java/com/barohelp/app/MainActivity.kt)
- [AccessibilityScreenGateway.kt](../../android/app/src/main/java/com/barohelp/app/accessibility/AccessibilityScreenGateway.kt)
- [BaroAccessibilityService.kt](../../android/app/src/main/java/com/barohelp/app/accessibility/BaroAccessibilityService.kt)
- [OcrFrameMapping.kt](../../android/app/src/main/java/com/barohelp/app/accessibility/OcrFrameMapping.kt)
- [OcrTiming.kt](../../android/app/src/main/java/com/barohelp/app/accessibility/OcrTiming.kt)
- [ScreenGateway.kt](../../android/app/src/main/java/com/barohelp/app/accessibility/ScreenGateway.kt)
- [ScreenObservation.kt](../../android/app/src/main/java/com/barohelp/app/accessibility/ScreenObservation.kt)
- [EngineResult.kt](../../android/app/src/main/java/com/barohelp/app/engine/EngineResult.kt)
- [OcrEngine.kt](../../android/app/src/main/java/com/barohelp/app/engine/OcrEngine.kt)
- [SpeechOutputEngine.kt](../../android/app/src/main/java/com/barohelp/app/engine/SpeechOutputEngine.kt)
- [SpeechRecognitionEngine.kt](../../android/app/src/main/java/com/barohelp/app/engine/SpeechRecognitionEngine.kt)
- [TripInterpretationEngine.kt](../../android/app/src/main/java/com/barohelp/app/engine/TripInterpretationEngine.kt)
- [KorailCandidates.kt](../../android/app/src/main/java/com/barohelp/app/korail/KorailCandidates.kt)
- [KorailFlowRules.kt](../../android/app/src/main/java/com/barohelp/app/korail/KorailFlowRules.kt)
- [KorailSeats.kt](../../android/app/src/main/java/com/barohelp/app/korail/KorailSeats.kt)
- [OverlayController.kt](../../android/app/src/main/java/com/barohelp/app/overlay/OverlayController.kt)
- [OverlayViews.kt](../../android/app/src/main/java/com/barohelp/app/overlay/OverlayViews.kt)
- [HelpFlowRules.kt](../../android/app/src/main/java/com/barohelp/app/session/HelpFlowRules.kt)
- [HelpSessionController.kt](../../android/app/src/main/java/com/barohelp/app/session/HelpSessionController.kt)
- [HelpSessionState.kt](../../android/app/src/main/java/com/barohelp/app/session/HelpSessionState.kt)
- [TripConditionPolicy.kt](../../android/app/src/main/java/com/barohelp/app/session/TripConditionPolicy.kt)
- [BaroHelpApp.kt](../../android/app/src/main/java/com/barohelp/app/ui/BaroHelpApp.kt)
- [HelpPanel.kt](../../android/app/src/main/java/com/barohelp/app/ui/HelpPanel.kt)

### debug (6개)

- [AppComponentsFactory.kt](../../android/app/src/debug/java/com/barohelp/app/AppComponentsFactory.kt)
- [FakeEngines.kt](../../android/app/src/debug/java/com/barohelp/app/dev/FakeEngines.kt)
- [FakeIntegrationEngines.kt](../../android/app/src/debug/java/com/barohelp/app/dev/FakeIntegrationEngines.kt)
- [TestTargetActivity.kt](../../android/app/src/debug/java/com/barohelp/app/dev/TestTargetActivity.kt)
- [TestTargetRules.kt](../../android/app/src/debug/java/com/barohelp/app/dev/TestTargetRules.kt)
- [TestTripReplies.kt](../../android/app/src/debug/java/com/barohelp/app/dev/TestTripReplies.kt)

### release (1개)

- [AppComponentsFactory.kt](../../android/app/src/release/java/com/barohelp/app/AppComponentsFactory.kt)

### test (13개)

- [OcrFrameMappingTest.kt](../../android/app/src/test/java/com/barohelp/app/accessibility/OcrFrameMappingTest.kt)
- [OcrTimingTest.kt](../../android/app/src/test/java/com/barohelp/app/accessibility/OcrTimingTest.kt)
- [ScreenObservationTest.kt](../../android/app/src/test/java/com/barohelp/app/accessibility/ScreenObservationTest.kt)
- [FakeEnginesTest.kt](../../android/app/src/test/java/com/barohelp/app/dev/FakeEnginesTest.kt)
- [FakeIntegrationEnginesTest.kt](../../android/app/src/test/java/com/barohelp/app/dev/FakeIntegrationEnginesTest.kt)
- [TestTargetRulesTest.kt](../../android/app/src/test/java/com/barohelp/app/dev/TestTargetRulesTest.kt)
- [KorailCandidatesTest.kt](../../android/app/src/test/java/com/barohelp/app/korail/KorailCandidatesTest.kt)
- [KorailFlowRulesTest.kt](../../android/app/src/test/java/com/barohelp/app/korail/KorailFlowRulesTest.kt)
- [KorailReservationRulesTest.kt](../../android/app/src/test/java/com/barohelp/app/korail/KorailReservationRulesTest.kt)
- [KorailResultsReadingTest.kt](../../android/app/src/test/java/com/barohelp/app/korail/KorailResultsReadingTest.kt)
- [HelpSessionControllerTest.kt](../../android/app/src/test/java/com/barohelp/app/session/HelpSessionControllerTest.kt)
- [SessionSpeechOutputTest.kt](../../android/app/src/test/java/com/barohelp/app/session/SessionSpeechOutputTest.kt)
- [TripConditionPolicyTest.kt](../../android/app/src/test/java/com/barohelp/app/session/TripConditionPolicyTest.kt)

### androidTest (3개)

- [EngineComponentsTest.kt](../../android/app/src/androidTest/java/com/barohelp/app/EngineComponentsTest.kt)
- [HelpFlowTest.kt](../../android/app/src/androidTest/java/com/barohelp/app/HelpFlowTest.kt)
- [KorailDeviceProbeTest.kt](../../android/app/src/androidTest/java/com/barohelp/app/KorailDeviceProbeTest.kt)

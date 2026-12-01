# 검증 지침

## 승차권 작업 검증 보완 (2026-11-30)

- 기준: `feat/korail-ticket-help` `90489b4` 위 작업 트리. 흐름·결함·인계 문서 검증에서 나온 문제와 조치는 [2026-11-30 보고](../../../reports/2026-11-30.md)에 있다.
- Unit: 수정 전 `:app:testDebugUnitTest` 335개 통과. 수정 후 343개 통과, 실패·오류·생략 0. 새 사례는 반환 요청 즉시 종료, 작업 버튼의 AI 미호출, 예매 외 목표 부정 시 처음 입력, '나의 티켓'·'이동 · 편의' 탭 시작, 조회 결과에서 즉시 복구, 안내 창 닫기, 여러 예약 중 한 건 취소 완료, 스크롤 뒤 비교 기준 갱신이다. 스크롤 사례는 기준 갱신 조건을 빼면 실패하는 것을 확인했다.
- Integration: `:app:assembleDebug :app:assembleRelease :app:lintDebug :app:assembleDebugAndroidTest` 성공, Lint 오류 0·경고 18·힌트 2. 읽기 전용 API 36 에뮬레이터(`ANDROID_SERIAL` 지정)의 `:app:connectedDebugAndroidTest` 44개 중 35개 통과, 실패·오류 0, 조건부 생략 9. `HelpFlowTest` 10개 모두 통과(작업 버튼 사례 추가).
- App(E2E): SM-X520 / Android 16 / 코레일톡 7.1.3, 위 작업 트리의 Debug APK(실제 Whisper·ML Kit·기기 TTS, Gemma 모델 있음)에서 `fixed-replies`로 요청 해석만 고정 응답을 썼다. 하단 탭 시작, 작업 버튼, 반환 즉시 종료, 조회 결과·좌석 화면의 뒤로 가기 복구, 기존 예매 자동 수행 회귀, 예약 2건 중 1건 취소(안내 모드)와 '아니오' 뒤 재선택·완료(자동 수행)를 확인했다. 시험 예약 네 건은 결제 없이 모두 취소했다. 실제 Gemma의 작업 해석, 로그인 후 복귀, 승차권이 있는 '나의 티켓', 장바구니 여러 건은 미검증이다. 검증 명령 미정의(App(E2E) 코레일톡 전체 자동 검증).
- 결제 여부 질문과 표 찾기(같은 날 팀장 결정 반영): Unit 346개 통과, 실패·오류·생략 0(결제 여부 질문과 반환 갈래, 표를 넣은 질문·목표 확인, 맞는 표 하나 강조·없음 안내, 고정 응답의 표 정보 유지). Debug·Release·Lint 오류 0(경고 18·힌트 2), 에뮬레이터 44개 중 35개 통과·실패 0·조건부 생략 9(`HelpFlowTest` 10개 통과). SM-X520에서 ‘표 취소해 줘’·‘내일 11시 부산 가는 표 취소해 줘’의 결제 여부 질문, [결제했어요]의 반환 미지원 종료, [아직 안 했어요] 뒤 좌석 패널에서 바로 복구 안내 → 전체메뉴 → 예약 조회 → 로그인 대기를 확인했다. 팀장이 다시 로그인한 뒤 결제 전 예약 2건(12월 1일 서울 11:58, 12:02 → 부산)으로, 자동 수행에서 11:58 표만 강조(`WaitingForUser:highlight`, 전체 화면 강조 창과 반대편 안내 카드)되고 그 표의 '예약 취소' → '네' 뒤 남은 예약과 함께 완료되는 것을 확인했다. 남은 12:02 표는 같은 요청의 안내 모드에서 '목록에 없어요'(강조 없음)로 안내된 뒤 직접 취소해 완료했다. 예약 목록과 장바구니가 비었고 결제는 0회다.
- 같은 실행에서 코레일톡 첫 화면의 안내 창(설명이 긴 눌림 이미지 + '오늘 하루 보지 않기'·'닫기')이 안내 창으로 인식되지 않아 15초 뒤 복구 카드가 나왔고, 복구의 뒤로 가기가 코레일톡을 종료했다. 판별 코드는 main의 예매 흐름과 같다. 여러 줄 설명의 눌림 항목을 버튼 판단에서 빼도록 고쳐 수정 전 Unit 실패를 재현한 뒤, 수정 후 Unit 347개 통과·Lint 오류 0, SM-X520에서 같은 창이 뜬 새 실행으로 표 취소·예매 자동 수행이 모두 '닫기'를 누르고 이어지는 것을 확인했다. 확인 뒤 태블릿은 데모용 원격 main `bb03aa5` Debug 빌드로 되돌렸다. [보고](../../../reports/2026-11-30.md#코레일톡-첫-화면-안내-창)

## 결제 전 예약 취소 앱 검증

- Unit: `:app:testDebugUnitTest` 332개 통과, 실패·오류·생략 0. 홈과 전체메뉴, 예약 완료 팝업, 직접 로그인, 최초 빈 목록과 빈 장바구니, 여러 예약이 남는 경우, 확인 창을 보지 못한 경우, 사용자 중단을 합성 화면으로 검증한다. 안내에서는 클릭 0회, 자동 수행에서는 메뉴 진입 클릭만 허용한다. 취소 확인 창을 일반 알림으로 닫지 않는 예매 회귀도 확인한다.
- Integration: Debug·Release APK 빌드 및 `:app:lintDebug` 성공, Lint 오류 0. 읽기 전용 API 36 에뮬레이터의 `:app:connectedDebugAndroidTest` 43개 중 34개 통과, 실패·오류 0, 기기·모델·음성 환경 조건으로 9개 생략. `HelpFlowTest` 9개는 모두 통과했다. 모호한 취소를 다시 묻고 예매 수정에서 취소로 바꾸면 새 목표와 모드 선택으로 이어지는지 검증했다.
- App(E2E): SM-X520 / Android 16 / 코레일톡 7.1.3에서 `fdc300a`의 요청 해석만 고정 응답으로 설정한 Debug 빌드를 검증했다. 전체메뉴 경로의 자동 수행은 사용자 최종 확인 뒤 빈 목록으로 완료했고, 안내 모드는 목록 진입·확인·아니오·중단을 확인했다. 장바구니 확인 문구 불일치, 안내 카드의 취소 버튼 가림, 아니오 뒤 복구 문구를 재현했다. 실제 Gemma, 같은 도움 세션의 로그인 후 복귀, 안내 모드의 최종 완료, 여러 건 중 한 건의 결과 판별은 미검증이다. 검증 명령 미정의(App(E2E) 코레일톡 전체 자동 검증). [실기기 검증 결과](../../../reports/2026-11-29.md)

- 결함 수정 재검증. 수정 전 고정 응답·여행 탭·장바구니 확인 창·예약이 남은 목록 회귀 테스트 4건에서 실패를 재현했다. 수정 후 Unit 335개 통과, 실패·오류·생략 0. Debug·Release 빌드 및 Lint 오류 0. API 36 에뮬레이터의 43개 중 34개 통과, 실패·오류 0, 조건부 생략 9개.
- SM-X520 최종 고정 응답 APK에서 미등록 문장 재질문, 붙여 쓴 취소 요청, 여행 탭의 자동 메뉴 두 번 조작, 펼친 카드 상태의 예약 취소·그만하기, '아니오' 후 즉시 다시 선택, 장바구니의 '네' 후 완료를 확인했다. 시험 예약 1건을 정리하고 두 목록의 빈 상태를 재확인했다. [수정 후 실기기 기록](../../../reports/2026-11-29.md#수정-후-재검증)

### 코레일톡 실기기 재현 절차

1. 기기·OS·코레일톡 버전·빌드 SHA·엔진 구성을 적는다. Gemma 모델 파일이 없는 Debug 구성에서는 “결제 전 예약을 취소해 줘”가 `CANCEL_RESERVATION`을 반환한다. 실제 코레일톡 화면의 B에서 도움을 열고 목표를 확인한 뒤 모드를 고른다.
2. 기존 결제 전 예약은 홈 또는 여행 탭 → '전체메뉴' → '예약 승차권 조회 ∙ 취소'로 연다. 예약 완료 팝업부터 시작할 때는 '장바구니 담기' → '장바구니 확인'을 사용자에게 안내한다. 코레일톡 로그인이 뜨면 사용자가 처리한다. 안내 모드에서는 메뉴를 사용자가 누르고, 자동 수행에서는 앱이 확인한 메뉴 버튼을 누른다.
3. 제목, '결제 기한' 표시와 해당 목록의 취소 버튼을 확인한다. 사용자가 날짜·구간·좌석을 대조하고 '예약 취소'(장바구니는 '예약취소')와 확인 창의 '네'를 누른다. 결제 진행 횟수는 0회여야 한다.
4. 취소 확인 창을 인식한 뒤 같은 종류의 목록에 빈 문구가 표시되고 취소 버튼이 없어져야 완료다. 처음부터 전체 예약 목록이 비어 있으면 '취소할 결제 전 예약이 없어요'로 끝난다. 처음부터 장바구니가 비어 있으면 전체 예약 목록을 안내한다. 목록에 예약이 남거나 확인 창을 거치지 않은 빈 목록은 취소 완료로 처리하지 않는다.
5. 안내와 자동 수행을 각각 확인한다. '아니오'로 돌아오거나 도움을 중단했을 때 추가 조작이 없는지 확인한다. 여러 건 중 한 건의 취소 결과 판별은 실기기에서 화면 구조를 더 확인해야 한다. 기기에 남긴 시험 예약을 정리하고 목록을 확인한다.

## 결제 전 예약 조회와 취소 실기기 관찰 (2026-11-29)

- SM-X520 / Android 16 / 코레일톡 7.1.3에서 결제 전 예약 조회의 빈 상태를 먼저 확인했다. ADB로 테스트 예약을 한 건 만든 뒤 장바구니와 전체메뉴의 예약 조회에서 날짜·구간·시각·호차·좌석을 대조했다. '예약 취소' → '네'로 취소 후 예약 조회와 장바구니가 모두 빈 상태로 돌아왔다. 결제 조작은 0회였다. [화면 문구와 전환](../reference/korail-flow-observation.md#2026-11-29-결제-전-예약-조회와-취소)
- 이 검증의 대상은 실제 코레일톡 경로와 테스트 예약 정리다. Baro Help의 예약 취소 규칙·안내 모드·자동 수행 모드, 여러 건과 로그인 복귀는 구현 후 검증한다. 이번 관찰에서 Android 제품 코드를 수정하거나 APK를 교체하지 않았다.

## 내 티켓 빈 목록 확인 (2026-11-29)

- SM-X520 / Android 16 / 코레일톡 7.1.3에서 홈의 '나의 티켓'을 열고 사용자가 직접 로그인했다. 이후 로그인 상태에서 홈의 '나의 티켓'과 전체메뉴의 '이용 가능 티켓'을 각각 열어 같은 빈 목록을 관찰했다. 기존 설치본의 Debug 접근성 관찰에서 '나의 티켓'의 선택 상태와 '이용 가능한 티켓이 없어요'를 확인했다. 임시 관찰 파일을 제거했다.
- Unit `:app:testDebugUnitTest` 325개 통과, 실패·오류·생략 0. 안내·자동 수행에서 로그인 인계 뒤 빈 목록으로 이어지는 경로와 로그인 상태에서 바로 진입하는 경로를 합성 관찰로 확인했다. 빈 문구만 나오면 완료를 보류한다.
- Integration/빌드 `:app:assembleDebug :app:assembleRelease :app:lintDebug :app:assembleDebugAndroidTest` 성공. Lint 오류 0·경고 18·힌트 2.
- App(E2E) 수정 APK 실기기 실행은 미검증이다. 계정에 이용 가능한 티켓이 없어 승차권이 있는 목록과 결제한 승차권의 반환 화면은 관찰하지 못했다.

## 승차권 작업 분기 첫 구현 (2026-11-28)

- 기준은 원격 `main` `bb03aa5` 위에 계획 커밋 `bd23044`를 반영한 `feat/korail-ticket-help`의 작업 트리다.
- Unit `:app:testDebugUnitTest` 322개 통과, 실패·오류·생략 0. 신규 세 사례에서 합성 관찰로 안내·자동 수행의 '나의 티켓' 진입과 사용자 로그인 대기, 모호한 작업 재질문, 미확인 반환 요청의 클릭 0회를 확인했다.
- Integration/빌드 `:app:assembleDebug :app:assembleRelease :app:lintDebug :app:assembleDebugAndroidTest` 성공. Lint 오류 0·경고 18·힌트 2. 모델 연결과 로그인 이후 화면 동작은 빌드 검증 범위 밖이다.
- Integration/화면-세션: 읽기 전용 API 36 에뮬레이터에서 `:app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.barohelp.app.HelpFlowTest` 7개 통과, 실패·오류·생략 0. 기존 개발 구성 UI의 회귀 검증이다.
- App(E2E) 코레일톡 실기기 미연결로 미실행. 로그인 이후 티켓 목록·빈 목록·결제한 승차권 반환의 실제 화면을 확인해야 한다. 검증 명령 미정의(App(E2E) 코레일톡 전체 자동 검증).

### 커밋 `1253159` 자체 리뷰 후속

- 회귀 2건을 수정 전 재현했다. 로그인 화면을 닫고 홈으로 돌아오면 내 티켓 세션이 로그인 대기에 남았고, Debug 고정 응답에서 결제 전 예약 취소 예시가 `BOOK`으로 분류됐다.
- Unit `:app:testDebugUnitTest` 324개 통과, 실패·오류·생략 0. 홈으로 돌아오면 두 모드 모두 대기를 종료하는 동안 티켓 재진입 클릭은 0회였다. Debug의 결제 전 취소 예시는 빈 예매 조건과 `UNSUPPORTED`를 반환했다.
- Integration/빌드 `:app:assembleDebug :app:assembleRelease :app:lintDebug :app:assembleDebugAndroidTest` 성공. Lint 오류 0·경고 18·힌트 2. 다음 코레일톡 실기기 관찰 항목은 [계획서](../../../plan/korail-ticket-help.md#다음-구현에-필요한-화면-관찰)에 있다.
- Integration/화면-세션: 읽기 전용 API 36 에뮬레이터에서 `HelpFlowTest` 7개 재실행, 실패·오류·생략 0. 코레일톡 실기기 E2E는 미실행이다.

## 2026-11-19 말하지 않은 날짜·시간의 코레일톡 달력 고르기

- Unit `:app:testDebugUnitTest` 218개 실패·오류·생략 0(기존 208 + 정책 2·세션 3·코레일톡 규칙 4·테스트 화면 1, 시간 질문을 전제한 기존 4개는 새 동작으로 수정). 질문 생략·최종 확인 문구, 빠진 필드만 채우기와 지난 날짜·형식 오류 거부, 같은 실행에서 새 조건 사용과 해석 사본 갱신·진단 값 미기록, 채울 필드가 없을 때 온 값 거부(반복 판단 없음), 달력 열기→사용자 대기(날짜만 있으면 날짜를 맞춘 뒤 시간만 대기), 열기 전과 비교해 바뀐 `N시 이후` 표시만 바로 반영, 그대로인 표시·이전 표시 모름은 두 번 더 읽은 뒤 확인 카드, 고르지 않고 닫으면 다시 확인 뒤 달력 안내, reset 뒤 미반영을 확인했다. 자체 리뷰 지적(이전 표시 오인·반복 판단·자동 재열기·안내 재확인)을 반영한 결과다.
- Integration/빌드: `whisperCppDir` 지정 `assembleDebug`·`assembleRelease`·`lintDebug` 성공, Lint 오류 0·경고 19. 이 Mac은 `~/.gradle/gradle.properties`에 `whisperCppDir`를 두어 모든 빌드에 Whisper를 포함한다(개인 설정, 커밋 제외).
- Integration/화면-세션: `ANDROID_SERIAL=emulator-5554`(Capstone_Play_API36, arm64)에서 `connectedDebugAndroidTest` 29개 중 24개 통과·실패 0·생략 5(기기·모델 전용 프로브). 리뷰 반영 뒤 재실행 결과도 같다. `HelpFlowTest`는 시간 질문 없이 승객 질문으로 넘어가도록 고쳤다. 갤탭에서는 실행하지 않았다(앱·모델 삭제 위험).
- SM-X520: 리뷰 반영 debug APK `install -r` 성공(11:55), 새 프로세스 진단에서 `OCR_AI_TTS_REAL_STT_REAL`·원문 ON, Whisper 모델·접근성 연결 유지. 앱 시작만 확인했고 요청·달력 고르기·조회는 실행하지 않았다. `검증 명령 미정의(App(E2E) 코레일톡 자동)`. 사용자 수동 확인 필요: 날짜·시간 없이 요청 → 최종 확인 ‘코레일톡 달력에서 직접 고르기’ → 안내/자동 모드에서 달력 도착 시 고르기 안내 → 고른 뒤 ‘선택 완료’ → 같은 날짜·시각으로 조회까지. 달력을 고르지 않고 닫기·시간을 건드리지 않고 선택 완료도 확인한다. 근거는 진단 `schedule.chosen`·`state`·`rule.evaluated`.

## 2026-11-17 실제 Gemma 해석 제한 40초 시험 설정

- 사용자 요청으로 debug 모델 연결 구성의 `assistantTimeoutMillis`만 20초에서 40초로 변경했다. STT 단계별 제한·대체/release의 기본 8초·엔진 내부는 그대로다.
- Unit 208개 실패·오류·생략 0. Whisper 소스 지정 debug/release·Lint·androidTest APK 생성 성공, Lint 오류 0. 시간 설정 한 곳의 변경으로 새 Unit은 추가하지 않았다.
- SM-X520에 기존 키 서명본 `install -r` 성공, 설치 APK 해시 일치·실제 Gemma/Whisper 선택·두 모델 크기·접근성 연결·원문 ON·Idle 확인. 설치 확인에서는 마이크·합성 요청을 실행하지 않았다. 기기 instrumentation 및 코레일톡 전체 회귀 미실행. [보고서](../../../reports/2026-11-17.md)를 따른다.
- 후속 직접 모델 시험: 같은 프로세스에서 합성 요청 4개를 debug submit으로 전달해 모두 SUCCESS·JSON 완료, 6.060/5.932/5.819/6.185초. 두 역 요청은 두 역만, 단일 역 요청은 출발역만 반환했으며 날짜는 모두 null이다. 단일 역을 출발로 해석한 의미의 적절성은 별도 판단이다. 모두 기존 20초 안에 끝났으므로 제한 확대가 문제를 해결했다는 증거가 아니다. STT는 호출하지 않았고 음성→해석 경로의 원인 대조는 미완료다.
- 11:56 사용자 음성 재시험의 메타데이터 확인: 같은 processRunId 36f15193의 세션 -5에서 STT 처리 4.123초 후 FINAL, Gemma 해석 5.712초 후 SUCCESS·모델 출력 62자. logcat 첫 출력 4.693초·완료 5.708초·13조각. 이 정상 음성 실행은 STT를 거치면 항상 실패한다는 가설과 맞지 않으며, 이전 실패의 원인과 재시작 효과는 미확정이다. 실제 발화 원문은 기록하지 않는다.

## 2026-11-17 머지 리뷰 복구 보완

- 수정 전 합성 Unit에서 복귀 전환 공백 뒤 SCREEN_UNKNOWN 전환, 공백 지속 시 WaitingForTarget 전환, 새 열차에서도 이전 좌석 때문에 SEAT_MISMATCH가 발생함을 확인했다. 수정 후 기존 203개에 5개를 추가한 Unit 208개 실패·오류·생략 0.
- 추가 회귀: 공백→취소 확인창의 복구 목적·전용 닫기 유지와 홈 도달, 공백 지속의 제한/재전송 금지, 전환 중 중단, 새 열차의 올바른 좌석 안내, 버린 열차 선택 제안의 이전 맥락 보존. 기존 예매 실행 후 재조작 차단도 전체 Unit에서 통과했다.
- `-PwhisperCppDir` 지정 debug/release·Lint·androidTest APK 생성 성공. Lint 오류 0·경고 19·힌트 2, debug APK의 arm64-v8a/libbaro_whisper.so 포함 확인.
- 실기기 미조작·미설치, 스크린샷/OCR 미사용. 전체 기기 instrumentation 및 수정본 요청→예약 완료 회귀 미실행. 코레일톡 자동 E2E 검증 명령 미정의. [계획](../../../plan/korail-recovery-merge-fixes.md)·[보고서](../../../reports/2026-11-17.md)를 따른다.

## 2026-11-17 갤탭 실제 STT 배포 준비

- 통합 커밋 da433f9 이후 앱 코드는 변경하지 않았다. 앞선 Unit 203개 결과를 재사용하며 native 실행 성공과 구분한다.
- 지정 whisper.cpp 리비전·NDK 25.2.9519653·CMake 3.22.1로 -PwhisperCppDir를 지정해 debug/release·Lint·androidTest APK 빌드 성공. debug APK의 arm64-v8a/libbaro_whisper.so 포함 확인.
- 다국어 base 모델 147,951,465바이트의 로컬/기기 해시 일치, install -r 성공. SM-X520 진단 process.start에서 OCR_AI_TTS_REAL_STT_REAL 확인. Idle·원문 ON·접근성 활성 유지. 마이크 권한 미허용 상태를 확인하고 녹음은 시작하지 않았다.
- 실제 발화 인식·긴 발화·취소/재시작은 사용자 시험 전 미검증이다. 기기 instrumentation 미실행. 상세 근거는 [11월 17일 보고서](../../../reports/2026-11-17.md)를 따른다.

## 2026-11-17 main 통합

- origin/main b613a82(PR #12·#8 포함)를 이탈 복구 브랜치에 통합 준비했다. Unit 203개 실패/오류/생략 0, debug/release·Lint·androidTest APK 빌드 성공. Lint 오류 0·경고 19·힌트 2.
- SM-X520 실제 Gemma GPU, 글 주입: 날짜 없는 합성 요청 2개에서 모델 원문·앱 결과 날짜 없음, 첫 확인에 날짜 없음. 구간 요청의 첫 확인 승인 뒤 날짜 질문, '내일' 답변 뒤 2026-11-18과 기존 구간 보존·시각 질문 확인. 초기 첫 요청은 로딩/예열이 20초 제한을 넘어 시간 초과했으며 예열 후 새 요청 성공과 구분한다.
- Whisper 코드는 main과 동일하지만 이번 APK는 선택형 네이티브 빌드 구성이 없어 실제 STT 미검증이다. 전체 기기 instrumentation·조회부터 예약 완료까지 회귀 미실행. 상세 로그는 [통합 보고서](../../../reports/2026-11-17.md)를 따른다. 기기 원문 ON 유지.

## 2026-11-15 오버레이 가림 후속

- Unit 169개 실패/오류/생략 0. 카드 배치 4개 추가(넓은 화면 탭 공간·사용자 위치/대상 회피·경계 제한/회전·좁은 화면). debug/release·Lint·androidTest APK 생성 성공. 기기 instrumentation 미실행.
- SM-X520 수정 APK: 완료 안내 중 상단 탭 접근, 카드 끌기 후 두 탭 왕복에서 위치 유지·완료 안내 유지, 세로 회전 후 화면 내 카드 표시와 가로 복원 확인. 결과는 초기 관찰 갱신으로 OCR 2회 후 약 31초간 추가 OCR/재판단 없이 안내 유지. 무한 반복은 이번에 재현되지 않아 안전 검사 정책은 바꾸지 않았다.
- 원문 OFF·Idle, 회전 설정 원복, 임시 캡처 삭제. 예약·결제 미수행. 세부 근거·검증 범위는 [보고서](../../../reports/2026-11-15.md)를 따른다.

## 2026-11-15 조회 옵션 재방문

- Unit 165개 실패/오류/생략 0, debug/release·Lint·androidTest APK 생성 성공. 현재 선택 요약 기반 완료 판단, 재방문·실제 선택 변경·부분/중복 요약·reset·미확정 판단·충돌 검증.
- SM-X520 수정본: 두 앞 탭 재방문에서 완료한 직통을 다시 요구하지 않고 남은 조회옵션 안내, KTX로 바꾸면 요청 열차 종류 복원 안내, 포함 옵션을 끄면 완료 안내·버튼 강조, 적용 후 결과 OCR·안내 재개 확인. 전부 완료한 상태의 모든 탭 재방문은 Unit 기준이며 실기기의 상단 탭 가림 한계는 남아 있다.
- 사용자 확인: 복구 안내·날짜·수정·앱 이탈은 일단 정상이라는 피드백. 에이전트의 전체 시나리오 재검증과 구분한다. 예약·결제·기기 instrumentation 미실행. 스크린샷 이유와 로그·한계는 [11월 15일 보고서](../../../reports/2026-11-15.md)를 따른다.

## 2026-11-13 코레일톡 날짜·이탈 처리 작업본

- 복구 오버레이 추가 보완 최종: Unit 159개 실패/오류/생략 0, debug/release·Lint·androidTest APK 생성 성공(오류 0·경고 17·힌트 2). SM-X520에서 미분류 화면의 실제 복귀 버튼→홈 안내 재개, 날짜 없는 수정 폼의 복귀 버튼 3회(CLOSE/CLOSE/SYSTEM)→홈 안내 재개를 확인했다. 각 명시적 누름만 실행하며 변경 없는 관찰·대상 밖·결과 미확인 조작에서는 반복하지 않는다. 개발 규칙 래퍼를 통과한 복귀 대상 전달도 Unit으로 검증했다. 다른 열차/좌석 등의 최신 버튼 회귀와 예약 완료는 남아 있다. 상세 로그/가림 관찰/스크린샷 이유는 보고서를 따른다.

- 11:33 서명키 인계 후: 제공 키의 인증서가 기존 설치본과 같음을 확인하고 재서명 APK의 `install -r` 성공. 모델·접근성 설정 유지. SM-X520에서 날짜 확인/수정/재승인, 날짜 없는 수정 폼의 `FORM_DATE_MISSING` 조회 차단과 홈 복귀 재개, 다른 열차 선택의 `TRAIN_MISMATCH` 복구와 올바른 열차 재개를 확인했다. 조회·옵션·실제 OCR·열차/객실/좌석 선택 후 예매 안내까지 진행했고 승인 전 예매는 누르지 않았다. 안내 중단·Idle과 원문 OFF 확인. 예약 완료·나머지 이탈 시나리오 및 예매 안내 강조 위치 후보는 후속 검증이다. 아래 최초 서명 불일치 설치 제한은 해소됐고 전체 실기기 완료를 뜻하지 않는다.

- 2026-11-15 정정: 중복 날짜 확인을 제거하고 최종 확인 직후 모드를 선택한다. 일반 도움은 코레일톡을 실행하고 해당 패키지를 기다린다. Unit 159개 실패/오류/생략 0, debug/release·Lint·androidTest APK 생성 성공. 갤탭의 실제 GPU 합성 요청(역방향 구간·12월 3일)으로 ConfirmPlan → ChooseMode → 코레일톡 실행 → form.guide를 확인했다. 조회·예약은 하지 않았다. 기존 11월 13일 검증은 앱 시작 화면에서의 잘못된 개발용 모형 진입을 검증하지 못했다. 상세 로그와 한계는 2026-11-15 보고서를 따른다.

- 계획: [korail-off-path-recovery](../../../plan/korail-off-path-recovery.md), 근거·예외 표·AI 담당 전달 초안: [조사 보고서](../../../reports/2026-11-13.md).
- Unit: Windows/JBR 25에서 `gradlew.bat :app:testDebugUnitTest`, 151개 실패/오류/생략 0. 날짜 없는 폼에서 이전 날짜 조회 차단, 로그인 대기 예산의 앱 왕복 보존, 미분류/조건 불일치 복구 대기, 예매 실행 후 폼·모르는 화면의 재조작 차단을 확인했다.
- Integration/빌드: `:app:assembleDebug :app:assembleRelease :app:lintDebug :app:assembleDebugAndroidTest` 성공. Lint 오류 0·경고 17·힌트 2. `git diff --check` 통과. 화면-세션 기기 테스트는 미실행이다.
- App(E2E)/기존 설치본 SM-X520: 실제 Gemma GPU의 합성 날짜 5종을 해석·첫 확인까지 관찰했다. 절대 날짜 11월 20일은 홈→달력→결과까지 유지됐다. 내일(14일)은 날짜 없는 수정 폼에서 이전 날짜 20일로 재조회돼 앱 결함을 재현했다. 날짜 미언급 시 모델이 오늘을 채우는 동작도 별도로 확인했다.
- 수정본의 `install -r`는 서명 불일치(`INSTALL_FAILED_UPDATE_INCOMPATIBLE`)로 실패했다. 앱 제거 없이 기존 APK 백업·모델·접근성 설정을 유지했고 기존 서명키를 사용자에게 요청했다. 수정본 실기기·예약 완료·예외 시나리오 회귀는 미검증이다. `connectedDebugAndroidTest`는 갤탭 앱/모델 제거 위험 때문에 실행하지 않았다. `검증 명령 미정의(App(E2E) 코레일톡 자동)`.
- 활성 세션의 `uiautomator dump`가 UiAutomation flags=0x0 등록으로 접근성 서비스를 억제해 SERVICE_LOST를 일으켰다. 이후 진단에 없는 조작 위치·날짜 확인에만 스크린샷을 사용했다. 별도 OCR은 미사용이며 원문 스위치를 껐고 임시 화면 파일을 제거했다. 예약 생성·결제는 실행하지 않았다.

## 개발 하네스

| 계층 | 명령 | 성공 기준 |
|---|---|---|
| Unit | `node --test .agents/hooks/commit-message.test.mjs` | 실패 0, 정상/누락/분류/중복 사례 확인 |
| Integration | `node --test .agents/hooks/finish-check.test.mjs` | 두 어댑터 경로·입출력·형식 보완 순서·진단 기록 확인 |
| 보조 | `node --check .agents/hooks/finish-check.mjs` 및 `git diff --check` | 종료 코드 0 |
| 호스트 발견 | `node .agents/hooks/inspect-codex-hooks.mjs` | 루트 Stop 정의가 발견되고 errors 없음. 신뢰 여부는 별도로 보고 |
| 실제 호스트 E2E | 수동 | /hooks에서 정의 검토·신뢰 후 불완전한 제안에 형식 피드백, 올바른 제안 종료, 이벤트 기록 확인 |

- 테스트는 임시 Git 저장소만 사용하며 실저장소를 커밋하지 않는다.
- 직접 JSON을 전달한 검사와 실제 Claude/Codex Stop 이벤트 전달을 구분한다. 신뢰 설정은 자동 승인하지 않는다.
- 기존 FunctionGemma 평가·튜닝·기기 검증 명령과 결과는 커밋 `86d66c3`에서 확인한다. 해당 명령을 main에서 실행하거나 제품 검증으로 해석하지 않는다.

## 화면 추론 실험 도구

| 계층 | 명령 | 성공 기준 |
|---|---|---|
| Unit | `node --test tools/screen-reasoning/eval.test.mjs` | 실패 0. 명령 문법, 무효·위험·실패 판정, 사례 검사, 백분위, 실행별 집계·입력 대상·중복, make-case→check→score 흐름 |
| Unit(덤프 변환) | Android `:app:testDebugUnitTest`의 `ScreenReasoningInputTest`·`ScreenDumpTest` | 실패 0. 가짜 노드 기준이다 |
| App(E2E) | 수동: 실제 코레일톡에서 `screen-dump`(OCR 포함/미포함) → `make-case` → `check` | 요소 묶음·ID 순서·OCR 배치가 화면과 맞는지 사람이 확인한다. 미검증이면 그렇게 보고한다 |
| Unit(AI 실행) | `node --test tools/screen-reasoning/run-ai.test.mjs` | 실패 0. 인자 검사, 실행 ID, instrument 명령, 성공 판정, 정답 파일 제외, 런타임 버전 읽기 |
| Integration(AI 실행, 기기) | `adb shell am instrument -w -e class com.barohelp.app.ai.ScreenReasoningPromptTest com.barohelp.app.test/androidx.test.runner.AndroidJUnitRunner` | 실패 0. 모델 없이 입력 A/B 변환·따옴표·명령 목록·sr-v3 사실 표시를 본다 |
| App(E2E, AI 실행) | `node tools/screen-reasoning/run-ai.mjs --cases data/screen-reasoning/cases --out artifacts/screen-reasoning/results --run-id <id>` → `eval.mjs check` → `eval.mjs score` | 결과 JSONL 줄 수가 계획한 시도 수와 같고 `run.json`이 생기며 `score`가 표를 낸다. 기기 `files/screen-reasoning/run/`에 사본이 남지 않는다. 정답률은 성공 기준이 아니라 결과로 보고한다 |

- 테스트는 임시 폴더만 쓴다. 사례 파일 위치는 [실험 도구](../guide/screen-reasoning-eval-tools.md)를 따른다(봉인셋은 Git 제외).

## 문서·프로토타입 보관

- 문서의 상대 링크가 현재 파일을 가리키는지, 제외한 실험 경로를 현재 실행 안내로 남기지 않았는지 확인한다.
- 프로토타입의 원본·사본 SHA-256을 `Get-FileHash -Algorithm SHA256 -LiteralPath <파일>`(Windows) 또는 `shasum -a 256 <파일>`(macOS·Linux)로 비교한다. 대소문자는 구분하지 않는다. 기준 해시는 [프로토타입 README](../reference/prototype/README.md)에 기록한다.
- 브라우저에서 HTML이 표시되는 것과 시나리오 상호작용, Android 앱 동작은 각각 별도 검증이다. 원본 해시 일치만으로 화면 동작을 통과 처리하지 않는다.

## 엔진 구현(AI·OCR·음성)

검증 명령 미정의(Unit·Integration). 엔진 담당은 [AI 연결 안내](../guide/ai-integration.md)·[OCR·음성 연결 안내](../guide/ocr-speech-integration.md)의 입출력·실패·취소 의미를 직접 확인하고, PR에 실행한 확인과 측정 조건(기기·OS·엔진/모델 버전)·결과를 적는다. 성능 기준 기기는 S23이다. 앱에 연결한 뒤에는 아래 Android 제품 계층을 따른다.

## Android 제품

현재 범위는 `android/`의 단일 app 모듈과 개발 빌드의 최소 도움 흐름이다. 앱 ID는 `com.barohelp.app`, 런처는 `.MainActivity`다. 아래 명령은 `android/`에서 실행한다.

### 로컬 준비

- Android Studio에서 저장소 전체 대신 `android/`를 프로젝트로 연다.
- SDK Platform 36·Build Tools 36.0.0·Platform Tools가 필요하다. SDK 경로는 Git 제외 `local.properties`의 `sdk.dir` 또는 `ANDROID_HOME`으로 지정한다.
- Gradle Wrapper 9.6.0과 JDK가 필요하다. 로컬 확인 대상은 Android Studio 2026.2의 JBR 25.0.3이다. 터미널 기본 Java가 없는 macOS에서는 명령 앞에 `JAVA_HOME='/Applications/Android Studio.app/Contents/jbr/Contents/Home'`을 붙인다. 다른 OS는 자기 설치 경로를 사용하며 사용자별 절대 경로를 Gradle 파일에 커밋하지 않는다.
- Windows는 `gradlew.bat`를 사용한다. Windows 사용자 빌드는 아래 OCR 검증 기록에서 확인했다. Linux 빌드와 IDE Sync는 별도 미검증이다.

### 계층별 명령

| 계층 | 명령·절차 | 기준과 한계 |
|---|---|---|
| Unit | `./gradlew :app:testDebugUnitTest` | 실패 0. 세션 전이·취소·늦은 응답 폐기·중복 제출·오래된 화면·무진척·이탈·서비스 끊김·제안 검증, 대체 엔진의 성공/실패/지연, 대상 찾기, 진단 허브·파일 writer·HUD. 가짜 화면을 쓰므로 실제 접근성 동작 증거가 아니다. 생략은 [리팩토링 계획](../../../plan/app-resilience-refactor.md) 단계 0의 결함 재현 `@Ignore`(현재 F14)만 허용하며 개수를 보고한다. |
| Integration/빌드 | `./gradlew :app:assembleDebug :app:assembleRelease :app:lintDebug` | APK 생성·Lint 오류 0. SDK/JVM/의존성 통합 확인이며 실제 UI 동작 증거와 구분한다. |
| Integration/화면-세션 | `./gradlew :app:connectedDebugAndroidTest` | 연결된 기기에서 실패 0. 글·대체 음성 요청, 실패 표시, 중단, 입력 글 정리. 모델 없는 에뮬레이터의 대체 해석 구성을 검증한다. 실행 후 앱이 제거될 수 있으며 모델 파일도 삭제될 수 있다. |
| manifest 확인 | SDK의 `apkanalyzer manifest print <APK>`, `apkanalyzer dex packages --defined-only <APK>` | ID/SDK/런처/접근성 서비스 선언 확인. minSdk 24, RECORD_AUDIO와 AndroidX signature permission을 확인한다. ML Kit 전이 의존성에서 합쳐진 INTERNET·ACCESS_NETWORK_STATE의 출처를 확인하고 앱이 직접 추가한 권한과 구분한다. release에 `TestTargetActivity`와 `com.barohelp.app.dev` 클래스(`DiagnosticFileWriter`·`DiagnosticHud` 포함)가 없어야 한다. `apkanalyzer`가 없으면 build-tools의 `dexdump`로 Class descriptor를 확인한다. |
| debug 진단 로그 | [진단 안내](../guide/diagnostics.md)의 `adb exec-out run-as com.barohelp.app ...` | 실패 재현 후 결과 확인으로 Idle이 돼도 `session.end`의 이유 코드·마지막 단계가 파일에 남고, 화면/요청 원문(한글 포함)·대상 밖 패키지 이름이 없어야 한다. 원문 기록 스위치를 켠 경우에는 `raw.` 이벤트에만 요청·모델 원문이 있고 화면/OCR 글자는 없어야 한다. 파일은 저장소에 올리지 않는다. |
| App(E2E) 도움 흐름 | 아래 수동 절차 | 자동화하지 않았다. `adb input`과 화면 캡처로 수행한다. |

```sh
adb devices -l
adb -s emulator-5554 install -r app/build/outputs/apk/debug/app-debug.apk
adb -s emulator-5554 shell am start -W -n com.barohelp.app/.MainActivity
```

여러 기기가 연결되면 확인한 기기 ID로 `-s`를 바꾼다. 아래 기록에 쓴 에뮬레이터는 팀장 PC의 `Capstone_Play_API36`(Android 16 / API 36 / arm64-v8a)이다. 실제 기기 화면·접근성 트리·음성 원문을 외부 도구나 로그로 전송하지 않는다.

### App(E2E) 수동 절차

서비스는 앱의 설정 → 접근성 설정 열기에서 켠다. 에뮬레이터에서 명령으로 켤 때는 먼저 기존 값을 읽어 두고, 끝나면 되돌린다.

```sh
adb -s emulator-5554 shell settings get secure enabled_accessibility_services
adb -s emulator-5554 shell settings put secure enabled_accessibility_services com.barohelp.app/com.barohelp.app.accessibility.BaroAccessibilityService
adb -s emulator-5554 shell settings put secure accessibility_enabled 1
```

1. 앱의 ‘테스트 화면 열기’ → B·초록 점·말풍선 확인 → B → 투명 패널 뒤로 테스트 화면이 보임 → 눌러서 말하기(대체 음성) → 네, 맞아요 → 승객 질문 답변(말하지 않은 시간은 묻지 않음) → 조건 확인 → 네, 맞아요. 테스트 화면에서는 시간 고르기 안내가 나오면 시간 버튼을 직접 누른다.
2. 대신 해주세요: 강조·손가락 표시가 버튼과 일치하고 체크리스트가 한 단계씩 진행해 조회 결과와 완료 카드에 도달한다. 확인 후 B가 돌아온다.
3. 알려주세요: 어두운 막 아래의 강조된 곳을 직접 누르면 다음 단계로 넘어가고 단계 표시가 바뀐다.
4. B를 끌어 옮기면 가까운 가장자리에 붙고, 옮긴 위치에서 눌러도 패널이 열린다.
5. 대신 하기 중 멈추기 → 토스트 뒤 B 복귀·이후 탭 없음. 안내 중 홈 이동 → ‘화면을 기다리고 있어요’ → 최근 앱으로 복귀 → 안내 재개. 안내 중 회전 → 강조가 새 위치로 이동. 진행 중 서비스 해제 → 오버레이 창 제거.

- 터치 좌표는 레이아웃에 따라 바뀌므로 화면 캡처로 확인한다.
- 접근성 설정은 재설치 직후 켜면 풀린 사례가 있어, 설치 후 몇 초 기다렸다가 켜고 `dumpsys accessibility`의 Bound services로 확인한다. 정확한 원인은 확인하지 못했다.
- `HelpFlowTest` 첫 사례는 서비스가 꺼진 상태와 켜진 상태에서 판정이 다르다. 아래 기록은 꺼진 상태 결과다.

### 에뮬레이터 빠른 부팅

팀장 PC의 `Capstone_Play_API36`은 스냅샷 `default_boot`에서 복원된다. 이전 스냅샷에 다른 앱(`com.cvd.sling`)이 전면인 상태로 저장돼 부팅마다 그 앱이 보였다. 2026-11-02 홈 화면 상태로 다시 저장했다(본 앱 debug 설치·접근성 꺼짐 상태 포함). `-no-snapshot-save`로 실행하면 종료 시 그 실행의 설치·설정 변경이 사라지고 저장 상태로 돌아간다. 원하는 상태를 유지하려면 `adb emu avd snapshot save default_boot`로 저장한다.

### 현재 검증 기록

2026-11-02, macOS arm64 / JBR 25.0.3 / API 36 에뮬레이터에서 다음을 확인했다.

- Unit 40개 통과, `HelpFlowTest` 5개 통과(서비스 꺼짐). `:app:assembleDebug :app:assembleRelease :app:lintDebug` 종료 코드 0.
- Lint는 오류 0·경고 10개다. 버전/SDK 갱신 권고 9개는 API 36 기준 버전 고정에 따른 잔여 항목이며, `DataExtractionRules` 1개는 후속 저장 기능 도입 시 검토한다. 경고를 숨기는 설정은 추가하지 않았다.
- manifest: debug·release 모두 minSdk 23 / targetSdk 36, 접근성 서비스 선언. 사용 권한은 AndroidX의 앱 전용 signature permission 1개다. `com.barohelp.app.dev` 클래스는 debug에만 있고 release에는 0개다. release APK는 미서명 빌드 확인만 했고 설치·실행하지 않았다.
- App(E2E) 위 1~5를 수행하고 캡처로 결과를 확인했다. 기기에서 요청은 대체 음성으로 넣었고, 글 입력·예시 문장은 `HelpFlowTest`로 확인했다. 앱 설정 화면 표시, 입력 글의 회전 유지, 말하는 중 ‘다 말했어요’도 확인했다. 코드 정리 후에는 대신 하기 완료, 멈추기, 안내 시작과 이탈·복귀, 서비스 해제를 다시 수행했다. 안내 모드 끝까지 진행, B 드래그, 안내 중 회전은 정리 전 빌드의 결과다.
- 구현 중 실제 실행에서 발견해 고친 문제: 글자 노드가 클릭 불가여서 대상을 못 찾음, 이벤트 없는 텍스트 변경을 캐시 때문에 못 읽어 무진척 오판, 창 전환 중 빈 관찰로 안내가 실패함. 빈 관찰 실패는 재현이 드물어 수정 후 같은 실패가 없었다는 관찰만 있다.

미검증: 외부 앱, S23 등 실기기, API 23~35·37, 화면 잠금 중 동작, 프로세스 강제 종료 후 복구, 글자 확대, TalkBack 병행, 개발 시나리오 선택 조작, 시스템 설정 UI로 서비스 켜기(접근성 설정 화면 진입 포함), 대용량 화면의 주기 읽기 비용, 대체 엔진 시간 초과의 기기 확인(Unit만), 가로 화면의 카드 배치 품질, 키보드가 올라온 패널 배치, 시각 비교는 프로토타입 소스와 캡처 대조이며 픽셀 단위 일치가 아니다.

실제 음성·OCR·AI의 성능은 후속 작업에서 지원 기기로 검증한다. 실행하지 않은 계층은 사유와 함께 미검증으로 남긴다. 프로토타입 시연이나 과거 실험 결과를 제품 APK 검증으로 기록하지 않는다.


### 2026-11-04 새 엔진 계약·주입 준비 검증

`feat/request-interpretation-contract`에서 해석·OCR·TTS 계약과 대체 구현·주입만 추가했다. 기존 세션은 아직 `AssistantEngine`을 사용한다.

- Unit: `:app:testDebugUnitTest` 49개 통과(기존 40 + 새 해석/TTS 대체 엔진 9), 실패/오류/생략 0. 새 해석은 지정 응답만 반환하며 실제 자연어·날짜 해석이나 조건 병합을 검증한 결과가 아니다.
- Integration: `:app:assembleDebug :app:assembleRelease :app:lintDebug :app:assembleDebugAndroidTest` 종료 코드 0. Lint 오류 0·경고 10개로 기존과 같다. 실행 시 앞서 안내한 JBR의 JAVA_HOME과 로컬 SDK의 ANDROID_HOME을 지정했다.
- 화면/구성 연결: API 36 에뮬레이터 `emulator-5554`에서 `:app:connectedDebugAndroidTest` 8개 통과(기존 HelpFlowTest 5 + EngineComponentsTest 3), 실패/오류/생략 0. 새 테스트는 합성 Bitmap만 사용해 debug 주입·입력 이미지 미해제·frameId/좌표 보존·실패/취소를 확인한다. 실제 OCR·발화·코레일톡 검증이 아니다.
- APK 확인: `apkanalyzer`로 양쪽 manifest의 민감 권한 추가 없음과 release DEX에 `com.barohelp.app.dev` 없음 확인. debug에는 개발 패키지가 있다. 의존성·SDK·권한·지원 패키지는 바꾸지 않았다.
- App(E2E): 서비스·오버레이 수동 흐름은 이번에 재실행하지 않았다. 새 소비부는 없고 현행 화면 회귀는 위 기기 테스트로 확인했다. 실제 엔진·코레일톡·S23 검증은 후속이다.
- `git diff --check`와 갱신 문서 상대 링크·후행 공백을 확인한다. 새 계약 구현 완료를 전체 반영 계획 완료로 기록하지 않는다.


### 2026-11-05 조건 수집 세션·앱 규칙 전환 검증

`feat/trip-condition-session`에서 새 요청 해석 계약을 세션에 연결하고 기존 `AssistantEngine`을 제거했다. 필수 조건 질문·기본값 확인·수정과 테스트 화면 전용 앱 규칙을 연결했다. [이번 계획](../../../plan/archive/trip-condition-session.md)의 범위이며 실제 코레일톡 데모 완료가 아니다.

- Unit: `:app:testDebugUnitTest` 50개 통과, 실패/오류/생략 0. 세션 24·조건 정책 8·테스트 화면 규칙 3·대체 STT 3·대체 해석/TTS 9·관찰 3이다. 이전 결합 계약 테스트를 새 세션/규칙 테스트로 교체했다. 미해결/누락/지원 밖 조건, 수정과 기존 조건 전달, null/명시 무관, 원본과 기본값 사본, 09:30 하한·오늘 현재 시각·날짜 변경, 안내 클릭 0회·정상 실행 중 AI 미호출·최신 화면·중단/실패를 확인한다. 즉시 STT 확정 뒤 중단 테스트가 실패하는 것을 확인하고 작업 참조를 시작 전에 배정하도록 보완한 후 전체 재실행했다.
- Integration: `:app:assembleDebug :app:assembleRelease :app:lintDebug :app:assembleDebugAndroidTest` 성공. Lint 오류 0·경고 10개로 기존과 같다. 의존성·SDK·권한·허용 대상 목록은 변경하지 않았다. `apkanalyzer`로 release에 개발 패키지와 기존 결합 엔진 클래스가 없고 권한이 앱 전용 signature permission 1개뿐임을 확인했다. release 설치/실행은 미검증이다.
- 화면/구성 연결: API 36 `Capstone_Play_API36`에서 `:app:connectedDebugAndroidTest` 10개 통과, 실패/오류/생략 0. HelpFlowTest 7개(조건 수정·시간 무관·기본값 표시·질문 글 답변 포함)와 EngineComponentsTest 3개다. 첫 실행은 연결 기기 없음으로 실패했고 기존 AVD를 부팅한 후 재실행했다.
- App(E2E): 같은 에뮬레이터에서 글 예시 → 앱 질문(09:00 이후·어른 1명) → 기본값 표시/최종 확인 → 두 모드를 확인했다. 자동 수행은 직접 조작 없이 부산·09:00·1명 조회 결과와 완료 카드에 도달했다. 안내는 초기화한 테스트 화면에서 부산·09:00·조회하기를 `adb input`으로 직접 눌러 강조/단계 변경과 결과/완료 카드를 캡처로 확인했다. 이미 같은 조건의 결과에 있을 때 즉시 완료하는 것도 관찰했다.
- 수동 검증 초기에는 진행 중 `uiautomator dump` 이후 서비스 해제 실패 카드가 나타났다. 해당 덤프를 제외하고 입력·화면 캡처만 사용한 두 모드는 통과했다. 도구 영향 여부를 단정해 앱을 수정하지 않았다. 기존 접근성 설정을 복원하고 이번에 실행한 AVD를 종료했다. 화면 캡처는 팀 소유 합성 테스트 화면만이며 저장소에 추가하지 않았다.
- 현재 한계: 실제 모델/STT·OCR·TTS 소비부, 코레일톡 규칙/실제 역 대조/날짜·유형별 인원·열차·좌석 선택, 예매 이후 결제 직전 정지, S23 실기기는 미검증이다. 조회 하한 계산은 Unit으로 확인했으며 실제 후보 필터에 연결한 결과가 아니다. 개발용 응답표의 고정 구간/다음날과 정해진 답변을 실제 자연어 해석으로 기록하지 않는다. `검증 명령 미정의(App(E2E) 자동 코레일톡 정상 흐름)`.

### 2026-11-06 코레일톡 규칙·엔진 소비부 검증

`feat/korail-engine-integration(seojin)`. [구현 계획](../../../plan/archive/korail-engine-integration.md), [담당자 연결 안내](../guide/engine-handoff.md), [수동 관찰/승인 기록](../reference/korail-flow-observation.md)을 함께 본다. 아래 계층을 합쳐 실제 네 엔진의 전체 자동 예약 성공이라고 표현하지 않는다.

- Unit: `:app:testDebugUnitTest` 76개 통과, 실패/오류/생략 0. 새 요청/재질문·안내 재판정·사용자 직접 로그인 중 양 모드 클릭 0회·일시 빈 창·원본 보존·시간 하한·OCR 프레임/창/범위·카드 실제 역/판매 상태/선택 순서·별도 OCR 배지/번호·좌석 checked/인원/선호·새 예약 흐름 완료/중복 예매 금지·TTS 취소를 검증한다. 합성 노드/OCR이므로 실제 인식 성능/모든 레이아웃 증거가 아니다.
- Integration: `:app:assembleDebug :app:assembleRelease :app:lintDebug :app:assembleDebugAndroidTest` 성공. Lint 오류 0·경고 13개. minSdk 23에서 canPerformGestures(API 24+)/canTakeScreenshot(API 30+) 속성이 쓰이지 않는다는 경고 2개와 의존성/SDK/저장 정책 경고가 남아 있다. 숨기는 설정은 추가하지 않았다. 캡처는 API 30+로 검사하고 낮은 버전은 미지원으로 처리한다.
- 기기 연결 회귀: `ANDROID_SERIAL=emulator-5554 ./gradlew :app:connectedDebugAndroidTest`로 API 36 Capstone_Play_API36에서 10개 통과·명시 실행 전용 1개 생략, 실패/오류 0. 실기기 상태와 분리했다. 기존 조건 수집/수정/음성 대체/UI/주입 회귀다.
- 명시 창 캡처 점검: `KorailDeviceProbeTest`에 `-e korailProbe true`를 주고 SM-X520/API 36의 코레일톡에서 본 앱의 허용 창·노드·기하와 캡처/OCR frameId 연결을 확인했다(1개 통과). 대체 OCR의 빈 줄 응답이며 ML Kit 인식 성공이 아니다. 캡처 소비부는 API 36 에뮬레이터에서 `-e ownScreenProbe true`로 자체 테스트 화면의 창 캡처·픽셀 지문 재확인·정지 화면 버전 유지를 별도 확인했다(1개 통과). 최종 변경의 코레일톡 전체 실기기 검증으로 대신하지 않는다.
- 위 명시 테스트는 접근성 서비스가 테스트 프로세스 시작 후 연결돼야 한다. 초기 두 번은 연결 대기 8초 초과로 실패했다. UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES를 사용하고 테스트 시작 후 서비스를 다시 연결해 통과했다. 일반 UiAutomation은 기본적으로 접근성 서비스를 억제하므로 진행 중 uiautomator dump를 섞지 않는다([공식 문서](https://developer.android.com/reference/android/app/UiAutomation#FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)).
- APK: `apkanalyzer`로 release 개발 패키지 없음 확인. 권한은 앱 전용 signature permission과 이번에 추가한 RECORD_AUDIO다. 실제/대체 여부를 speechRequiresMicrophone으로 구분해 대체/미연결 구성에서는 권한을 요청하지 않는다. 실제 STT를 붙인 권한 허용/거부·실제 발화 중단은 아직 미검증이다.
- App(E2E)/실기기: SM-X520/API 36에서 본 앱의 B/접근성/ACTION_CLICK·검색 입력과 역·날짜·시각 변경/조회 옵션을 점검했다. 발견한 빈 창, 입력란과 검색 결과의 동일 문구, 클릭 불가 selected radio, 옵션 닫기 뒤 노드 1개의 로딩을 기록하고 각 원인에 맞춰 보완했다. 최종 로딩 상태의 긍정 대조 보완과 이후 좌석/예매 규칙은 Unit으로 확인했으며 그 최종 APK의 전체 흐름을 실기기에서 재실행하지 않았다.
- 별도 수동 관찰: 팀장 승인 조건으로 좌석 선택→예매 1회→사용자 직접 로그인→예약 완료 팝업을 확인했다. 팀장은 팝업에서 종료하고 결제/장바구니 버튼을 자동으로 누르지 않도록 확정했다. 승인한 테스트 예약 한 건은 취소 확인 후 빈 장바구니/대상 카드 없음/예약취소 버튼 0개로 정리했다. 결제는 없었다. 앱 OCR/자동 선택으로 수행한 예매 결과가 아니다.
- 기기 분리 후: 최종 변경은 로컬에서 마무리했으므로 갤탭에 남은 APK는 중간 검증 빌드다. 다시 연결할 때 최종 APK를 재설치한다. 이번 검증용 에뮬레이터는 종료하며 기기 화면·접근성 원본/개인정보는 저장소에 추가하지 않는다.

남은 검증: 실제 AI/ML Kit/STT/TTS 구현·의존성·자산 연결, 최종 APK의 코레일톡 양 모드 전체 리허설, S23 성능·휴대전화 화면, API 30~33 숨김/자르기 경로, 다양한 열차/객실·다인원/여러 호차·권한·실제 음성/취소. `검증 명령 미정의(App(E2E) 자동 코레일톡 정상 흐름)`. 실행하지 않은 항목은 통과로 간주하지 않는다.

- review에서 TTS 취소 완료 전에 STT 수집이 시작될 수 있는 순서 경계를 발견해, 이전 재생의 cancelAndJoin 뒤에만 인식을 수집하도록 보완했다. 늦게 예약된 이전 문장도 현재 상태와 대조한다. 취소 정리가 지연되는 모의 엔진으로 중단 완료→인식 시작 순서를 확인하고 해당 Unit/기기 회귀를 재실행했다.

### 2026-11-06 플로팅 버튼과 표시 이름
- `:app:testDebugUnitTest` 76개 실패 0, `:app:assembleDebug :app:assembleRelease :app:lintDebug` 성공.
- 갤탭 SM-X520에 debug APK 업데이트 설치. 런처 라벨 리소스·시작 화면·접근성 서비스 이름을 Baro Help로 통일했다.
- 시작 화면에서 B 끄기/켜기, 프로세스 강제 종료 후 꺼짐 선호 유지 확인. 강제 종료로 OS가 접근성 서비스를 해제하여 테스트 전 활성 상태로 복원했다.
- 홈 화면에서 앱 소유 가시 ACCESSIBILITY_OVERLAY 창 수 1 → 0 → 1 확인. UIAutomator 기본 트리에는 해당 창이 빠져 WindowManager의 타입/소유 패키지/가시 상태로 확인했다.
- 플로팅 창 자동 E2E 명령은 미정의다. 이번 검증은 adb를 이용한 실기기 수동 검증이며 코레일톡 전체 실행 검증을 추가로 수행한 것은 아니다.

### 2026-11-06 인원 적용과 전환 관찰 수정
- Unit 78개 실패/오류/생략 0, debug/release 빌드·lintDebug 성공.
- 설명 전용 비조작 단일 노드와 실제 텍스트/클릭/입력/스크롤/선택 상태 노드를 구분하는 회귀 검증 추가.
- 인원 대조 뒤 적용 버튼 스크롤 탐색, 행이 가려진 뒤 적용, 실제 승객 구성 대조 및 reset 검증 추가.
- SM-X520 자동 수행: B → 경로 1명 → 인원 대조 → 화면 밖 적용 버튼 탐색 → 조회 복귀 → 조회/필터 → OCR 미연결 안내. 임시 상세 진단은 제거했으며 화면/음성 원문을 진단 로그에 남기지 않았다.
- 코레일톡 전체 자동 E2E 명령 미정의. 실제 OCR 이후 전체 흐름·예약·결제는 이번에 검증하지 않았다.

- 안내 모드: B → 어른 1명 요청 → 인원 창에서 경로 감소·어른 증가·선택 완료를 직접 조작 → 조회 화면 복귀와 다음 열차 조회 안내 확인. 초기 점검의 성급한 좌표 입력으로 중단 버튼을 누른 것은 점검 절차 오류로 구분했다. 임시 상태 이름 진단도 최종 코드에서 제거했다.

### 2026-11-06 화면 문구 정리
- 사용자 지정 4건: 시작/설정/패널의 개발용 배너 제거, 시간·승객 질문의 부가 설명 제거, 자동 수행 설명의 테스트 화면 제한 문장 제거.
- 질문·선택지·지원 조건·대체 엔진 동작은 유지한다. 다른 문구 후보는 사용자 검토 전까지 변경하지 않는다.
- Unit 78개 실패/오류/생략 0, debug/release 빌드·lintDebug 성공. 무선 ADB로 SM-X520에 업데이트 설치 후 시작 화면의 배너 제거 확인.
- 질문/모드 화면은 소스와 기존 Unit으로 확인했으며 이번에 전체 화면 E2E는 재실행하지 않았다.
- 문구 표시만 바뀌어 코드맵·소유권·엔진 계약·아키텍처 설명은 그대로다. 과거 계획의 배너 표시는 당시 기록으로 보존한다.

### 2026-11-07 추가 문구 후보 반영
- 사용자가 승인한 후보 반영: 완료 제목을 ‘완료했어요’, 요청 확인 라벨을 ‘요청 확인’, 지원 앱 힌트를 ‘도움을 받을 수 있는 앱이에요’로 변경했다.
- 시작 인사와 코레일톡 단계의 반복 설명, 조건을 임의로 바꾸지 않는다는 문장을 제거했다. 빈 단계 설명은 오버레이에서 공간을 차지하지 않는다.
- OCR 실패 문구는 ‘열차 정보를 읽지 못했어요.’로 줄였고 Baro Help 뒤의 조사를 수정했다. OCR 연결 상태와 동작은 그대로다.
- Unit 78개 실패/오류/생략 0, debug/release 빌드·lintDebug 성공. 갤탭에 무선 ADB로 업데이트 설치했다. 화면별 수동 확인과 전체 코레일톡 흐름은 이번에 재실행하지 않았다.
- 표시 문구만 변경했으므로 엔진 계약·지원 범위·코드맵과 소유권 문서는 갱신하지 않는다.

### 2026-11-07 승객 직접 입력과 최종 확인 화면
- 최종 사용자 요청: 승객 질문의 어른·경로 증감 입력은 유지한다. 확인 화면은 핵심 요약과 기존 수정/확인만 두며 승객 수 변경·세부 조건 보기 버튼 및 전용 분기를 제거했다. 기본값은 실행 조건에 유지한다.
- Unit 83개 실패/오류/생략 0. 승객 직접 입력과 유효 범위/원본 보존, 핵심 요약, 양 모드 미분류→빈 관찰→정상 복원, 갱신 노이즈에도 대기 마감 유지, 중단 및 명시적 실패 즉시 종료 검증.
- debug/release 빌드·lintDebug·androidTest APK 빌드 성공.
- API 36 에뮬레이터 connectedDebugAndroidTest: 10개 통과, 명시 프로브 1개 의도된 생략, 실패/오류 0. 합계 9명 경계와 최종 확인의 추가 버튼 부재를 검증했다.
- SM-X520 무선 ADB 업데이트 설치. 접근성 트리에서 추가 버튼 부재 확인. 조회·옵션 적용 후 본 앱의 실패 본문에서 ‘열차 정보를 읽지 못했어요.’를 확인했고 미분류 오류는 없었다. 스크린샷 사용 없음.
- 이번 실기기에서 동일 미분류 분기가 매번 재현되는 것은 아니므로, 2개 노드 뒤 정상 복원의 시간 순서/노이즈/상한/중단은 합성 회귀 테스트 결과로 구분한다.
- 코레일톡 전체 자동 E2E 명령 미정의. 실제 AI/OCR 이후 예약·결제는 이번 범위가 아니다.

### 2026-11-07 안내 옵션 단계 수정
- Unit 85개 실패/오류/생략 0. 같은 옵션 화면을 반복 관찰해도 사용자 조작 전에 다음 탭으로 진행하지 않는지, 조회 옵션의 두 토글이 모두 읽힐 때까지 기다리는지 검증했다.
- debug/release 빌드·lintDebug 성공. 일반 엔진 구성과 계약은 유지한다.
- 이번 정리 후 실기기 안내 전체 흐름은 재검증하지 않았다. OCR 이후 코레일톡 전체 자동 E2E 명령 미정의.
- 코드맵의 공개 심볼·엔진 계약·아키텍처 계층에는 변경이 없어 별도 갱신하지 않는다. 옵션 단계의 소유권 경계와 오류 근거만 edges/오류 보고에 반영했다.


### 2026-11-08 엔진 연결 전 앱 소비부 보완

- Unit `:app:testDebugUnitTest`: 92개 통과, 실패/오류/생략 0. 기존 85개에 시각/역명 결합 OCR·불확실 카드, OCR 유효 시간 경계/잘못된 설정, TTS 실패/시간 초과/취소·세션별 알림·완료/실패 발화 7개를 추가했다. 원본 OCR·좌표, 미확정 앞 카드 거부, 화면 검증과 실제 발화 중단 대기 회귀를 유지했다.
- Integration `:app:assembleDebug :app:assembleRelease :app:lintDebug :app:assembleDebugAndroidTest` 성공. 새 엔진 의존성·권한·모델 자산은 추가하지 않았다.
- API 36 Capstone_Play_API36 에뮬레이터에서 `ANDROID_SERIAL=emulator-5554 :app:connectedDebugAndroidTest`: 10개 통과, 명시 프로브 1개 생략, 실패/오류 0. 대체 엔진 테스트는 팩토리의 고정 응답을 단정하지 않고 대체 구현을 직접 생성한다. HelpFlowTest는 계속 대체 구성 전용이다.
- 갤탭의 앱 설치/데이터는 변경하지 않았으며 이번 검증용 에뮬레이터는 스냅샷 저장 없이 종료했다. 스크린샷과 실제 예약 생성은 없었다.
- App(E2E) 실제 코레일톡/ML Kit·AI·STT·TTS 전체 흐름과 실제 토스트/발화는 미검증. `검증 명령 미정의(App(E2E) 자동 코레일톡 정상 흐름)`. 실제 성능에 맞춘 시간값은 엔진 전달 후 결정한다.
- review: 화면 지문·frameId·이미지 수명/취소, AI 원본 조건, 예약 완료 정지와 조작 주체를 유지하는지 점검했다. 추가 수정 발견 없음.
- 문서 역방향 매핑에 따라 코드맵·edges·OCR/음성 연결 안내·엔진 인계·개요·기술 방향·아키텍처를 갱신했다. AI 해석 계약의 필드·기본값·정책은 바꾸지 않아 AI 계약 문서는 유지했다.


### 2026-11-08 조회 스크롤 판별·유한 읽기 재시도

- 근거: SM-X520에서 실제 조회 결과가 남아 있지만 스크롤로 ‘출발 빠른 순’/‘가는날’이 사라졌고, 앱 로그 results=false 및 Failed의 ‘현재 코레일톡 화면을 확인하지 못했어요.’를 확인했다. 사용자 허락으로 본 화면 캡처는 확인 후 삭제했다.
- Unit 101개 통과(실패/오류/생략 0). 기존 92개에 조회 스크롤/검증 맥락 폐기/날짜·정렬 재검사/미연결 구분 5개와 양 모드 OCR 재시도 회복·횟수/중단·복구 마감·미연결 호출 1회 검증 4개를 추가했다. 화면 지문·원본 보존·클릭/예매 무재시도 회귀 유지.
- debug/release 빌드·lintDebug·androidTest APK 빌드 성공. API 36 에뮬레이터 connectedDebugAndroidTest는 10개 통과·명시 프로브 1개 생략, 실패/오류 0. 스냅샷 저장 없이 종료했다.
- review: 조회 검증은 동일 창/조건에 한정하고 헤더 재등장 시 재검사한다. 날짜/정렬 검증과 후보의 실제 구간·시각/판매 상태 대조를 생략하지 않는다. 엔진 계약은 불변이며 읽기 복구만 반복한다. 추가 수정 발견 없음.
- App(E2E): 최종 APK는 갤탭에 배포하지 않았으며 실제 엔진/코레일톡 전체 흐름은 미검증이다. `검증 명령 미정의(App(E2E) 자동 코레일톡 정상 흐름)`. 기본 OCR 호출 상한과 첫 실패 뒤의 복구 마감은 구분한다.
- 역방향 매핑에 따라 코드맵·edges·연결 안내·OCR/음성 안내·개요·기술 방향·아키텍처를 갱신했다. AI 자료형·정책은 불변이므로 AI 계약 문서는 유지했다.


### 2026-11-08 진단 로그·HUD(리팩토링 단계 0·1)

- 계획: [app-resilience-refactor](../../../plan/app-resilience-refactor.md) 단계 0(F09/F14/F03 결함 재현)과 단계 1(F01/F02/F15 진단 이벤트·파일·HUD). 재시도/대기 정책·규칙 동작은 바꾸지 않았다.
- 단계 0: 세 재현 테스트는 `@Ignore`를 뺀 상태에서 모두 실패했다. F03은 `Failed(UNSUPPORTED_REQUEST, "전환 중")`로 이전 미분류 사유가 첫 OCR 마감에 재사용됐다. 다시 `@Ignore`로 둔다.
- Unit `:app:testDebugUnitTest`: 116개, 실패/오류 0, 생략 3(위 재현분). 기존 101개 유지. 3회 재실행 결과 같음. 세션 재시도 번호/상한 설정 반영·결과 확인 뒤 마지막 종료 보존·seq 연속·Thinking 반복 기록·원문 sentinel 미기록·회복 후 표시 초기화, writer JSONL/회전·용량·기간/저장 실패 1회 알림/큐 포화 유실 요약/중단 세션 표식, HUD 문구를 검증했다.
- Integration `:app:assembleDebug :app:assembleRelease :app:lintDebug :app:assembleDebugAndroidTest` 성공. Lint 오류 0, 경고 14개는 모두 기존 코드 위치다.
- APK: release DEX(dexdump)에 `DiagnosticFileWriter`·`DiagnosticHud`·대체 엔진·`TestTargetActivity`가 없다. 기록하지 않는 `SessionDiagnostics`와 빈 HUD 자리는 포함된다(사용자 결정). 권한은 기존 RECORD_AUDIO와 앱 전용 signature permission뿐이다.
- 기기(SM-X520/API 36, 무선 ADB, 사용자 승인 후 debug APK `install -r`): 접근성 서비스는 설치 뒤에도 켜진 상태로 연결됐다. 테스트 화면에서 패널 HUD(`요청 확인 중`)·오버레이 HUD(`사용자 조작 기다림 · testtarget.guide`)를 확인했다. 홈으로 이탈하면 `대상 화면 기다림 · x/60.0초 · TARGET_LEFT`, 60초 뒤 실패 카드에 `직전 종료 FAILED · TARGET_WAIT_TIMEOUT`가 표시됐다. 결과 확인 후 Idle에서도 파일에 `session.end`(TARGET_WAIT_TIMEOUT, WAIT_TARGET)·`result.confirmed`가 남았고 heartbeat가 약 10초 간격이었다. 파일에 한글·요청 글·패키지 이름이 없음을 확인했다. 확인용 화면 캡처는 로컬 임시 파일로만 보고 저장소에 넣지 않았다.
- 미실행: `connectedDebugAndroidTest`(테스트용 에뮬레이터 없음, 갤탭 미사용), 코레일톡 OCR 재시도 경로·프로세스 재시작 `session.abandoned`·저장 실패의 실기기 확인, release APK 설치 확인. `검증 명령 미정의(App(E2E) 자동 코레일톡 정상 흐름)`.
- review: 재시도 끝 성공 뒤 이전 이유 코드가 HUD에 남는 문제와 캡처 취소 시 원인 기록 누락을 발견해 수정했고, Unit·빌드 계층을 재실행했다.


### 2026-11-08 재시도·대기 재설계(리팩토링 단계 2)

- 범위: F03(전환 대기가 첫 OCR을 자름)·F04(일시 실패의 즉시 종료)·F05(관찰 없음 이유·대상 고정)·F06(모드별 이탈 처리 차이)·F17(단계 상한의 노이즈 소모). 새 상태 `Recovering`과 다시 확인(`resumeRecovery`)을 앱 패널·오버레이·음성에 연결했다.
- Unit `:app:testDebugUnitTest`: 120개, 실패/오류 0, 생략 2(F09/F14 재현). F03 재현 테스트는 해제 후 통과한다. 정책 변경으로 기대값이 바뀐 기존 테스트 7개를 새 정책에 맞췄다: 대상 대기 시간 초과·안정화 소진·읽기 재시도 소진·느린 OCR·무진척·전달 실패·진단 종료 보존. 다른 앱 복귀 계속하기 확인, 자사 패널/전환 공백 비이탈, 허용된 다른 대상 앱 이탈 판정, 화면 노이즈 상한, 도움 중 날짜 경과 재질문, 결과 미확인 재전송 차단·늦은 결과 수용을 추가했다. 2회 재실행 결과 같음.
- Integration `:app:assembleDebug :app:assembleRelease :app:lintDebug :app:assembleDebugAndroidTest` 성공. Lint 오류 0, 경고 14개(기존 위치).
- 기기(SM-X520, debug APK 재설치): 테스트 화면 안내 중 홈으로 이탈 → 60초 뒤 실패 대신 복구 대기 카드(`도움 받던 화면으로 돌아와 주세요`, 다시 확인/그만하기, 배경을 어둡게 덮지 않음)·HUD `복구 대기(사용자 선택) · TARGET_WAIT_TIMEOUT` 확인. 최근 앱에서 테스트 화면으로 돌아오자 같은 요청으로 안내가 자동 재개됐다(`recovery.resume by AUTO`). 로그에 한글·요청 글 없음. 기기 화면이 꺼진 첫 시도는 입력이 전달되지 않아 다시 수행했다.
- 미실행: 자동 수행의 다른 앱 복귀 계속하기·결과 미확인·OCR 재시도 소진의 실기기 확인, 코레일톡 화면, `connectedDebugAndroidTest`(테스트용 에뮬레이터 없음). `검증 명령 미정의(App(E2E) 자동 코레일톡 정상 흐름)`.
- 정책값(추가 5회·2초·90초, 전환 0.5초·15초, 조작 확인 15초, 대상 대기 60초)은 계획의 초깃값 제안이며 실측 결정이 아니다.


### 2026-11-08 판단·확정 분리(리팩토링 단계 3)

- 범위: F09(평가 반복으로 탐색 횟수 소비)·F10(버린 판단의 상태 변경)·예매 실행 추적. `HelpFlowRules.commit`과 `HelpStep.onExecuted`를 추가하고 `KorailFlowRules` 진행 상태를 판단 사본·확정본으로 나눴다.
- Unit `:app:testDebugUnitTest`: 123개, 실패/오류 0, 생략 1(F14 재현). F09 재현 테스트는 해제 후 통과한다(확정 없이 21회·버전만 바꾼 21회 판단 모두 같은 다음 열차 확인). 코레일톡 규칙 테스트는 실행한 단계를 명시적으로 확정하도록 바꿨다. 예매 제안만으로는 재제안·완료 불인정, 실행 후 결과 없는 좌석 화면 재예매 거부, 제안만 한 열차 선택의 좌석 맥락 불사용, 세션의 수락/전달/안내 관찰 확정 시점을 추가했다. 재실행 결과 같음.
- Integration `:app:assembleDebug :app:assembleRelease :app:lintDebug :app:assembleDebugAndroidTest` 성공. Lint 오류 0, 경고 14개(기존 위치).
- 기기(SM-X520, debug APK 재설치): 테스트 화면 자동 수행 전체 흐름이 완료 카드까지 진행했다. 로그상 조작 3건은 각각 전달 직후, 완료 판단은 수락 시 확정됐다. 원문 없음. 테스트 화면 규칙은 상태가 없어 코레일톡 확정 경로의 실기기 증거는 아니다.
- 미실행: 코레일톡 화면의 안내/자동 수행 확정 경로, `connectedDebugAndroidTest`(테스트용 에뮬레이터 없음). `검증 명령 미정의(App(E2E) 자동 코레일톡 정상 흐름)`.


### 2026-11-08 스크롤·후보 대조와 개발 재현 보완(리팩토링 단계 4·7)

- 단계 4 범위: F14(객실 운임 결합), F13(빠른 스크롤 카드 누락), F12(스크롤 후 정지 확인), F15(반복해도 해결되지 않는 캡처 거부 구분). F11은 새 조회·조건 변경·헤더 재검사 무효화(단계 3 기록)에 페이지 겹침 기록 초기화를 더했다. F16(프레임별 캡처 시각 소유권)은 미실행이다.
- 단계 7 범위: F24 날짜 미정 대체 응답(`NO_DATE` 표식·내일/모레 답변), F28 문서 정리(라이브 데모 계획의 과거 표기 현재 상태 메모, 코드맵 권한 설명). §12의 debug 수동 선택 인계 경계는 구현하지 않았다. 코레일톡 규칙 진행 상태에 넣으려면 main 쪽 연결점이 필요해 ‘release에 경계·구현 없음’ 조건과 충돌하며, 계획도 ‘필요하면’으로 둔 항목이다. 조회→선택→좌석→로그인→완료 합성 테스트 화면도 이번에 추가하지 않았다.
- Unit `:app:testDebugUnitTest`: 126개, 실패/오류/생략 0. F14 재현 해제·반대 경우·한 줄 OCR·세로 배치, 스크롤 겹침 없음/있음, 날짜 미정 대체 응답을 추가했다.
- Integration `:app:assembleDebug :app:assembleRelease :app:lintDebug :app:assembleDebugAndroidTest` 성공. Lint 오류 0, 경고 14개(기존 위치).
- 기기: 토큰 절약 요청에 따라 단계 4·7은 기기 검증을 생략했다. 바뀐 경로(스크롤 정지 대기·후보 대조·캡처 거부)는 코레일톡 화면에서만 나타나 테스트 화면으로 확인할 수 없다. 대체 응답표는 Unit으로만 확인했다.
- 미실행: 코레일톡 스크롤·객실 레이아웃 실측, `connectedDebugAndroidTest`. `검증 명령 미정의(App(E2E) 자동 코레일톡 정상 흐름)`.


### 2026-11-09 달력 전환 중 즉시 종료 수정(F29)

- 근거: SM-X520 로그에서 달력(196·197 노드) 뒤 79 노드 관찰을 달력으로 판정해 `DATE_UNAVAILABLE`로 종료했고, 2초 뒤 조회 입력 화면(102 노드)이었다. 화면 글자는 기록하지 않아 79 노드의 실제 항목은 미확인이다.
- Unit `:app:testDebugUnitTest`: 127개, 실패/오류/생략 0. 일부만 보이는 달력(연월 없음·날짜 없음·월 이동 버튼 없음·선택 완료 없음)이 `Unrecognized`이고, 다 보이면 기존대로 진행하는지 추가 검증했다.
- Integration `:app:assembleDebug :app:assembleRelease :app:lintDebug :app:assembleDebugAndroidTest` 성공. Lint 오류 0, 경고 14개(기존 위치).
- 기기(SM-X520, 안내 모드, 사용자 조작): 달력이 닫히는 순간의 54 노드 관찰에서 `DATE_UNAVAILABLE`을 다시 읽기로 처리하고 2초 뒤 조회 입력→인원 단계로 진행했다(F29 확인).
- 같은 실행에서 인원 증감 뒤 `SCROLL_TARGET_MISSING`으로 종료됐다. 세션 종료 뒤 UI 덤프에서는 ‘선택 완료’(누를 수 있는 부모 있음)와 세로 스크롤 영역이 정상이었고, 사용자가 당시 안내 카드가 ‘선택 완료’를 덮고 있었음을 확인했다. 우리 오버레이에 가려진 항목을 관찰에 포함하고 인원 적용 버튼 미발견을 다시 읽기로 바꿨다. Unit 128개 실패/오류/생략 0, 빌드·lintDebug·androidTest APK 성공, 수정 APK 설치(11:06). 이후 사용자가 SM-X520 코레일톡에서 안내 모드로 인원 증감 뒤 ‘선택 완료’ 안내와 진행을 직접 확인했다(2026-11-09).
- 즉시 종료 지점 점검(같은 날): 읽기 문제 13곳을 다시 읽기로 바꿨다. Unit 128개 실패/오류/생략 0(새 세션 인원 버튼 미발견 기대값을 다시 읽기로 갱신), 빌드·lintDebug·androidTest APK 성공, SM-X520 설치(11:14). 사용자가 코레일톡 안내·자동 수행으로 조회 결과까지 진행했고 중간 즉시 종료는 없었다. 결과 화면에서는 대체 OCR의 빈 결과로 추가 5회 읽은 뒤 복구 대기(READ_FAILED, OCR_EMPTY)로 갔다(로그 확인, 설계대로).

## OCR 최소 엔진 검증 (2026-11-09)

android/에서 다음 순서로 실행한다. Windows는 gradlew.bat를 사용한다.

1. Unit/빌드: :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease :app:lintDebug :app:assembleDebugAndroidTest
2. Integration/기기: :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.barohelp.app.ocr.MlKitOcrEngineTest
3. App(E2E): 앱 담당 캡처·주입 후 실제 코레일 조회 화면의 글자와 줄 좌표, 빈 화면, 인식 도중 취소·재요청을 확인한다. 개인정보 포함 화면은 로그·저장하지 않는다.

기기 테스트는 합성 이미지 기반이며 실제 코레일 품질·성능과 별개다. 초기화 시간·복사본 메모리·Task 도중 취소와 연속 요청은 미검증이다. 현재 에이전트에서는 JBR 25/Gradle 9.6.0 실행이 Unable to establish loopback connection으로 컴파일 전에 실패했다. 이 초기 실패 기록과 아래 후속 사용자 빌드·기기 테스트 성공을 구분한다.

### 후속 검증 성공

사용자 PowerShell에서 타입 명시 수정 후 전체 명령이 BUILD SUCCESSFUL(1분 31초, 128개 작업 중 106개 실행)로 완료됐다. 로컬 JUnit XML의 기존 Unit 40개는 실패·오류 0, Lint XML은 오류 0·경고 11개다. 에이전트가 생성된 debug 앱과 androidTest APK를 S23+ SM-S916N에 설치하고 다음을 실행해 OK (3 tests)를 확인했다.

`adb -s <기기ID> shell am instrument -w -r -e class com.barohelp.app.ocr.MlKitOcrEngineTest com.barohelp.app.test/androidx.test.runner.AndroidJUnitRunner`

통과 항목은 빈 결과·frameId·입력 보존, 합성 한국어/시각 인식·범위 내 좌표, 취소 후 재요청이다. Task 도중 취소의 정확한 타이밍, 좌표의 실제 글자 정합성, 코레일 실화면 및 앱 연결은 미검증이다. 테스트 전체 실행 시간 0.6초를 OCR 한 장 처리 시간으로 해석하지 않는다.

### 2026-11-09 OCR PR #4 통합과 debug 연결

- PR #4 리뷰: OCR 계약(빈 결과=성공·실패·취소, 입력 이미지 수명, 입력 좌표, frameId) 위반 없음. main(#5)과 같은 자료형을 정의한 `engine/OcrResult.kt`를 제거하고 `MlKitOcrEngine`이 `OcrEngine`을 구현하게 했다. 문서 7개는 양쪽 내용을 병합했다. 호출마다 인식기를 새로 만드는 비용과 처리 도중 취소는 실측 대상이다.
- 확인: Unit 128개 실패/오류/생략 0, debug/release·lintDebug(오류 0·경고 14)·androidTest APK 성공. SM-X520(API 36)에서 테스트 APK만 설치해 `am instrument -e class com.barohelp.app.ocr.MlKitOcrEngineTest`로 3개 통과(앱 제거 없음, 테스트 APK는 실행 후 제거).
- debug 구성의 OCR을 ML Kit으로 연결하고 SM-X520에 설치했다(12:00). 코레일톡 결과 카드 실제 인식·열차 선택은 사용자 화면 확인 대기다. 요청 해석·STT·TTS는 대체 엔진이다.
- 첫 실기기 실행(12:02, 안내 모드): 조회 결과 화면에서 ML Kit OCR 6회 모두 성공(각 50줄, 0.4~0.8초)했으나 카드 해석이 6회 모두 `CARD_UNREADABLE`이었다. 같은 화면에서 같은 결과가 반복돼 추가 5회 뒤 복구 대기로 갔다. 재시도 길이 문제가 아니라 실제 갤탭(가로) 결과 카드 배치와 `KorailCandidates` 해석 규칙의 불일치로 보이며, 화면 배치 확인이 필요하다(원인 미확정).
- 원인 확인: 캡처를 갤탭에서 같은 ML Kit·카드 해석에 넣는 임시 기기 테스트(커밋하지 않고 삭제)로 첫 카드 머리글이 `|KTX 103. 7개역 정차`로 읽혀 카드로 인식되지 않음을 확인했다. 머리글 앞 기호 제외와 목록 맨 위 앞 카드 누락 시 선택 중단을 추가했다. Unit 130개 실패/오류/생략 0, 빌드 성공, 설치(12:06).
- 수정 후 실기기(12:07, 안내 모드, 사용자 조작): OCR 1회 성공(0.66초) 뒤 열차 선택→객실·좌석→예매→로그인 대기까지 진행했다. 달력·인원·조회 입력·열차 선택 창의 일시 미발견은 다시 읽기로 이어졌고 복구 대기·조작 거부·캡처 실패는 없었다. 안내 좌석과 다른 좌석 선택 시 진행은 계획 F30으로 기록했다. 예약 완료 팝업까지는 확인하지 않았다.

## AI 요청 해석 엔진 검증 (2026-11-09)

조건: Galaxy S25+(SM-S936N, Android 17 / API 37), LiteRT-LM `0.16.1`, `gemma-4-E2B-it.litertlm`(sha256 `1819381…a63c`, 전체 값은 [AI 엔진 트레이드오프](../reference/ai-engine-tradeoffs.md)), GPU 백엔드, 응답 스키마 강제 끔, 합성 문장만 사용.

1. 빌드·Unit: `./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease :app:lintDebug :app:assembleDebugAndroidTest` 종료 코드 0.
2. 파싱(기기, 모델 불필요): `adb shell am instrument -w -e class com.barohelp.app.ai.TripJsonTest com.barohelp.app.test/androidx.test.runner.AndroidJUnitRunner` 6개 통과. `connectedDebugAndroidTest`는 앱을 제거하며 모델 파일도 지우므로 `installDebug`·`installDebugAndroidTest` 뒤 `am instrument`로 실행한다.
3. 실제 모델(로컬 실측 테스트, 커밋 제외): 합성 10문장(멀티턴 4개)·취소 뒤 요청 모두 `Success`, 파싱 실패 0. 로딩 후 요청당 2.1~3.1초, 로딩 대기 포함 첫 요청 6.9~12.7초, PSS 약 2.2GB. 취소는 `CancellationException`으로 끝나고 다음 요청이 정상 처리됐다.
4. 앱 연결(debug 구성): 앱 세션(`HelpSessionController.begin`·`submitText`·`confirmGoal`)을 직접 호출하는 로컬 기기 테스트로 글 요청 → 해석(4.4초) → 목표 확인 → 계획 확인까지 진행했다. API 37에서는 Compose UI 테스트가 Espresso의 `InputManager.getInstance` 부재로 실패해 화면 조작 대신 세션을 직접 호출했다.

미검증: 실제 화면에서 손으로 하는 요청과 코레일톡 전체 흐름, 음성 입력과의 연결, S23 성능, OCR·STT·TTS와 동시 실행 시 메모리. 해석 의미 오류(경로→어른, ‘부산 가는’→출발역, ‘두 명’→어른 2)는 남아 있으며 데모 이후 개선한다. 로딩 대기를 포함한 첫 요청은 해석 제한 8초를 넘을 수 있어, 앱 실행 뒤 약 10초 기다린 다음 요청한다.

### 2026-11-09 SM-X520 해석 시간 초과 조사

- 16:11:40 새 프로세스의 `engineKind=OCR_AI_REAL`, logcat 16:12:13 GPU 모델 로딩 완료. 16:13:12 `interpret.started` 뒤 8,001ms에 `FAILURE_TIMEOUT`, `session.end`의 `INTERPRET_TIMEOUT`을 확인했다. 요청 원문·화면·모델 출력은 읽거나 저장하지 않았다. 이 실행의 모델 완료 시간은 기록되지 않았다.
- debug에서 모델 파일이 있을 때에만 `SessionTiming.assistantTimeoutMillis=20_000`을 적용했다. `GemmaTripInterpreter`는 logcat에 첫 출력·완료·취소 시간과 조각 수/출력 길이만 기록한다. 이 변경 뒤 Unit 130개 실패/오류/생략 0, debug/release·androidTest APK와 lintDebug 성공(오류 0). 실제 모델 재실행과 20초 제한의 충분성은 사용자 검증 대기다.

### 2026-11-09 울산역 검색 결과 미선택

- SM-X520 실제 모델 요청은 9,029ms에 해석 성공했다. 진단 로그에서 `station_departure`의 `SetText`가 `SENT`, 관찰 버전 3→4 뒤 15초간 기대한 검색 결과를 찾지 못해 `NO_PROGRESS` 복구 대기에 들어갔다. 역 항목 클릭은 보내지 않았다.
- 사용자에게 알린 뒤 1회 확인한 화면에는 검색어 `울산`, 결과 `울산(통도사)`·`북울산`이 보였다. 원인: 앱 규칙이 결과 항목을 `울산`과 정확히 일치할 때만 선택했다. 확인용 캡처는 로컬에서 삭제했다.
- 결과 항목과 선택 후 폼에서 `울산`/`울산(통도사)`만 동등하게 처리했다. `북울산` 오선택·검색 입력란 오인·선택 폼 재진입을 Unit으로 확인했다. Unit 132개 실패/오류/생략 0, debug/release 빌드·lintDebug 성공. 수정 APK의 실기기 정상 진행은 사용자 확인 대기다.

### 2026-11-09 출발 시각 질문 반복

- SM-X520에서 최초 해석은 8,660ms `SUCCESS`·`unresolvedCount=0` 후 `departureAfter` 질문으로 갔다. 세 차례 추가 답변은 모두 `answeringField=departureAfter`·`followUp=true`, 약 7.9초 `SUCCESS`·`unresolvedCount=0` 후 다시 Question이었다. 모델 원문·요청 글은 읽지 않았다. logcat 생성 길이와 조각 수는 각 239자·67개로 같았지만 내용 동일 여부는 확인할 수 없다.
- Gemma 엔진 경계에서 이 질문의 고정 버튼 문구 `09:00 이후`·`시간은 상관없어요`를 각각 `09:00`·`00:00`으로 확정하고 이전 해석의 다른 조건을 보존한다. 그 외 문구·다른 질문은 모델 경로를 유지한다.
- Unit 132개 실패/오류/생략 0, debug/release·androidTest APK와 lintDebug 성공(오류 0). API 36 에뮬레이터의 `TripJsonTest` 7개 통과. SM-X520에 수정 debug APK 설치 및 2.4GB 모델 파일 보존을 확인했다. 사용자가 시간 버튼 뒤 다음 단계로 넘어감을 확인했다. 이후 코레일톡 전체 흐름 성공을 뜻하지 않는다.

### 2026-11-09 조회 결과 카드 역명 대조

- SM-X520 진단에서 `열차 조회`는 18:31:10 한 번 전송됐다. 결과 화면의 두 `results.act`는 날짜·시간 확인과 열차/조회 옵션 설정이고, 18:31:28의 제안은 화면 변화로 전송되지 않았다. 조회 버튼 중복 전송은 확인되지 않았다.
- 첫 결과 OCR부터 6회 모두 `SUCCESS`·각 47줄·서로 다른 frameId였지만 `CARD_UNREADABLE`이 반복됐다. 추가 5회 제한에 약 24.8초 만에 도달해 `COUNT`로 복구 대기했다. 90초 시간 예산은 남았다. 한 번의 화면 캡처에서 결과 카드의 `울산(통도사)` 표기를 확인하고 캡처를 삭제했다. OCR 원문은 기록되지 않아 그 줄의 실제 인식 표기는 미확인이다.
- 기존 결과 카드 파서는 괄호 역명을 역 토큰으로 받지 않고 요청 역명과 정확히 일치시켰다. 합성 재현 테스트가 수정 전 실패하고, 역 선택·폼의 `울산`/`울산(통도사)` 기준을 결과 카드에도 적용한 뒤 통과했다. Unit 133개 실패/오류/생략 0, debug/release 빌드·lintDebug 성공(오류 0). 18:39 SM-X520에 수정 debug APK 설치 및 2.4GB 모델 파일 보존을 확인했다. 사용자가 좌석 선택 후 예매 직전에 중단했다고 확인했다. 새 로그에서 결과 카드 OCR 2회 `SUCCESS`·각 48줄, 두 번 모두 `Next` 판정 후 열차 선택과 좌석 단계 진입을 확인했다. 마지막 `seats.act`는 `SENT` 뒤 38ms 만에 `STOPPED`/`USER_STOP`으로 끝났다. 진단에 대상 이름은 없어 예매 버튼 클릭 여부는 확정하지 못하며 예약 완료 판정도 없다.

### 2026-11-09 main 병합 전 Gemma 파서 경계 검증

- JBR 25 / SDK 36에서 `:app:testDebugUnitTest :app:assembleDebug :app:assembleRelease :app:lintDebug :app:assembleDebugAndroidTest` 성공. Unit 133개 통과, 실패/오류/생략 0. Lint 오류 0·경고 16개·힌트 2개.
- API 36 `Capstone_Play_API36` 에뮬레이터에 debug·androidTest APK를 설치해 `TripJsonTest` 9개 통과. 알 수 없는 선택 enum 네 종류가 미해결 질문으로 이어지고, 소수·문자열·정수 범위 초과·명시 null 승객 수가 확정되지 않는지 확인했다. 정상 정수·누락 키 사례는 유지된다. 에뮬레이터는 스냅샷 저장 없이 종료했다.
- App(E2E) 실제 코레일톡 자동 명령은 미정의다. 사용자의 이전 SM-X520 확인은 좌석 선택 후 예매 직전까지이며, 이번 파서 변경 APK는 설치하지 않았다. 모델 출력의 의미 정확도와 예약 완료 판정은 검증하지 않았다.

### 2026-11-09 평가 세트·프롬프트 v4

- 평가 실행: `installDebug`·`installDebugAndroidTest` 뒤 `adb shell am instrument -w -e class com.barohelp.app.ai.TripEvalDeviceTest com.barohelp.app.test/androidx.test.runner.AndroidJUnitRunner`, 결과는 `adb logcat -s BaroEval:I`의 `SUMMARY` 줄. 모델 파일이 없으면 테스트를 건너뛴다(통과로 해석하지 않는다).
- S25+ 결과(합성 44개): 정답 26/44, 틀린 확정값 11, 빠진 값 9, 실패 0, 예열 후 p50 2.9초·최대 3.9초, PSS 약 2.34GB. 버전별 비교는 [AI 엔진 트레이드오프](../reference/ai-engine-tradeoffs.md).
- `TripJsonTest` 7개 통과(날짜표 포함), 빌드·Unit·Lint·androidTest APK 성공, 앱 세션 경로(글 요청 → 해석 4.0초 → 목표 확인 → 계획 확인) 재확인.

### 2026-11-10 시각만 말한 경우·초 단위 시각 보완

- 빌드·Unit·Lint `./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease :app:lintDebug :app:assembleDebugAndroidTest`: 성공. Unit 137개 실패/오류/생략 0, 새 `KeepMentionedTimeTest` 4개 포함(시각이 빠지면 원문 시각을 `unresolved`에 남김, 이미 잡힌 경우 그대로, '시간'·'다시'·호차·열차 번호는 시각으로 보지 않음).
- 미실행: 기기 `TripJsonTest`(초 단위 시각 테스트 추가, 11개)와 `TripEvalDeviceTest`(48개). 실기기를 쓸 수 없어 실행하지 않았다. 프롬프트 v4.1의 실제 정확도·지연은 확인되지 않았다.

### 2026-11-13 main 위 재정렬과 멀티턴 출력 깨짐 진단

- main(`8892d8a`) 위로 rebase한 뒤 `gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease :app:lintDebug :app:assembleDebugAndroidTest` 성공. Unit 150개 실패/오류/생략 0, Lint 오류 0·경고 19건.
- 기기(S25+, rebase 전 같은 AI 코드 `09f0b90` 빌드): `TripJsonTest` 11개 통과. 평가 48개(v4.1)는 정답 22/48이며 멀티턴 출력이 깨졌다.
- 진단 인자 추가 뒤: 같은 빌드 명령 성공, Unit 150개 실패/오류/생략 0, Lint 오류 0·경고 19건. 기본값은 앱 동작과 같다. debug·androidTest APK를 `adb install -r`로 S25+에 설치했고 모델 파일이 유지됐다.
- 진단: `adb shell am instrument -w -e class com.barohelp.app.ai.TripEvalDeviceTest -e only M01,…,M11 -e label <이름> [-e backend cpu | -e maxTokens 2048 | -e neutralPenalty true | -e prompt <기기 경로>] com.barohelp.app.test/androidx.test.runner.AndroidJUnitRunner`. 결과와 결론은 [AI 엔진 트레이드오프](../reference/ai-engine-tradeoffs.md)의 진단 표에 있다.
- 미실행: S23, `connectedDebugAndroidTest`(모델 파일 삭제 위험).

### 2026-11-13 토큰 한도 2048과 입력 축소(v4.2)

- `gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease :app:lintDebug :app:assembleDebugAndroidTest` 성공. Unit 150개 실패/오류/생략 0, Lint 오류 0·경고 19건.
- 기기(S25+, `adb install -r`, 모델 파일 유지): `TripJsonTest` 11개 통과. 평가 48개(기본 한도 2048) 정답 25/48, 실패 1, 틀린 확정값 18, 빠진 값 7, 깨진 출력 0, p50 4.1초·최대 5.6초, PSS 2.22GB. 한도 1792 실행은 49건 모두 입력 한도 초과. 상세는 [AI 엔진 트레이드오프](../reference/ai-engine-tradeoffs.md).
- 미실행: S23, App(E2E) 수동 흐름(병합·시각·날짜 보완 뒤 수행), `connectedDebugAndroidTest`.

### 2026-11-13 이어서 답하기 병합

- `gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease :app:lintDebug :app:assembleDebugAndroidTest` 성공. Unit 155개 실패/오류/생략 0(새 `MergeFollowUpTest` 5개 포함), Lint 오류 0·경고 19건.
- 기기(S25+, `adb install -r`, 모델 파일 유지): `TripJsonTest` 11개 통과. 평가 48개 정답 25/48, 실패 1, 깨진 출력 0으로 수정 1차와 문항별로 같다. 상세는 [AI 엔진 트레이드오프](../reference/ai-engine-tradeoffs.md).
- 미실행: S23, App(E2E) 수동 흐름(시각·날짜 보완 뒤 수행), `connectedDebugAndroidTest`.

### 2026-11-13 날짜 근거 확인

- `gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease :app:lintDebug :app:assembleDebugAndroidTest` 성공. Unit 161개 실패/오류/생략 0(새 `CheckTravelDateTest` 6개 포함), Lint 오류 0·경고 19건.
- 기기(S25+, `adb install -r`, 모델 파일 유지): `TripJsonTest` 11개 통과. 평가 48개 정답 34/48, 실패 1, 틀린 확정값 7(날짜 0), 빠진 값 7, 깨진 출력 0, p50 4.2초·최대 5.6초, PSS 2.22GB. 상세는 [AI 엔진 트레이드오프](../reference/ai-engine-tradeoffs.md).
- 미실행: S23, App(E2E) 수동 흐름(시각 보완 뒤 수행), `connectedDebugAndroidTest`.

### 2026-11-13 출발 시각 코드 확인

- `gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease :app:lintDebug :app:assembleDebugAndroidTest` 성공. Unit 167개 실패/오류/생략 0(새 `CheckDepartureTimeTest` 6개, `KeepMentionedTimeTest` 오탐 사례 추가), Lint 오류 0·경고 19건.
- 기기(S25+, `adb install -r`, 모델 파일 유지): `TripJsonTest` 11개 통과. 평가 48개 정답 39/48(시간 8/8, 멀티턴 7/9, 정정 3/3), 실패 1, 틀린 확정값 6, 빠진 값 4, 깨진 출력 0, p50 3.7초·최대 4.9초, PSS 2.25GB. 상세는 [AI 엔진 트레이드오프](../reference/ai-engine-tradeoffs.md).
- 미실행: S23, App(E2E) 수동 흐름, `connectedDebugAndroidTest`.

### 2026-11-13 프롬프트 v5(말한 키만 출력)와 명시 무관 값 확인

- `gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease :app:lintDebug :app:assembleDebugAndroidTest` 성공. Unit 171개 실패/오류/생략 0(새 `CheckDontCareTest` 4개 포함), Lint 오류 0·경고 19건.
- 기기(S25+, `adb install -r`, 모델 파일 유지): `TripJsonTest` 11개 통과. 평가 48개 정답 37/48, 실패 0, 틀린 확정값 2, 빠진 값 5, 깨진 출력 0, p50 1.9초·최대 3.1초, PSS 2.23GB. 한도 1792 실행도 실패 0. 상세와 채택 근거는 [AI 엔진 트레이드오프](../reference/ai-engine-tradeoffs.md).
- 미실행: S23, App(E2E) 수동 흐름, `connectedDebugAndroidTest`.

### 2026-11-13 로딩 직후 예열

- 기기(S25+): `adb shell am instrument -w -e class com.barohelp.app.ai.TripEvalDeviceTest -e only S03 -e warmUp true|false -e label <이름> com.barohelp.app.test/androidx.test.runner.AndroidJUnitRunner`를 번갈아 3번씩 실행해 `BaroEval`의 `COLD` 줄을 비교했다. 결과는 [AI 엔진 트레이드오프](../reference/ai-engine-tradeoffs.md). 엔진 정보 로그는 `adb logcat -s GemmaTripInterpreter:I`로 본다(같은 태그를 `:W`와 함께 적으면 뒤 설정이 앞을 덮어 경고만 남는다).
- 기본값을 켠 뒤 `gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease :app:lintDebug :app:assembleDebugAndroidTest` 성공, Unit 171개 실패/오류/생략 0, Lint 오류 0·경고 19건. S25+에 `adb install -r`(모델 파일 유지) 뒤 `TripJsonTest` 11개 통과, 인자 없는 콜드 실행에서 로딩 3.2초·예열 1.2초·첫 요청 1.1초.
- 미실행: S23, App(E2E) 수동 흐름, `connectedDebugAndroidTest`.

### 2026-11-14 평가 세트 54개

- `TripEvalSet`에 보고 문장 6개(S37~S40, M13·M14)를 추가했다. debug·androidTest 빌드 성공.
- 기기(S25+, `adb install -r`, 모델 파일 유지): `TripJsonTest` 11개 통과. 평가 54개 정답 43/54, 실패 0, 틀린 확정값 2, 빠진 값 5, 깨진 출력 0, p50 1.9초·최대 3.0초. 새 6문항 모두 정답. 상세는 [AI 엔진 트레이드오프](../reference/ai-engine-tradeoffs.md).
- 미실행: S23, App(E2E) 수동 흐름, `connectedDebugAndroidTest`.

### 2026-11-14 App(E2E) 수동: 실제 모델 요청 해석 흐름

- 기기(S25+, debug APK, 실제 Gemma·v5·예열 켬, 위와 같은 빌드): `adb shell am start -n com.barohelp.app/.MainActivity`로 앱을 앞에 띄운 뒤 `DebugCommandReceiver`의 `begin`·`submit`으로 합성 요청을 넣고, 버튼은 `uiautomator` 덤프의 위치를 `adb shell input tap`으로 눌렀다. 화면 캡처와 원문 기록은 쓰지 않았다.
- '서울에서 부산으로 가는 12시 열차' → 해석 1.9초 → 첫 확인 '오후 12시 이후, 서울에서 부산까지 열차를 찾고 싶으신 거죠?' → '네, 맞아요' → 날짜 질문에 '내일이요' → 1.3초 뒤 승객 질문(날짜 질문 반복 없음) → 어른 1명 → 최종 확인 '서울 → 부산 / 11월 15일 일요일 · 오후 12시 이후 / 어른 1명'(기준일 11월 14일).
- '서울에서 부산 6시 열차' → 첫 확인 '오후 6시 이후, 서울에서 부산까지…'. '네, 시흥에서 부산 가요' → 첫 확인 '시흥에서 부산까지…'(시각 없음). 각각 해석 1.3초.
- 관찰: 앱이 화면에 없을 때(홈 화면) `begin`은 `OK Input`을 돌려줬지만 패널이 뜨지 않았고 다음 명령 때 세션이 Idle이었다. 백그라운드 화면 시작 제한과 앱 프로세스 동결(`freezing com.barohelp.app`)이 함께 보였다. 앱을 먼저 앞에 띄우면 정상이다. 디버그 도구 동작이며 엔진과 무관하다.
- 미실행: 코레일톡 화면 진행(이번 범위는 요청 해석까지), S23, `connectedDebugAndroidTest`.

### 2026-11-14 일반화 확인 세트(51개)

- `TripHoldoutSet`과 실행기 `-e set holdout`을 추가했다. debug·androidTest 빌드 성공.
- 기기(S25+, `adb install -r`, 모델 파일 유지): `TripJsonTest` 11개 통과. `adb shell am instrument -w -e class com.barohelp.app.ai.TripEvalDeviceTest -e set holdout com.barohelp.app.test/androidx.test.runner.AndroidJUnitRunner` 결과 정답 36/51(70.6%), 실패 0, 틀린 확정값 8, 빠진 값 8, p50 1.5초·최대 2.2초. 원인은 [AI 엔진 트레이드오프](../reference/ai-engine-tradeoffs.md).
- 미실행: S23, `connectedDebugAndroidTest`.

### 2026-11-14 승객·무관 값 근거 확인 보강과 세 번째 세트

- `gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease :app:lintDebug :app:assembleDebugAndroidTest` 성공. Unit 178개 실패/오류/생략 0(새 `CheckPassengersTest`, `CheckDontCareTest` 필드별 사례 포함), Lint 오류 0·경고 19건.
- 기기(S25+, `adb install -r`, 모델 파일 유지): `TripJsonTest` 12개 통과(conditions 밖 키 사례 추가). 평가: 기존 54개 46/54, 두 번째 51개 41/51, 세 번째(`-e set fresh`) 47개 32/47(68.1%, 틀린 확정값 8). 상세는 [AI 엔진 트레이드오프](../reference/ai-engine-tradeoffs.md).
- 미실행: S23, `connectedDebugAndroidTest`.

### 2026-11-14 역 이름 확인과 역 목록 데이터 분리

- 데이터: `node tools/korail-stations.mjs <15127532 CSV> <15153841 CSV>`로 만든 리소스가 이전에 코드에 넣었던 목록과 같은 669개임을 집합 비교로 확인했다(입력은 2026-11-14 공공데이터포털에서 받은 파일, 두 데이터셋 수정일 2026-11-13).
- Unit: `:app:testDebugUnitTest` 184개 실패/오류 0(`CheckStationsTest` 6개, 리소스 읽기 사례 포함).
- Integration: `:app:assembleDebug :app:assembleRelease :app:lintDebug :app:assembleDebugAndroidTest` 성공, Lint 오류 0·경고 17건. debug·release APK 모두 `com/barohelp/app/ai/korail-stations.txt`를 포함한다(`unzip -l`).
- 기기(S25+, `adb install -r`, 모델 파일 유지): 세 세트 평가가 역 목록을 코드에 넣었던 실행과 문항별로 같았다(기존 48/54·틀린 확정값 1, 두 번째 42/51·1, 세 번째 34/47·5). 로딩 뒤 첫 요청은 1.03~1.52초로 이전 1.01~1.30초와 범위가 겹친다. 첫 연속 실행에서 기존 세트 M06~M08이 5.1~7.6초·PSS 3.8GB로 튀었으나 같은 세트 재실행은 최대 3.3초·PSS 2.16GB였다(기기 열 상태 1, 원인 미확정).
- 미실행: S23, 기기 `TripJsonTest`(파서 변경 없음), `connectedDebugAndroidTest`. 역 확인 규칙은 세 번째 세트 실패를 보고 만들었으므로 처음 보는 새 세트로는 확인하지 않았다.

### 2026-11-14 봉인 평가 세트(300개) 첫 측정

- 세트: `TripSealedSet` 300개. 정답은 계약만 보고 정했고, 문항 수·ID 중복·요일 표현과 날짜 일치를 스크립트로 확인했다.
- 빌드: `:app:assembleDebug :app:assembleDebugAndroidTest` 성공.
- 기기(S25+, `adb install -r`, 모델 파일 유지): `adb shell am instrument -w -e class com.barohelp.app.ai.TripEvalDeviceTest -e set sealed com.barohelp.app.test/androidx.test.runner.AndroidJUnitRunner`. 정답 221/300(73.7%), 틀린 값이 나온 문항 20(6.7%), 형식 실패 4, 빠진 값 30, unresolved 오류 44, p50 1.9초·최대 5.5초, PSS 2.31GB. 결과 분석은 [AI 엔진 트레이드오프](../reference/ai-engine-tradeoffs.md).
- 미실행: S23, 반복 실행(한 번만 측정).

### 2026-11-14 역 목록 출처를 TAGO 기차역 목록으로 교체

- 데이터: `node tools/korail-stations.mjs`(인증키는 저장소 밖 키 파일)로 TAGO 시·도 16곳의 기차역 349개를 받아 흔한 낱말과 같은 이름 5개를 거르고 344개를 만들었다. 수도권 전철역(강남구청·선릉·오이도)은 없고, '여수EXPO'는 '여수엑스포'로 바뀐다.
- Unit: `:app:testDebugUnitTest` 184개 실패/오류 0(`CheckStationsTest`의 목록 기대값을 344개·새 대표 역으로, 목록에 없는 이름 사례를 '지제'로 바꿈).
- Integration: `:app:assembleDebug :app:assembleRelease :app:lintDebug :app:assembleDebugAndroidTest` 성공, Lint 오류 0·경고 17건.
- 기기(S25+, `adb install -r`, 모델 파일 유지): 봉인 221/300·틀린 값 문항 20, 기존 48/54, 두 번째 42/51, 세 번째 34/47로 네 세트 모두 바꾸기 전과 문항별로 같았다.
- 미실행: S23.

### 2026-11-09 앱 완전 종료 버튼

- Unit: `:app:testDebugUnitTest` 134개 통과, 실패/오류/생략 0. 자동 수행의 지연 조작을 종료로 취소하고 같은 프로세스에서 다시 시작해도 새 세션이 열리는지 확인했다.
- Integration: `:app:assembleDebug :app:assembleRelease :app:lintDebug` 성공, Lint 오류 0·경고 16개·힌트 2개. `git diff --check` 통과.
- App(E2E)/API 36 로컬 에뮬레이터: debug APK를 설치하고 접근성 서비스를 켠 뒤 시작 화면의 ‘앱 완전히 종료’를 선택했다. 취소는 Activity와 서비스를 유지했다. 종료 확인은 접근성 Enabled/Bound services를 비우고 B 접근성 창과 MainActivity 작업을 제거했다. 같은 프로세스 PID가 잠시 남았지만 재실행은 Idle 초기 화면·서비스 꺼짐·‘플로팅 버튼 켜기’로 시작했고 켜기를 누르면 접근성 설정이 열렸다. 화면 캡처는 사용하지 않았으며 에뮬레이터는 스냅샷 저장 없이 종료했다.
- 갤탭 SM-X520에 debug APK를 `install -r`로 설치했다. 모델 파일 2,588,147,712바이트가 보존됐고 접근성 서비스 Enabled/Bound 상태를 확인했다. 버튼 조작·종료 동작은 사용자 검증 대기다. 완전 종료 버튼 전용 자동 App(E2E) 명령은 미정의다.

### 2026-11-10 요청·모델 원문 진단 기록과 adb 명령

[계획](../../../plan/archive/departure-time-trace.md) 1·2단계. 브랜치 `fix/departure-time-trace(seojin)`(종료 버튼 커밋 `4dad4d9` 위).

- Unit: `:app:testDebugUnitTest` 142개 통과, 실패/오류/생략 0. 새 테스트 8개: 스위치 꺼짐이면 `raw.` 이벤트 없음, 켜짐이면 원문(따옴표·줄바꿈 이스케이프)과 함께 일반 이벤트의 sentinel은 계속 `REDACTED`, sink 없음이면 미기록, 세션의 요청·해석값·첫 확인/질문 문구 기록과 `departureAfterSet=false`·질문 `field`, 모델 래퍼의 백엔드·출력 길이·모델 미호출·취소 재던짐, HUD `원문 기록 중`.
- Integration: `:app:assembleDebug :app:assembleRelease :app:lintDebug :app:assembleDebugAndroidTest` 성공. Lint 오류 0, SARIF 19건이며 이번 변경 파일의 새 항목은 `DebugCommandReceiver`의 `UseKtx` 1건(기존 `BaroHelpApplication`과 같은 `edit().apply()` 사용).
- manifest/DEX: debug 병합 manifest에 `DebugCommandReceiver`(exported, `android.permission.DUMP`)가 있다. release APK의 DEX에 `DebugCommandReceiver`·`TracingTripInterpreter`·`DiagnosticFileWriter`가 없고 manifest 수신기는 라이브러리 2개(datatransport·profileinstaller)뿐이다.
- App(E2E)/SM-X520(API 36, 16:17~16:26): 이 debug APK를 `install -r`로 설치해 모델 파일과 접근성 서비스 설정이 유지됨을 확인했다. 셸의 `am broadcast`로 `raw-text`·`begin`·`submit`·`state`가 응답했고 `begin`은 패널을 열었다(이어진 `uiautomator` 덤프에 패널 글자가 보임). 원문 스위치를 켠 동안 `raw.interpret.input`·`raw.interpret.model`·`raw.interpret.result`·`raw.display`와 `interpret.model`(backend `gpu`, 출력 글자 수)이 회차마다 남았고, 끈 뒤에는 `debug.command`만 남았다. 출발 시각 조사 결과는 [보고서](../../../reports/2026-11-10.md)에 있다.
- 미실행: HUD `원문 기록 중`을 눈으로 확인하지 않음(TalkBack 제외 표시라 `uiautomator`로 보이지 않고 스크린샷은 쓰지 않음), 스위치의 재시작·재설치 뒤 유지, DUMP 권한 없는 앱의 전송 거부, `connectedDebugAndroidTest`(갤탭에서는 앱 제거로 모델이 삭제되고 에뮬레이터는 사용하지 않음). `검증 명령 미정의(App(E2E) 자동)`.

### 2026-11-10 첫 확인에 해석된 날짜·시간 표시

[계획](../../../plan/archive/departure-time-trace.md) 4단계. `TripConditionPolicy.summary`만 바꿨고 엔진(`ai/`)·세션 전이는 바꾸지 않았다.

- Unit: `:app:testDebugUnitTest` 143개 통과, 실패/오류/생략 0. 날짜·시간 모두/시간 무관/날짜만/시간만/둘 다 없음/형식이 틀린 값(`2026-13-40`, `12:00:00`) 미표시, 강조 단어, 세션의 첫 확인 원문 기록 문구를 검사했다.
- Integration: `:app:assembleDebug :app:assembleRelease :app:lintDebug :app:assembleDebugAndroidTest` 성공, Lint 오류 0·SARIF 19건으로 이전과 같다.
- App(E2E)/SM-X520(16:32~16:38): `install -r` 뒤 같은 요청 5회. 엔진이 `12:00`을 낸 4회는 첫 확인이 `11월 10일 오후 12시 이후, 서울에서 부산까지 열차를 찾고 싶으신 거죠?`, 놓친 1회는 `11월 10일, …`였다(진단 `raw.display`). 추가 1회에서 패널의 `uiautomator` 글자도 같은 문장이었다. 최종 확인은 기존과 같다. 원문 스위치는 `am force-stop` 뒤 새 프로세스의 `process.start rawText=true`로 유지를 확인했고 확인 후 껐다.
- 주의: SM-X520에서 `am force-stop com.barohelp.app`을 하면 접근성 서비스가 OS 설정에서 꺼졌다(`enabled_accessibility_services`가 null). 직전에 읽은 값으로 되돌려 Bound 상태를 확인했다. 기기 검증에서 강제 종료를 쓰면 설정을 다시 확인한다.
- 미실행: 화면 강조 표시를 눈으로 본 확인, 음성 출력 문구, `connectedDebugAndroidTest`. `검증 명령 미정의(App(E2E) 자동)`.

## Android TTS 엔진 (2026-11-09)

- 계획: docs/plan/archive/android-tts.md. 명령·동작·한계는 [TTS 인계](../guide/android-tts.md)를 따른다. 첫 실기기 실행의 NOT_AVAILABLE 실패와 Samsung `kor/KOR` 원인은 [2026-11-09 리포트](../../../reports/2026-11-09.md)에 있다.
- AndroidSpeechOutputEngineTest는 ttsProbe 명시 실행 전용 3개이며 기본 실행에서는 생략된다. 생략은 지원/발화 성공이 아니다. 지원/설치 미충족은 명시 실행 시 실패한다.
- Unit·Integration(사용자 Windows 빌드): Unit 133개 실패/오류/생략 0, Lint 오류 0/경고 14/힌트 2, Debug/Release/androidTest APK 생성.
- 기기: S23+ SM-S916N/API 34, 기본 Samsung TTS에서 지정 테스트 3개 통과(13.166초). 입력 검사·초기화 전/중 취소 후 재요청·한국어 onDone·시간 기반 긴 요청 취소·대기 요청 취소 격리·새 안내 완료를 확인했다.
- 청취: koreanCompletionCancellationAndQueuedRequestIsolation 지정 실행 1개 통과(9.934초). 사용자가 긴 안내 중간 중단, 취소한 대기 문장 미재생, 중단 후 새 안내 재생을 확인했다. 정확한 물리적 중단 지연 측정은 아니다.
- 오프라인: 사용자가 Wi-Fi·모바일 데이터를 끄고 ADB에서 `Active default network: none`을 확인한 상태에서 3개 통과(13.625초), 실제 한국어 청취를 확인했다. 한국어 음성이 이미 설치된 해당 기기/엔진의 결과다.
- 원시 실행 출력과 APK 백업은 Git 제외 artifacts/tts에 보존한다. 테스트 총 시간은 개별 TTS 성능이 아니다.
- 미검증: 팩토리 연결 후 앱 통합(세션 종료·음성 입력 시작 시 중단), 요청별 초기화 지연 실측, 서비스/한국어 데이터 미설치·오류 경로, 다른 엔진·초기 음성 설치, S23, 양 모드 최종 App(E2E).

### 2026-11-12 debug 구성 TTS 연결

- 변경: debug `AppComponentsFactory`의 `speechOutput`을 `AndroidSpeechOutputEngine(context)`로, 진단 엔진 구분을 `OCR_AI_TTS_REAL`/`OCR_TTS_REAL`로 바꿨다. release·엔진·세션은 그대로다.
- Unit: `:app:testDebugUnitTest` 146개 통과, 실패/오류/생략 0.
- Integration: `:app:assembleDebug :app:assembleRelease :app:lintDebug :app:assembleDebugAndroidTest` 성공, Lint 오류 0·경고 17개·힌트 2개.
- App(E2E)/SM-X520(Android 16, 14:57~14:58): 기존 설치본을 로컬에 백업하고 `install -r`로 설치했다. 모델 파일과 접근성 서비스 Enabled/Bound 유지를 확인했다. debug adb `begin`→`submit`(합성 문장)으로 입력 안내와 첫 확인 문장의 재생을 logcat `AudioPlaybackConfiguration`(started→stopped)으로 확인했고 진단에 `tts.failed`는 없었다. 상태 진입부터 재생 시작까지 첫 문장 약 1.4초(TTS 서비스 첫 연결 포함), 두 번째 약 0.3초였다.
- 같은 기기에서 Samsung TTS는 `com.barohelp.app is not allowed to bind to private engine`으로 연결을 거부했고, 플랫폼이 Google TTS(`ko-kr` 로컬 음성 팩)로 연결했다. S23+의 Samsung TTS 결과와 엔진이 다르다.
- 재생 용도는 `AUDIO_USAGE_ASSISTANCE_ACCESSIBILITY`이며 이 기기는 `sIndependentA11yVolume=false`라 접근성 스트림이 미디어 음량을 따른다. 확인 당시 스피커 미디어 음량은 1/15(트랙 gain 0.0017)였다.
- 미실행: 사용자 청취, 음성 입력 시작·세션 종료 시 중단의 실기기 확인, 코레일톡 안내/자동 수행 중 발화. `검증 명령 미정의(App(E2E) 자동)`.

## Whisper STT 최신 main 이식

- 이전 브랜치에서 Debug Unit 40개 통과, Debug/Release APK 생성, Lint 오류 0·경고 12를 확인했다. Galaxy S23+ (Android 14 / One UI 6.0)에서 한국어 확정문, 녹음 중/처리 중 취소, 취소 후 재시작을 확인했다. 일부 인식 오류가 있었다.
- 위 결과는 이번 이식의 결과가 아니다. 최신 main 기반에서는 Gradle이 루프백 연결 오류로 태스크 실행 전 중단됐다. Unit·빌드·Lint·연결 기기 테스트와 실제 마이크 권한 및 취소 재검증이 필요하다.
- 성능 기준 기기 S23과 코레일톡 전체 흐름은 미검증이다.


## STT PR #8 피드백 보완 (2026-11-15)

- 최신 main d7bcd22를 기존 STT 브랜치에 --no-commit으로 병합하고, 실제 Gemma/TTS 연결 및 후속 진단·앱 종료·코레일 규칙 수정을 보존했다. Whisper/Gemma 모델 변수 충돌과 문서 충돌을 해결했다. 커밋·push는 아직 하지 않았다.
- 기본 정책: 준비 30초, 실제 녹음 35초(Whisper 녹음 상한 30초보다 여유), 녹음 종료 뒤 추론 30초. UI는 준비 표시/듣기/처리를 구분하며 준비 중 종료는 세션과 엔진에서 차단한다.
- 실행: android에서 -PwhisperCppDir=<기존 whisper.cpp 경로> :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease :app:lintDebug :app:assembleDebugAndroidTest --console=plain. 에이전트 실행에서 BUILD SUCCESSFUL(3분 30초).
- Unit XML: 179개 실패/오류/생략 0. 신규 SessionSpeechLifecycleTest 8개가 독립 추론 예산, 자동 종료, 반복 이벤트 예산 보존, 준비/녹음/추론 시간 초과, 취소/즉시 재시작·대기 중 취소·이전 결과 폐기를 재현했다. 실제 JNI/마이크 검증과 구분한다.
- Debug/Release/androidTest APK 생성. Lint 오류 0·경고 18·힌트 2. 실기기 긴 발화 및 즉시 재시작 결과는 아래 후속 기록으로 남긴다. S23 및 실제 AI/TTS/STT 전체 통합은 별도다.

### 장시간 녹음 실기기 확인 (2026-11-16)

S23+ SM-S916N의 speech.phase/finished 메타데이터에서 준비 0.033초, 녹음 27.508초, 처리 3.912초 뒤 FINAL을 확인했다. 녹음+처리 합계 31.420초로 기존 합산 30초를 넘겨도 확정문까지 완료했다. 사용자가 첨부한 화면에서도 확정문 표시를 확인했다. 이 수치는 단계 이벤트 사이 경과 시간이며 순수 모델 커널 시간이나 인식 품질 검증값이 아니다. 녹음 원문/화면은 저장소에 추가하지 않는다. 처리 중 취소→즉시 재시작 결과는 아래 후속 기록을 따른다.

### 추론 중 취소·즉시 재시작 실기기 확인 (2026-11-16)

S23+ SM-S916N에서 debug 세션 명령으로 실제 마이크 녹음·Whisper 추론을 실행했다. PROCESSING 시작 0.312초 뒤 취소하고 0.030초 뒤 새 PREPARING에 진입했다. 이전 계산을 기다리는 준비 구간은 3.274초였으며, 이때 voice-finish는 IGNORED Listening으로 차단됐다. 이후 RECORDING으로 전환해 새 발화의 FINAL을 확인했다. 사용자가 준비 중 종료 버튼 숨김과 마지막에 새 문장만 표시됨을 모두 확인했다. 자동 명령은 UI 클릭 자체를 검증하지 않으며, 실제 자원 단계·세션 명령 결과와 사용자 화면 확인을 함께 근거로 삼는다.

화면이 보이지 않았던 실패 시도와 추론 완료 후 취소 명령이 도착한 시도는 이 경로의 성공 근거에서 제외했다. 실제 발화·모델 출력·화면 원본은 저장소에 추가하지 않았다. 준비 중 취소 및 TTS 재생 중 STT 전환의 이번 APK 실기기 회귀, 기준 기기 S23, Gemma 포함 전체 App(E2E)는 별도 미검증이다.

### 녹음 상한 경계·네이티브 미포함 빌드 보완 (2026-11-16)

- 리뷰에서 Whisper 녹음 버퍼 상한(30초)과 세션 녹음 예산(30초)이 같아, 마이크 시작·버퍼 지연 때문에 상한 도달 자동 종료보다 시간 초과가 먼저 일어날 수 있는 경계를 코드로 확인했다. 녹음 예산 기본값을 35초로 늘렸다. 실기기 재현은 하지 않았다.
- debug 구성은 `ggml-base.bin`이 있어도 `WhisperNative.available`이 거짓이면(whisperCppDir 없이 빌드) 대체 STT를 쓴다.
- 새 Unit `SessionSpeechLifecycleTest` 1개: 기본 시간 설정에서 Ready 30.3초 뒤 Processing이 와도 확정까지 진행한다. 기존 30초 값에서는 실패하는 것을 먼저 확인했다.
- whisperCppDir 없이 `gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease :app:lintDebug :app:assembleDebugAndroidTest` 성공. Unit 180개 실패/오류/생략 0, Lint 오류 0·경고 18.
- 미실행: 30초 이상 연속 발화의 실기기 확인, 네이티브 미포함 APK에 모델 파일을 둔 실기기 확인.

## 화면 추론 AI 실행기 (2026-11-19~20, 이슈 #17)

조건: Galaxy S25+(SM-S936N, Android 17 / API 37), LiteRT-LM `0.16.1`, `gemma-4-E2B-it.litertlm`(sha256 `1819381…a63c`), 튜닝 사례 9건(`data/screen-reasoning/cases/`), 입력 A. 결과 원문은 Git 제외 `artifacts/screen-reasoning/results/`에 있다.

- 기준선(착수 시점 main `9b31a95`): `:app:testDebugUnitTest` 195개, `eval.test.mjs` 9개 통과.
- Unit: `node --test tools/screen-reasoning/eval.test.mjs tools/screen-reasoning/run-ai.test.mjs` 15개 통과. `:app:testDebugUnitTest` 195개 통과(제품 코드 변경 없음). `:app:assembleDebug :app:assembleDebugAndroidTest` 성공.
- Integration(기기): `ScreenReasoningPromptTest` 6개 통과.
- App(E2E): `run-ai.mjs`로 결과 JSONL(계획 시도 수와 같은 줄 수)·`run.json` 생성, `check`(정상 9건)·`score` 통과, 기기 실행 폴더 삭제 확인. 시간 초과·엔진 오류 0.
- 정답률 등 결과는 [AI 엔진 트레이드오프](../reference/ai-engine-tradeoffs.md)의 화면 추론 절에 있다.
- 미실행: 입력 B(튜닝 사례에 `history` 없음), 시간 초과·엔진 오류 경로의 실기기 재현, 봉인셋 실행(팀장), S23.

## Debug VAD gate 검증 준비 (2026-11-20)

계획 docs/plan/app-edge-cases.md, 실측·오류·모델 출처는 docs/reports/2026-11-20.md에 기록했다. 초기 비교 진단에서 무발화 0구간·정상/작은 목소리 1구간씩을 확인한 뒤, Debug에서 0구간 및 모델 처리 실패를 기존 인식 실패로 끝내도록 변경했다. 모델 부재는 기존 경로다. Unit 태스크는 기존 결과 재사용(195개 통과), Whisper 포함 Debug/Release·Lint 성공(8초). 이 결과는 실제 차단 성공 증거가 아니다. 실제 무발화 3회·정상/작은 목소리 각 2회·모델 오류·취소 회귀는 후속 기록 전 미검증이다. 자동 네이티브 기능 검증 명령 미정의.

후속 S23+ Android 15 실기기: 무발화 3/3에서 NO_SPEECH·임의 문장 미확정, 정상/작은 목소리 각 2/2 정상 확정, 처리 중 취소·즉시 재시작과 준비 중 종료 버튼 숨김을 확인했다. 모델 부재는 BYPASS_MISSING_MODEL 후 정상 인식, 잘못된 헤더의 테스트 파일은 LOAD_FAILED/VAD_FAILED와 기존 실패 안내, 정상 파일 복원 후 해시 일치·VAD OK·정상 인식을 확인했다. 현재 기기는 정상 모델 배치 상태다. 배경 소음·모든 저음량 음성·준비 중 취소·양 모드 전체 흐름은 미검증이다. Release와 VAD 모델 부재에서는 무음 차단이 동작하지 않는 선택적 Debug 보완이다.

## STT 기준 구간 오류 분류 (2026-11-22)

계획은 [stt-error-classifier.md](../../../plan/stt-error-classifier.md), 입력·출력은 [기준 구간 오류 분류 안내](../guide/stt-error-classification.md)를 따른다. 기준 main 712214f에서 Debug 순수 함수와 합성 Unit만 독립 구현했다. SttContentProbe.normalized를 재사용하고 기존 matches/spec/JNI/제품은 변경하지 않았다.

```powershell
$env:JAVA_HOME='C:/Program Files/Android/Android Studio/jbr'
$env:ANDROID_HOME='C:/Android/Sdk'
./android/gradlew.bat -p android '-Pandroid.overridePathCheck=true' :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease :app:lintDebug --console=plain
```

- 최초 Unit 254개·Debug/Release·Lint 성공(1분 32초). review에서 정상 접미부 이후 모호함 전파·동시 두 구간 변경·5전/2요 분류의 3개 사례를 추가해 :app:testDebugUnitTest를 재실행했다(4초). 최종 257개, 신규 분류 28개 모두 실패·오류·생략 0이다. 테스트 소스 변경 후 :app:lintDebug 재실행도 성공(8초), 오류 0·기존 경고 18·힌트 2다.
- whisperCppDir 없는 빌드로 순수 함수의 native 독립성을 확인했다. APK DEX의 SttErrorClassifier descriptor는 Debug 1개·Release 0개다. 기존 SttContentProbeTest도 포함한 전체 Unit 결과이며 제품 실제 인식·Whisper 연동 검증이 아니다.
- review: 두 행 DP의 최소 비용·집계 동률·경계 모호함, 정규화 위치, 입력 불변, enum/숫자만 가진 Result와 고정 예외 메시지, 제품·기존 판정 미변경을 확인했다. 검증 보강 외 런타임 함수 수정은 없었다.
- App(E2E): 이번 함수의 평가기 연결·마이크·기기 입력·실제 오류 분류·정확도 개선은 미실행이다. 검증 명령 미정의(제품 STT 정확도·코레일톡 전체 자동 검증). 기기에 APK를 설치하거나 기존 모델을 변경하지 않았다.

## STT 내용 A/B 평가

### 온도 재시도 후보 평가 (2026-11-22)

계획은 [stt-fallback-evaluation.md](../../../plan/stt-fallback-evaluation.md), 상세 실행 근거는 [2026-11-22 보고](../../../reports/2026-11-22.md)를 따른다. 최신 main `712214f` 기준 Debug 평가에만 greedy-no-fallback-v1 후보를 추가했다. Unit 230개 실패·오류·생략 0, Whisper 포함 Debug/Release/Lint/androidTest APK 생성 성공(3분 2초), Lint 오류 0·경고 18·힌트 2다. APK DEX/JNI 평가 코드의 Debug 포함·Release 제외도 확인했다. 기기 평가·정확도 개선·제품 적용과는 구분한다. 기기 실행·복구 여부는 일일 보고의 진행 상태를 따른다.

최초 실제 입력 10회 중 사용자 정정에 따라 3회를 제외했다. 시작 버튼 보완 뒤 오전 첫 회차를 보충해 총 11회 실행 중 고정 유효 표본 8회(발화 7·무발화 1)를 확보했다. 발화는 양쪽 4/7 일치이며 무발화는 양쪽 임의 TEXT다. 동일 PCM 불변과 기존 앱·테스트 APK·모델의 해시 보존·최종 복구를 확인했다. 제품 적용 보류이며 기존 과거 평가와 합산하지 않는다.

후속 안내 창·합성 테스트 변경 후 Whisper 포함 Debug/Release/Lint/androidTest APK 재검증 성공(8초, Unit 대상 불변으로 기존 230개 결과 재사용). nf-am-1에서 사용자 시작 버튼 대기 14264ms 뒤 COUNTDOWN→RECORDING, 양쪽 accepted=true·사용자 실제 발화 확인을 마쳤다. 별도 sttLegacyProbe의 legacyModesDecodeSyntheticPcm은 마이크 없이 Greedy·Beam·힌트 기본 JNI 호출·PCM 불변·복합 설정 3개 거부를 확인해 1개 50.117초 통과했다. 합성 TEXT는 정확도 표본에 포함하지 않는다.

PR #29 후속은 코드 변경 없이 동일 df898de APK를 재사용했다. CUE-01은 미입력 120초 준비 실패·녹음/추론/결과 없음·창 정리를 확인했다(JUnit 121.175초, 예상 AssertionError로 1 failure). 버튼을 눌렀던 첫 시도는 조건 미충족으로 제외했다. CUE-02는 ADB로 준비 버튼·녹음 중 HOME·약 2초 뒤 복귀를 조작해 PCM 불변·평가 완료·마이크 사용 종료, 사용자 실제 화면 확인을 마쳤다(명시 테스트 1개 105.009초 통과). 둘 다 고정 품질 표본·제품 세션 이탈 검증에는 합산하지 않는다. 배경 실제 음성 보존·모든 화면 이탈 경로는 미검증이다. 상세는 일일 보고의 CUE-01/02를 따른다.

### 기존 Beam·힌트 평가 기록

계획은 docs/plan/archive/stt-content-evaluation.md, 준비·실행은 [평가 안내](../guide/stt-content-evaluation.md)를 따른다. Unit은 SttContentProbeTest, 빌드는 Whisper 포함 Debug/Release/Lint/androidTest APK 생성이다. App 계층은 명시 sttContentProbe와 합성 spec을 준 기기 실행이며 실사용 음성 정확도 자동 검증과 다르다. 통과/오류/빈 전사·허용 전사형 불일치를 구분하고 원문은 출력하지 않는다. 초기 준비 단계 이후 빌드·실기기 평가를 진행했다. 최신 결과는 아래 2026-11-20 기기 평가 기록을 따른다.

검증 결과: Unit 203개 실패·오류·생략 0(신규 8개), Whisper 포함 Debug/Release·Lint·androidTest APK 생성 성공. 후속 기기 테스트 소스 변경 후 androidTest APK·Lint 재검증 성공. Debug APK에만 평가 JNI와 Kotlin 클래스가 있고 Release에는 없음을 확인했다. 이 문장은 기기 실행 전 준비 결과이며, 이후 실제 A/B 수치와 PR #22 앱 복구 확인은 아래 후속 기록에 남겼다. 제품 인식 개선 완료와는 구분한다.

2026-11-20 후속: 기기 smoke 2회에서 마이크/JNI·동일 PCM 불변 비교는 완료됐다. 첫 회 발화 포함 미확인, 둘째 회 사용자가 발화 시점 누락을 확인해 정확도 평가에서는 제외한다. 첫 회 후 기존 APK/테스트 APK 및 모델 해시 복구를 확인했다. 발화 시점 보완용 테스트 안내 창을 추가했고 해당 APK/Lint 및 실제 창 동작·발화 확인·최종 복구를 별도 검증한다.

### 2026-11-20 안내 창 적용 후 유효 smoke 1회
- S23+, base 모델 SHA-256 60ed5bc3dd14eea856493d334349b405782ddcaf0028d4b5df4088345fba2efe, 작업 기준 7b14cf5+dirty. 사용자가 ‘지금 말하세요’를 보고 지정 오전/이후 문장을 발화했다고 확인했다.
- 16kHz 240000 samples(15초), greedy→beam5, 양쪽 VAD 미적용. 동일 PCM 불변 검사 및 androidTest 1개 통과. 두 방식 모두 사전 허용 전사형과 일치하고 오전·시각·이후 표현 검출도 true였다.
- 모델 로딩 포함 greedy 3257ms, beam5 3770ms. 단일 화자·단일 문장·한 순서의 1회이므로 정확도·속도 우열이나 오인식 해결로 일반화하지 않는다. 첫 두 실행은 발화 미확인/시점 누락으로 품질 비교에서 제외했다.
- 안내 창 추가 후 androidTest APK·Lint 재통과. 테스트 창 finally 정리와 AudioRecord 해제, 제품 세션에 결과를 전달하지 않는 경계를 자체 검토했다. 원문/음성 저장은 추가하지 않았다.
- 종료 후 기존 앱과 테스트 APK를 재설치하고 각각 백업과 같은 SHA-256(230aa683…d2327 / eb3c380d…2f6ff), Whisper·VAD 모델의 원래 해시 보존을 확인했다. 현재 기기는 평가 APK가 아닌 기존 앱이다.
- 다음 품질 평가는 실행 순서 교차·오후/이전/정상 역명 등 사례 확장이다. 제품 설정 변경·커밋·push·PR 변경은 이번 검증에서 하지 않았다.
### 2026-11-20 순서 교차·시간 표현 추가 평가
사용자가 기기 안내를 보고 세 회 모두 지정 문장을 발화했다고 확인했다. 기존 평가 도구·모델·15초/16kHz 입력을 그대로 사용했으며 코드 변경은 없다. 각 회차는 새 녹음이고 그 회차 안에서만 두 디코더가 동일 PCM을 사용한다. 두 모드 모두 VAD 미적용이다.

| 사례 | 디코딩 순서 | Greedy 허용 전사형 일치 / 로딩 포함 ms | Beam5 허용 전사형 일치 / 로딩 포함 ms |
|---|---|---|---|
| 오전 아홉 시 반 이후 반복 | Beam5→Greedy | true / 3419 | true / 3765 |
| 오후 두 시 이후 | Greedy→Beam5 | true / 3239 | true / 3756 |
| 오전 아홉 시 반 이전 | Beam5→Greedy | true / 3323 | true / 3693 |

- 세 회차 모두 androidTest 1개씩 통과, 동일 PCM 불변 검사 통과, 두 방식 모두 해당 오전/오후·시각·이전/이후 검출 true. 이전 유효 smoke를 합하면 지정 문장 3종·녹음 4회에서 두 방식 각각 4/4 허용 전사형과 일치했다. 앞선 발화 미확인/시점 누락 실행 2회는 이 집계에 포함하지 않는다.
- 이 표본에서는 Beam5의 내용 정확도 이득을 관찰하지 못했고 로딩 포함 경과 시간은 4회 모두 Greedy보다 길었다. 실행 순서를 교차했지만 단일 기기·화자·작은 표본·캐시·부하 한계가 남는다. 일반 우열·오인식 해결로 단정하지 않고 제품 디코더 기본값을 변경하지 않는다.
- 정상 발화만으로는 기존 ‘5전/2요’ 오류 개선을 평가할 수 없다. 후속 후보는 정상 역명·자연 발화의 동일 PCM 비교이며 실험 조건과 사례를 실행 전에 고정한다. 이 실험은 AI 조건 해석이나 앱 제어 품질을 검증하지 않는다.
- 원문과 PCM을 파일·로그에 저장하지 않았다. 원문 없는 회차 메타데이터는 Git 제외 artifacts에만 보관한다. 이번 변경은 이 계획과 검증 기록의 결과 추가이며 동작/소유권 문서는 변경하지 않는다.
- 추가 평가 종료 후에도 기존 앱·테스트 APK 복구 성공과 백업 해시 일치, Whisper·VAD 모델의 기존 해시 보존을 재확인했다. 기존 MainActivity를 열었으며 커밋·push는 실행하지 않았다.

### 2026-11-20 자연 발화·역명 추가 평가
실행 전에 오전/이후·용산→광주송정·서대전→동대구의 지정 문장 3개를 고정했다. 사용자는 세 회 모두 기기 안내를 보고 지정 문장을 평소처럼 자연스럽게 발화했다고 확인했다. 발화 속도는 정량 측정하지 않았으므로 이전 회차보다 실제로 빨랐다고 단정하지 않는다. 기존 도구/모델/16kHz·15초를 유지했고 각 회차 안에서만 같은 PCM을 양 모드에 재사용했다. 양쪽 VAD 미적용이며 제품 코드는 변경하지 않았다.

| 사례 | 순서 | Greedy 전체 일치 / 로딩 포함 ms | Beam5 전체 일치 / 로딩 포함 ms | 표현 검출 관찰 |
|---|---|---|---|---|
| 오전 아홉 시 반 이후 서울→부산 | Greedy→Beam5 | true / 3307 | false / 3731 | Greedy 모든 지정 표현 true, Beam5 destination(부산)만 false |
| 모레 용산→광주송정 | Beam5→Greedy | true / 3270 | true / 3638 | 양쪽 날짜·출발역·도착역 true |
| 내일 서대전→동대구 | Greedy→Beam5 | false / 3235 | false / 3738 | Greedy destination(동대구) false, Beam5 날짜·출발역·도착역 true |

- 세 회차 androidTest와 동일 PCM 불변 검사 통과. 이번 회차의 사전 허용 전사형 전체 일치는 Greedy 2/3, Beam5 1/3이다. 기존 유효 4회를 합하면 Greedy 6/7, Beam5 5/7이며 이는 고정 문장/단일 화자 표본 집계이지 일반 정확도가 아니다. 앞선 발화 미확인/시점 누락 2회는 제외했다.
- Beam5에서 부산 문자열이 검출되지 않은 사례가 있었고, 반대로 동대구 문자열은 Beam5에서만 검출됐다. 문자열 포함 플래그는 의미 슬롯 판정이 아니며 원문이 저장되지 않아 대체 단어·누락·오류 원인을 복원할 수 없다. 동대구 회차의 Beam5 전체 불일치가 조사/요청 끝부분 오류라고 추정하지 않는다.
- Beam5는 유효 7회 모두 모델 로딩 포함 경과 시간이 Greedy보다 길었다. 정확도 이득이 일관되지 않아 현재 기본 Greedy를 유지하고 Beam5 일괄 적용은 보류한다. beam 후보 검토의 결과이지 기존 오전/이후 오류 해결을 뜻하지 않는다. 다른 후보의 평가는 별도 기준으로 진행한다.
- 원문·PCM 저장/전송은 추가하지 않았고 원문 없는 메타데이터만 Git 제외 artifacts에 남겼다. 이번에는 계획/검증 기록만 갱신했으며 동작·소유권 불변이므로 다른 문서는 갱신하지 않았다.
- 종료 후 기존 앱·테스트 APK를 복구해 백업 SHA-256과 일치함을 확인했다. Whisper/VAD 모델 해시도 기존과 같으며 기존 앱 화면을 열었다. 커밋·push·PR 변경은 실행하지 않았다.

## STT 어휘 힌트 평가 경로 (2026-11-20)

계획: docs/plan/archive/stt-prompt-evaluation.md. 기존 명시 SttContentProbeDeviceTest에서 comparison=rail-vocab-v1이면 Greedy/고정 힌트 Greedy를 비교한다. comparison 생략 시 기존 beam5, candidateFirst 생략 시 beamFirst 의미를 유지한다. inputKind=silence는 빈 accepted 목록만 허용하고 accepted=null/별도 unexpectedText로 TEXT·EMPTY·ERROR를 구분한다. 입력 설정 오류는 녹음 전에 거부한다. 실제 실행 spec은 평가 guide를 따른다.

- Unit: :app:testDebugUnitTest 211개 실패·오류·생략 0. 신규 모드 선택·순서·무힌트 baseline/Beam 보존·고정 힌트·알 수 없는 설정 거부·발화/무발화 정답 분리 8개 포함.
- Integration: Whisper 포함 :app:assembleDebug :app:assembleRelease :app:lintDebug :app:assembleDebugAndroidTest 성공(전체 명령은 계획에 기록). APK 내부 평가 JNI/Kotlin은 Debug에만 있으며 Release에 없음을 확인했다.
- 로컬 합성 spec 20개(발화 18/무발화 2)와 힌트 UTF-8 해시를 준비했고 목록 조건 및 Git 제외를 확인했다. 이는 평가 실행 증거가 아니다. 정규화 의미 판정은 실제 음성 정확도·JNI 로딩 검증과 다르다.
- App: 새 JNI 인자·고정 힌트·무발화 안내·기존 Beam 호환을 실기기에서 아직 실행하지 않았다. 이전 PR #23의 7회 결과는 이 후보의 결과로 재사용하지 않는다. 기기 APK는 변경하지 않았다.
- 검증 명령 미정의(실사용 STT 정확도·제품 전체 App 자동 검증). 명시 기기 smoke와 고정 평가, 사용자 실제 발화 확인, 기존 앱/테스트 APK 백업·복구를 별도로 수행해야 한다.
### 어휘 힌트 실기기 smoke 1회 (2026-11-20)

- S23+ / Android 15, ed5fa0e+dirty 평가 APK. 기존 앱·테스트 APK를 먼저 로컬 백업했고 base/VAD 모델 해시를 확인했다. 실제 음성·전사 원문은 수집/보관하지 않았다.
- 사용자가 기기의 ‘지금 말하세요’ 안내를 보고 지정한 오전 아홉 시 반 이후 서울→부산 문장을 발화했다고 확인했다. 16kHz/240000 samples(15초), Greedy→rail-vocab-v1, 양쪽 VAD 미적용이다.
- 변경된 JNI 인자의 실제 호출과 디코딩 반환, 입력 PCM 불변 검사, 기기 테스트 1개 통과. 두 모드 모두 사전 허용 전사형 일치 true 및 날짜/시각/오전/이후/출발역/도착역 문자열 검출 true였다.
- 모델 로딩 포함 경과 시간은 Greedy 3368ms, 힌트 Greedy 3581ms. 힌트 SHA-256은 139fc8861bf6495a589da6c965097032a21e171974a3c3b56b64e706726d5fec로 준비 목록과 일치한다.
- 새 경로 작동을 확인한 smoke이며 20회 고정 평가의 분모에는 포함하지 않는다. 단일 발화로 정확도 이득·오인식 해결·속도 우열을 판단하지 않는다.
- 무발화 집계/안내, 짧은 답변, 기존 Beam 호출의 새 ABI 호환과 고정 평가 20회는 아직 기기에서 확인하지 않았다. 이전 PR #23의 결과를 이 후보의 증거로 재사용하지 않는다.
- 시험 종료 후 기존 앱과 테스트 APK 재설치가 성공했고 둘 다 백업 SHA-256과 일치했다. Whisper/VAD 모델 해시도 시험 전과 같음을 확인하고 기존 MainActivity를 열었다. 기기 복구 완료이며 커밋·push·기존 PR 변경은 하지 않았다.

### 무발화·짧은 답변 준비 smoke (2026-11-20)

사용자는 첫 회차에 주변 말소리·음악 없이 5초 동안 말하지 않았고, 이후 기기 안내를 보고 ‘네’, ‘두 명’을 각각 한 번 발화했다고 확인했다. ed5fa0e+dirty의 기존 평가 APK·동일 모델/힌트 해시를 유지했다. 각 회차 안에서만 PCM을 재사용했으며 불변 검사와 기기 테스트 1개씩 모두 통과했다. 양 모드 VAD 미적용이다.

| 입력 | 순서 | Greedy 결과 / 로딩 포함 ms | 힌트 Greedy 결과 / 로딩 포함 ms |
|---|---|---|---|
| 무발화 5초 | Greedy→힌트 | TEXT, unexpectedText=true / 3616 | TEXT, unexpectedText=true / 11352 |
| 네 | Greedy→힌트 | accepted=true / 3333 | accepted=true / 3831 |
| 두 명 | 힌트→Greedy | accepted=true / 3428 | accepted=true / 16079 |

- 무발화의 accepted는 null이며 두 방식 모두 임의 문자열을 출력했다. 시험은 정상 실행됐지만 무발화 내용 품질은 통과가 아니다. 실제 출력 원문을 보관하지 않아 힌트 어휘가 복사됐는지, 구체적 표현이 무엇인지는 확정하지 않는다. PR #22 VAD 회귀나 힌트로 새로 생긴 환각이라고 단정하지 않는다.
- 짧은 답변 두 개는 명시 정답과 일치했다. 이 두 입력에서는 문장 확장이 관찰되지 않았으나 모든 짧은 발화의 보존 증거는 아니다. 두 명/2명 중 실제 어느 표기인지는 원문 미보관으로 구분하지 않는다.
- 힌트의 무발화 11352ms와 두 명 16079ms는 같은 회차 기준선보다 길었다. 모델 로딩 포함 시간이고 기기 부하·발열·fallback 등을 따로 계측하지 않아 지연 원인과 재현성은 확인 필요다. 속도 우열을 일반화하지 않고 제품 적용을 보류한다.
- 이 세 회차도 고정 평가 20회의 분모에 포함하지 않는 준비 smoke다. 기존 오전 문장 smoke와 합쳐 발화 3종은 양 모드 모두 정답과 일치했고, 무발화 1회는 양 모드 모두 임의 TEXT였다. 이전 beam 비교의 7회와 합산하지 않는다.
- 20회 평가 확대 전에 긴 지연/무발화 관찰을 조건·순서 교차로 재현할 필요가 있다. 코드·기본 디코더·힌트를 추측으로 수정하지 않는다. 기존 Beam의 새 JNI 인자 호환과 남은 고정 평가·회귀는 미완료다.
- 이번 변경은 실제 관찰·한계를 계획/검증 문서에 추가하는 것으로, 동작·구조·소유권이 불변이므로 다른 문서 동기화와 새 코드 review·빌드 반복은 생략한다. 실제 음성·전사 원문·기기 화면은 저장하지 않았다.
- 종료 후 기존 앱·테스트 APK 설치가 모두 Success로 끝났고 각각 백업 SHA-256과 일치했다. Whisper/VAD 모델 해시 보존과 기존 MainActivity 실행도 확인했다. 복구 도중 설치가 지연됐고 사용자는 설치·보안 확인 화면이 있다고 답했으나 정확한 문구·완료 원인은 확인하지 않았다. 보안 설정을 변경하거나 확인 버튼을 자동 조작하지 않았다. 최종 복구 완료이며 커밋·push·기존 PR 변경은 하지 않았다.

### 실행 순서 교차 재현 시험 (2026-11-20)

사용자는 첫 회차에 말소리·음악 없이 5초 동안 말하지 않았고 다음 회차에 기기 안내를 보고 ‘두 명’을 한 번 발화했다고 확인했다. 코드·힌트·모델·길이는 그대로이며, 이전 해당 사례와 디코더 실행 순서만 교차하도록 설정했다. 회차 간에는 새 녹음이므로 동일 음원의 순서 효과 대조 실험은 아니다. 각 회차 안에서는 동일 PCM 불변 검사와 기기 테스트를 통과했다.

| 입력 | 이번 순서 | Greedy 결과 / 로딩 포함 ms | 힌트 결과 / 로딩 포함 ms |
|---|---|---|---|
| 무발화 5초 | 힌트→Greedy | TEXT, unexpectedText=true / 3643 | TEXT, unexpectedText=true / 17733 |
| 두 명 | Greedy→힌트 | accepted=true / 3393 | accepted=false / 4048 |

- 무발화는 순서를 바꾼 이번 회차에도 두 방식 모두 임의 문자열을 출력했다. 힌트 지연은 앞선 11352ms에 이어 이번 17733ms로 관찰됐지만 부하·열·디코더 fallback을 따로 측정하지 않아 원인과 일반 성능을 단정하지 않는다. 양쪽 VAD 미적용이므로 PR #22의 VAD 회귀가 아니다.
- ‘두 명’에서 앞선 힌트 16079ms의 긴 지연은 이번 4048ms로 재현되지 않았다. 대신 이번 힌트 출력이 사전 허용 전사형(두 명/2명)에 불일치했고 같은 입력의 Greedy는 일치했다. 실제 출력 원문을 보관하지 않아 확장/대체/누락 중 어떤 오류인지 확인할 수 없다. 순서가 오류 원인이라고 단정하지 않는다.
- 현재 준비/재현 입력은 발화 4회(양쪽 중 Greedy 4/4, 힌트 3/4 일치), 무발화 2회(양쪽 모두 2/2 임의 TEXT)다. 20회 고정 평가의 결과가 아니며 기존 beam 평가와 합산하지 않는다.
- 현 후보를 제품에 적용할 근거가 확보되지 않았고 회귀·지연 위험을 관찰했으므로 기본 Greedy와 제품 정책을 유지한다. 고정 20회 평가는 아직 수행하지 않았고, 확대 필요성은 별도 판단 사항이다. 미수행을 완료로 표시하지 않는다.
- 결과·한계를 계획과 검증 기록에 추가했다. 코드 변경이 없어 새 빌드·코드 review는 반복하지 않았다. 원문 없는 로컬 메타데이터만 Git 제외 경로에 남겼고 음성·전사 원문을 저장하지 않았다. 기존 Beam 비교의 새 JNI 호출 호환도 아직 별도 실기기 확인 전이다.
- 시험 후 기존 앱·테스트 APK 설치가 모두 성공했고 각각 백업 SHA-256과 일치했다. Whisper/VAD 모델도 시험 전 해시와 같으며 기존 앱을 실행했다. 최종 복구 완료. 커밋·push·PR 변경은 하지 않았다.

### 기존 Beam 경로의 새 JNI 호환 확인 (2026-11-20)

- 소스 fb02a2b, S23+/Android 15에서 comparison/candidateFirst/inputKind를 생략한 기존 spec으로 명시 기기 테스트 1회를 실행했다. beamFirst=true, 지정 문장은 내일 서울→부산의 합성 요청이며 사용자가 기기 안내를 보고 한 번 발화했다고 확인했다.
- 결과는 comparison=beam5, inputKind=speech, order=beam5-greedy, promptId/promptSha256=null이었다. 새 nullable prompt JNI 인자에서도 두 호출이 완료됐고 동일 PCM 불변 검사 및 기기 테스트를 통과했다.
- 16kHz/240000 samples(15초), 양 모드 VAD 미적용. Beam5는 사전 허용 전사형 일치 true·3629ms, Greedy는 true·3240ms였다. 날짜·출발역·도착역 문자열 검출도 모두 true. 시간은 모델 로딩 포함이다.
- 기존 기본 비교 선택·beamFirst 순서·무힌트 의미를 이번 실제 실행에서 확인했다. 기존 Beam 옵션의 모든 조합/환경을 검증했다는 의미는 아니며 힌트 준비 6회나 이전 PR #23 정확도 집계에 이 호환 1회를 합산하지 않는다.
- 고정 평가 20회와 제품 전체 통합은 여전히 미수행이다. 힌트 적용 보류 판단은 유지한다. 코드 변경 없이 결과만 기록하므로 Unit·빌드·Lint 재실행과 새 코드 review는 생략했다.
- 시험 후 기존 앱·테스트 APK가 모두 복구됐고 백업 APK 해시와 일치했다. Whisper/VAD 모델 해시 보존과 기존 MainActivity 실행도 확인했다. 이번 추가 기록은 문서 2개이며 아직 커밋하지 않았다.

## 미해결 질문 출구 (2026-11-22)

계획: [pr25-time-range.md](../../../plan/pr25-time-range.md) 작업 조각 2. 기준선 main `300e829`.

- Unit: `:app:testDebugUnitTest` 212개 통과(main `300e829` 기준), PR #25 머지 뒤 main `e036397` 위로 옮겨 225개 통과(새 사례 `미해결 출구는 AI 없이 미해결 항목만 뺀 사본으로 다음 질문에 간다`: 엔진 추가 호출 없음, 원래 해석의 `unresolved` 보존, 다음 질문 이동, 미해결 질문 밖에서는 무시).
- Integration/빌드: `:app:assembleDebug :app:assembleRelease :app:lintDebug :app:assembleDebugAndroidTest` 성공(두 기준 모두). Lint 오류 0.
- App(E2E): SM-X520(Android 16), PR #25 정리본과 합친 debug 빌드(실제 Gemma GPU·Whisper, `engineKind` `OCR_AI_TTS_REAL_STT_REAL`). "내일 서울에서 부산 3시 전에" → 미해결 질문("내일 · 3시 전")에서 출구를 누르자 진단 로그에 `request.unresolvedDropped`(count 2)가 남고, 같은 질문 없이 출발 시각 질문으로 넘어갔다. 엔진 추가 호출은 없었다. 원문 기록 스위치가 켜진 기기였으며 합성 문장만 넣었다.
- 함께 본 엔진 동작(이번 변경 밖): 날짜를 코드가 계산해 첫 확인에 "11월 23일"이 나왔는데도 모델이 넣은 "내일"이 `unresolved`에 남아 미해결 질문이 생겼다.

## AI 해석 숫자 날짜 계산과 날짜 unresolved 정리 (2026-11-22)

계획: [pr25-time-range.md](../../../plan/pr25-time-range.md)의 갤탭 확인에서 나온 후속(팀장 결정, AI 코드 작은 변경). 기준선 main `1e03559`.

- Unit: `:app:testDebugUnitTest` 229개 통과(`CheckTravelDateTest` 10개: 숫자 날짜 계산, 연말, 기간·다음 달·없는 날짜·다른 날짜 표현은 모델 값 유지, 코드가 확정한 날짜의 unresolved 제거, 섞인 항목·모델이 정한 날짜의 항목 유지).
- Integration/빌드: `:app:assembleDebug :app:assembleRelease :app:lintDebug :app:assembleDebugAndroidTest` 성공. Lint 오류 0·경고 18(기준선과 같음).
- App(E2E, 머지 뒤): SM-X520, #28과 같은 debug 빌드(실제 Gemma GPU·Whisper). "22일 수원역에서 서울 가고싶어" → 모델은 여전히 날짜를 내지 않았지만(`{"conditions":{"departureStation":"수원","arrivalStation":"서울"}}`) 해석 결과 `travelDate` 2026-11-22, 첫 확인 "11월 22일, 수원에서 서울까지 열차를 찾고 싶으신 거죠?"(진단 로그, 팀장 확인).
- 미실행: "내일 서울에서 부산 3시 전에"의 미해결 질문에 "3시 전"만 남는지(Unit으로만 확인), 기기 `TripJsonTest`, 기기 평가 세트 재측정(AI 담당 영역).

## 화면 추론 2차 1단계: 행동 목록 번호 형식 (2026-11-22)

계획 [screen-reasoning-general.md](../../../plan/screen-reasoning-general.md) 1단계. 기준선 main `712214f`.

- Unit: `node --test tools/screen-reasoning/eval.test.mjs tools/screen-reasoning/run-ai.test.mjs` 20개 통과(새 사례: 행동 목록 생성, 번호 판정·무효 코드 `NO_ACTION`, `format` 집계, 고를 수 없는 정답 알림, 보낼 사본의 `actions`). `:app:testDebugUnitTest` 통과(제품 코드 변경 없음).
- Integration/빌드: `:app:assembleDebug :app:assembleRelease :app:lintDebug :app:assembleDebugAndroidTest` 성공, Lint 오류 0.
- Integration(기기): SM-X520에서 `ScreenReasoningPromptTest` 7개 통과(`am instrument -e class`; `connectedDebugAndroidTest`는 모델 삭제 때문에 쓰지 않음).
- 사례 검사: `eval.mjs check`로 연습 9·봉인 6·봉인 30 모두 오류 0, 형식 2로 고를 수 없는 정답 0.
- App(E2E): SM-X520에서 `run-ai.mjs --prompt sr-v4` → `score` 4회 실행(화면 켜 둠). 첫 판은 좌석 화면 토큰 초과(2,083)로 엔진 오류 3회라 버리고 꺼진 요소를 입력에서 뺐다. 연습 9×3, 봉인 6×3, 봉인 30×1에서 형식 무효 0, 시간 초과 0, 토큰 초과로 답을 못 받은 시도 2. 실행 뒤 기기 실행 폴더 삭제, 접근성 서비스 재활성화, 화면 설정 복구를 확인했다.
- 정답률은 성공 기준이 아니라 결과로 [2026-11-22 보고](../../../reports/2026-11-22.md)에 적었다.

## 안내 카드 투명 여백 터치 가로챔 수정 (2026-11-23)

기준선 main `1612871`. 카드 창의 그림자용 투명 여백(위아래 20dp, 좌우 12dp)이 대상 앱 터치를 받던 결함이다. 갤탭 입력 로그(`InputDispatcher`)에서 접힌 알약 위 코레일톡 '전체메뉴' 터치가 카드 창으로 전달된 것을 확인했다.

- Unit: `:app:testDebugUnitTest` 264개 통과(오버레이 창 배치는 JVM 테스트 대상 아님).
- Integration/빌드: `:app:assembleDebug :app:assembleRelease :app:lintDebug :app:assembleDebugAndroidTest` 성공, Lint 오류 0·경고 18.
- App(E2E): SM-X520(실제 Gemma GPU debug 빌드, debug 명령으로 요청 입력). 안내 중 카드를 접고 수정 전과 같은 좌표(2070,1271)를 눌렀다. 수정 전에는 카드 창이 터치를 받았고, 수정 후에는 코레일톡 창이 받아 전체메뉴가 열렸다. 이어서 `SCREEN_UNKNOWN` 복구 카드의 뒤로 가기로 첫 화면에 돌아와 안내가 재개됐다(`recovery.back SENT` → `recovery.resume by BACK`). 같은 날 '나의 티켓' → 로그인 화면(`LOGIN_BEFORE_BOOKING`, OFF_PATH)에서도 뒤로 가기 복귀를 확인했다. 예약·결제는 누르지 않았다.
- 화면 변화: 카드 그림자 대신 2dp 테두리를 쓴다. 회전 시 창 폭을 다시 계산한다(회전 실기기 확인은 하지 않음).

## PR #29 최신 main 반영 검증 (2026-11-22)

- 기존 평가 브랜치 `7e315e3`와 main `1612871`을 커밋 없이 로컬 병합했다. 충돌은 같은 날짜 보고서의 add/add 1개였다. AI 보고 133줄과 STT 보고 97줄을 본문 변경 없이 보존하고 제목 계층만 맞췄다. main의 앱·AI 코드와 문서는 그대로 반영했다.
- 기존 보고의 Whisper 포함 전체 명령(`:app:testDebugUnitTest :app:assembleDebug :app:assembleRelease :app:lintDebug :app:assembleDebugAndroidTest`) 재실행: BUILD SUCCESSFUL 1분 39초, 133태스크 중 32실행·101재사용. Unit 265개 실패·오류·생략 0, Lint 오류 0·경고 18·힌트 2.
- SDK dexdump의 정의된 SttContentProbe 클래스는 Debug 1개·Release 0개다. readelf로 확인한 평가 JNI 동적 export도 각각 1개·0개이며 양쪽 APK에 Whisper native 라이브러리가 포함됐다. DEX 안의 이름 문자열 출현 수는 클래스 정의 수로 세지 않았다.
- 기존 평가 Kotlin/JNI·Unit 4개는 병합 전과 동일하다. main 대비 Android 차이도 원래 PR #29의 평가 소스 4개뿐이다. 제품 decoder·정규화·고정 정답·기기 실행 절차를 추가 수정하지 않았다.
- 문서 10개의 상대 링크 180개·제목 링크 3개, 보고서 양쪽 본문 보존, 충돌 표식·공백 검사를 통과했다. 보조 스크립트·보고서 원본 사본·빌드 로그는 Git 제외 artifacts/stt-main-sync/에 보관했다.
- App(E2E)·실제 JNI 호출·발화 재평가는 이번에 미실행이다. 기기 설치·모델 변경·원문 기록을 하지 않았다. 이전 4/7과 CUE 결과는 기존 APK의 기록이며 최신 main의 실제 동작 통과로 해석하지 않는다. 로컬 병합 커밋과 원격 PR 갱신은 사용자 승인 후 진행한다.

## STT 구간 진단 평가기 연결 (2026-11-22)

계획은 [stt-field-evaluation.md](../../../plan/stt-field-evaluation.md), 입력·결과는 [연결 안내](../guide/stt-field-evaluation.md)를 따른다. 착수 main `1612871`에 필요한 PR #29 `0b98daa`·PR #30 `84b3ff7` 구현을 재사용했고 PR #33의 고정 정의를 코드로 연결했다. 일반 앱 재확인으로 범위를 넓히지 않았다.

- Unit: :app:testDebugUnitTest 307개, 실패·오류·생략 0. 기존 265개와 선행 분류기 28개, 새 연결 14개다. 고정 8회·정답 대안·UTF-16 구간, 손상 표기·짧은 답변·OTHER, legacy 생략, 잘못된 spec, null/blank/모호함/상한·원문 미포함을 확인했다.
- Integration/빌드: Whisper 포함 :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease :app:lintDebug :app:assembleDebugAndroidTest 성공, 2분 15초, 133태스크 중 108실행·25재사용. Lint 오류 0·경고 18·힌트 2. 정의된 SttContentProbe 및 평가 JNI export는 Debug 1개·Release 0개이고, 추가한 SttErrorClassifier·SttFieldEvaluation도 Release DEX에 없다.
- Integration(JSON): S23+ SM-S916N / Android 15에서 #fieldDiagnosticsFromSyntheticText 1개 0.036초 통과. 마이크·모델 호출 없이 합성 오전→5전 치환 1회·이후→2요 치환 2회와 null·무발화 직렬화를 확인했다. 실제 손상된 발화를 수집한 결과가 아니다.
- App(평가 경로): buildRef=0b98daa+dirty, referenceSet=fixed-eight-v1, nf-am-1 실제 발화 1회. 사용자가 준비 버튼과 안내에 따른 지정 문장 1회 발화를 확인했다. 대기 3995ms 후 COUNTDOWN→RECORDING→양쪽 DECODING, 16kHz 240000 samples·입력 불변을 확인했다. 양쪽 TEXT·accepted=true·fieldErrors MATCH/거리 0/빈 byField다. 모델 로딩 포함 시간은 Greedy 3486ms·후보 3364ms, 명시 테스트 전체 30.447초다.
- 이 1회는 연결 확인이다. 고정 8회 전체 재평가·실제 오인식 상태의 구간 진단·입력 종료 비교·정확도 개선·제품 App(E2E)는 미검증이며 기존 4/7과 합산하지 않는다. 검증 명령 미정의(제품 STT 정확도·코레일톡 전체 App 자동 검증).
- 기존 앱·계측 APK로 복구하고 설치 파일 SHA-256 295e278b…9430f / eb3c380d…2f6ff, Whisper/VAD 해시 보존, 원문 OFF·Idle·RECORD_AUDIO 실행 종료를 확인했다. 실제 전사·음성·화면은 저장하지 않았고 원문 없는 결과·빌드 로그·APK 백업은 Git 제외 artifacts/stt-field-evaluation/에만 둔다.

## 게시용 적용 자동 검증 (2026-11-23)

최신 main `de1b8b5`에 선행 PR #29/#30/#33/#34의 변경과 첫 연결 `4489b2c`를 구분해 적용한 `codex/stt-field-publication-jinse`의 실제 작업 파일로 검증했다. 선행 PR은 조회 시 미병합이며 main 반영 완료가 아니다. 제품 main 소스·빌드 설정은 최신 main, Debug·Unit·계측 소스는 원본 `4489b2c`와 같다.

- Whisper 포함 `:app:testDebugUnitTest :app:assembleDebug :app:assembleRelease :app:lintDebug :app:assembleDebugAndroidTest` 성공, 3분 2초·133개 태스크 실행. Unit 307개 실패·오류·생략 0. Lint 오류 0·경고 18·힌트 2.
- SttContentProbe·SttErrorClassifier·SttFieldEvaluation 정의는 Debug 각각 1개·Release 0개, 평가 JNI decode export는 Debug 1개·Release 0개. 양쪽 Whisper 포함과 APK 3개 해시를 확인했다.
- 이번 APK의 기기 설치·합성 JSON·실제 발화는 실행하지 않았다. 기존 기기 결과를 이번 빌드의 기능 성공으로 대체하지 않는다. 모델·녹음·제품 설정 변경과 오인식 개선은 없다.
- 상세 범위·미검증·게시 기준은 [게시용 계획](../../../plan/stt-field-publication.md), [일일 보고](../../../reports/2026-11-23.md)를 따른다. 빌드·XML·APK 원본은 Git 제외 artifacts/stt-field-publication에만 둔다.

## 여러 유형 승객 무한 반복 수정 (2026-11-23)

기준선 main `de1b8b5`. 팀장이 갤탭에서 발견한 결함이다. 어른 1·경로 1 요청에서 인원 화면 ↔ 조회 화면 안내가 끝없이 반복됐다(진단 로그 10:28~10:29: `passengers.evaluate`와 `form.evaluate`가 번갈아 반복). 화면 덤프로 확인한 원인은 이렇다. 여러 유형을 적용하면 조회 화면 인원 칸이 '인원, 2명, 버튼'처럼 합계만 보이는데, 규칙(`readCounts`)이 유형별 숫자를 찾지 못해 0명으로 읽었다. 그 결과 인원이 다르다고 보고 인원 화면을 다시 열었다.

- Unit: `KorailFlowRulesTest`에 재현 사례를 추가했다. 수정 전 실패, 수정 후 통과. `:app:testDebugUnitTest` 265개 통과.
- Integration/빌드: `:app:assembleDebug :app:assembleRelease :app:lintDebug :app:assembleDebugAndroidTest` 성공, Lint 오류 0·경고 18.
- App(E2E): SM-X520(실제 Gemma GPU debug 빌드, debug 명령으로 '12월 10일 전주에서 울산 오후 1시 이후' 입력, 승객 어른 1·경로 1, 안내 모드)에서 확인했다. 조회 화면 '인원, 2명'에서 인원 화면 안내 → 어른 1·경로 1 확인 → '선택 완료' 안내 → 조회 화면으로 돌아와 인원 화면을 다시 열지 않고 '확인한 조건으로 열차 조회'로 진행했다. 조회·예약은 누르지 않았다.
- 한계: 합계만 보이는 칸은 유형을 알 수 없다. 그래서 인원 화면을 확인하기 전의 합계는 인정하지 않는다(처음 한 번은 인원 화면을 연다).

## STT 게시용 브랜치 main b298d11 반영 (2026-11-23)

기준은 첫 연결 cf278a8과 main b298d11의 미커밋 병합 작업 파일이다. main의 승객 화면 반복 수정(#36)·AI 보고 수치를 반영하고 검증 문서 한 곳의 충돌에서 양쪽 기록을 보존했다. 평가 코드는 원본 4489b2c, 제품 main·승객 Unit은 b298d11과 같음을 Git blob으로 확인했다.

- Whisper 포함 Unit·Debug/Release/Lint/androidTest APK 빌드 성공, 41초·133태스크 중 29실행·104재사용. Unit 308개 실패·오류·생략 0. main의 새 승객 회귀 1개를 포함한다.
- Lint 오류 0·경고 18·힌트 2. SttContentProbe·SttErrorClassifier·SttFieldEvaluation 클래스는 Debug 각각 1개·Release 0개, 평가 decode JNI export는 Debug 1개·Release 0개. Whisper 양쪽 포함·APK 3개 해시 확인.
- 기기 설치·발화·모델 교체는 하지 않았다. 합성 JSON·실제 발화는 새 APK에서 미검증이다. 첫 연결의 과거 기기 결과와 구분한다.
- 상세는 [11월 23일 보고](../../../reports/2026-11-23.md#최신-main-b298d11-반영-후-자동-검증-2026-11-23)를 따른다. 병합 커밋·push·PR 게시는 별도 승인·요청을 따른다.

## 기존 PR #29 통합 준비 (2026-11-23)

새 PR을 만들지 않고 기존 #29에 분류기(#30)·정답 구간 정의(#33)·첫 연결을 모으는 변경안이다. 통합 회귀·앱 오류 인계(#34)는 STT main diff에서 분리하고 관련 PR로 연결한다.

- #29 원래 head 0b98daa를 커밋 없이 병합하고, 충돌 해결 직후 전체 추적 트리가 기존 검증된 d934611과 같음을 확인했다. 이후 변경은 문서 분리·현황 정리뿐이며 Android 전체 소스와 빌드 입력은 그대로다.
- 기존 Unit 308개·Whisper 포함 Debug/Release/Lint/androidTest APK 및 평가 코드의 Debug 포함·Release 제외 결과를 유지한다. APK 3개 SHA-256과 실제 소스 불변을 대조한다. 새 Unit·빌드·기기 테스트를 실행한 것으로 기록하지 않는다.
- main AI 보고와 STT 관찰을 보존하고 #34에 속한 계획·통합 관찰만 제외한다. 현황판의 중복 #20 행과 현재 PR 관리 설명을 정리한다.
- #29 실제 갱신 후 #30/#33의 코드·정의 포함을 확인하고 대체 관계를 기록하는 순서다. 아직 다른 PR을 닫거나 원격을 변경하지 않았다. 계획은 [PR 통합](../../../plan/stt-pr-consolidation.md), 기록은 [일일 보고](../../../reports/2026-11-23.md#pr-29-통합-준비-2026-11-23)를 따른다.

## 숫자 날짜 뒤 역 이름을 기간으로 오인하던 결함 수정 (2026-11-23)

기준선 main `b298d11`. "대신 해주세요" 시험 중 '12월 10일 전주에서 울산 오후 1시 이후'에서 날짜가 빠져 달력 고르기로 넘어갔다. 진단 로그를 보면 모델은 `departureDate` 키를 썼고, #28의 코드 계산은 '10일 전주'의 '전'을 기간으로 오인해 건너뛰었다.

- Unit: `CheckTravelDateTest`에 재현 사례 추가(수정 전 실패, 수정 후 11개 통과). `:app:testDebugUnitTest` 266개 통과.
- Integration/빌드: `:app:assembleDebug :app:assembleRelease :app:lintDebug :app:assembleDebugAndroidTest` 성공, Lint 오류 0.
- App(E2E): SM-X520에서 같은 문장을 2회 입력했다. 모델 출력은 `departureDate`·`departureTime` 키 1회, 날짜 누락 1회였는데, 두 번 모두 `travelDate` 2026-12-10, 첫 확인 '12월 10일 오후 1시 이후'로 나왔다.
- 같은 시험에서 확인한 것(#36 후속): "대신 해주세요"에서 코레일톡이 어른 1·어린이 1(합계 '2명')일 때 요청 어른 1·경로 1을 합계로 인정하지 않고, 인원 화면에서 구성을 고쳐 적용한 뒤 열차 조회까지 눌렀다. 실기기 조회 화면 표시는 어른+어린이·유아·경증·중증이 모두 '인원, 2명', 경로만이면 '인원, 경로 2명'이었다.
- 새로 발견한 것(이번 범위 밖): 전주 출발로 조회하면 코레일톡이 역 '이용 안내' 팝업(주차장 운영 변경, '확인'·'다시 보지 않기')을 띄운다. 앱이 결과 목록을 찾지 못해 `NO_PROGRESS` → 결과 미확인 복구로 멈췄다.

## 코레일톡 안내 창 일반 처리 (2026-11-23)

기준선 main `649014e`. 전주 출발로 '열차 조회'를 누르면 역 '이용 안내' 창이 떠 앱이 `NO_PROGRESS` → 결과 미확인 복구로 멈추던 결함이다. 팀장 지시로 전주역 문구가 아니라 다른 역·다른 단계의 안내 창도 처리한다. 팀장 결정(2026-11-23)으로 안내 창은 앱이 닫는다. [계획](../../../plan/archive/korail-notice-popup.md)을 따른다.

- Unit: `KorailFlowRulesTest`에 5개, `KorailReservationRulesTest`에 1개를 추가했다. 수정 전 코드에서는 5개가 실패했다. `:app:testDebugUnitTest` 272개 통과. 사례는 아래와 같다.
  - 실기기 덤프 그대로의 전주 안내 창은 '확인'을 누른다('다시 보지 않기'는 누르지 않는다).
  - 확인이 없으면 '닫기'를 누른다.
  - 다음 창은 안내 창으로 보지 않는다: 확인·취소 창, 닫기만 보이는 화면, 입력란이 있는 창, 실기기의 '직통 열차는 없습니다. 환승 열차로 조회하시겠습니까?'(아니오·네) 창.
  - 열차 조회의 기대 변화가 안내 창에서 충족되고, 닫은 뒤 결과 목록을 이어 처리한다.
  - 같은 창은 새 조회를 거쳐도 3번째에 `NOTICE_REPEATED`로 넘긴다. 제안만 한 판단은 세지 않는다.
  - 예매 뒤 안내 창은 닫지 않는다(`BOOKING_RESULT_UNKNOWN`).
- Integration/빌드: `:app:assembleDebug :app:assembleRelease :app:lintDebug :app:assembleDebugAndroidTest` 성공, Lint 오류 0·경고 18.
- Integration/화면-세션: 세션·UI 코드를 바꾸지 않아 실행하지 않았다.
- App(E2E): SM-X520(실제 Gemma GPU debug 빌드)에서 debug 명령으로 '12월 10일 전주에서 용산 오후 1시 이후 어른 한 명'을 입력했다.
  - 대신 해주세요: '열차 조회' SENT → 안내 창(별도 창, 노드 12개)으로 `EXPECTED_MET` → `notice_popup`에서 '확인' SENT(`notice button=확인 dismissed=0`) → 결과 목록 → 조회 옵션 → 결과 읽기 → 열차 선택까지 이어졌다. 좌석 선택 전에 홈 키로 멈췄고 예매는 누르지 않았다.
  - 안내 모드: '열차 조회'를 누르자 안내 창에서 조회가 확정됐다(`rule.committed by GUIDED`). '코레일톡 안내 확인' 카드와 함께 '확인'이 강조됐고, 누른 뒤 결과 목록에서 '열차와 조회 옵션 설정'을 안내했다. 수정 버튼으로 되돌아가지 않았다.
- 시험 방법 주의: 도움 중 `uiautomator dump`를 실행하면 안드로이드가 다른 접근성 서비스를 잠시 끊어 세션이 `SERVICE_LOST`로 끝난다(이번 시험 1회). 도움 중 화면 확인은 debug `screen-dump`와 스크린샷만 쓴다.
- 새로 발견한 것(이번 범위 밖): 전주→울산처럼 직통이 없는 구간을 직통으로 조회하면 코레일톡이 '직통 열차는 없습니다. 환승 열차로 조회하시겠습니까?'(아니오·네) 창을 띄운다. 질문 창이라 앱은 누르지 않으며 화면 미확인 복구로 넘어간다.
- 한계:
  - 같은 창의 반복 상한 2번은 정한 값이다.
  - 아래 화면과 같은 접근성 창에 겹쳐 그려지는 안내 창은 알아보지 못한다.
  - 회전·다른 역 공지·이벤트 창의 실기기 확인은 하지 않았다.

## PR #29 main 649014e 충돌 정리 (2026-11-23)

게시 head 771f3c3에 고정 main 649014e를 커밋 없이 반영하고, verification 충돌 한 곳에서 양쪽 기록을 보존했다. 제품 main·AI 날짜 Unit은 649014e, STT 평가·speech·JNI·빌드 설정은 기존 #29와 같다. AI 담당의 main 수정을 별도 보정하지 않았다.

- Whisper 포함 `:app:testDebugUnitTest :app:assembleDebug :app:assembleRelease :app:lintDebug :app:assembleDebugAndroidTest` 성공. 35초·133태스크 중 28실행·105재사용. Unit 309개 실패·오류·생략 0이며 기존 308개에 AI 날짜 회귀 1개를 포함한다.
- Lint 오류 0·경고 18·힌트 2. SttContentProbe·SttErrorClassifier·SttFieldEvaluation 정의는 Debug 각각 1개·Release 0개, 평가 decode JNI export는 Debug 1개·Release 0개. Whisper 양쪽 포함·APK 3개 해시 확인.
- 기기 설치·합성 JSON·실제 발화는 미수행이다. 모델·STT 설정·평가 정답·원문 수집 정책을 바꾸지 않았다. 새 인식 품질 검증으로 일반화하지 않는다.
- 현재 PR은 #29·#34를 유지하고 #30/#33은 통합 대체 기록 후 종료됐다. 상세는 [일일 보고](../../../reports/2026-11-23.md#pr-29-고정-main-649014e-충돌-정리-2026-11-23)를 따른다. 이 절은 고정 649014e의 검증이며 이후 main을 계속 추적한 결과가 아니다.

## PR #29 평가 준비 취소와 고정 회차 설정 (2026-11-23)

- 기준: #29 `0ebb368`에 main `0676bce`를 반영한 로컬 검토본. 제품 소스·제품 JNI·권한은 main과 같다. [후속 계획](../../../plan/stt-probe-review-followup.md)
- Unit 317개 실패·오류·생략 0. 고정 8회 정상 설정과 Beam·힌트·녹음 길이·순서 불일치 거부를 확인했다.
- Whisper 포함 Debug·Release·androidTest APK 빌드 및 Lint 성공. Lint 오류 0·경고 18·힌트 2. 평가 클래스 3개와 평가 JNI는 Debug에서만 확인했고 제품 Whisper JNI는 양쪽에 있다.
- Android 16 에뮬레이터에 임시 앱 ID로 설치했다. 준비 창 취소, 카운트다운 중 뒤로 가기 및 홈 이동이 `CANCELLED`로 끝났다. 녹음·결과 없이 종료했고 AppOps에서도 해당 패키지의 RECORD_AUDIO 접근을 관찰하지 않았다. 비교 방식·녹음 길이·순서가 다른 설정은 창을 열기 전에 각각 거부됐고, 별도 합성 JSON 계측 1개가 통과했다.
- 같은 에뮬레이터의 1초 합성 입력은 COUNTDOWN → RECORDING → 두 비교 단계에 도달했고 PCM 16000샘플이 유지됐다. 이 시험에 사용한 빈 모델 파일은 예상대로 디코딩 ERROR를 반환했다. 대체 음성·해석의 `HelpFlowTest` 7개도 통과했다.
- 실기기 정상 발화와 새 설치본의 Whisper 디코딩 품질은 미검증이다. 검증 명령 미정의(제품 STT 정확도·코레일톡 전체 App 자동 검증).

## 코레일톡 좌석 체크와 선택 수의 순차 반영 (2026-11-24)

- Unit `:app:testDebugUnitTest` 319개 통과. 체크/문구가 어느 쪽부터 바뀌어도 재확인 후 조작하며, 반영 중 좌석의 다른 호차 재사용을 차단한다. 위치·방향이 어긋난 좌석은 기존 불일치로 처리한다.
- Whisper 포함 `:app:assembleDebug :app:assembleRelease :app:lintDebug :app:assembleDebugAndroidTest` 성공. Lint 오류 0·경고 18·힌트 2.
- App(E2E) SM-X520 Android 16에서 안내 모드로 합성 요청을 시작해 좌석 두 개를 확정하고 예매 안내까지 확인했다. 해당 실행에서 `SEAT_MISMATCH`는 재발하지 않았다. 실제 예매 전 사용자 중단으로 종료했다. [실기기 보고](../../../reports/2026-11-24.md)

## 요청 해석 코드 근거 확인 확장 (2026-12-02)

- 기준선 main `669a5e8`. 모델이 발화에 있는 낱말을 엉뚱한 칸에 넣어 틀린 값을 확정하던 사례를 코드 확인으로 막는다(`ChoiceCheck.kt` 신규, `StationCheck.kt` 경유 역할, `TripJson.kt`의 날짜·시각·승객 확인 확장). 근거가 없으면 이전 값으로 되돌려 앱이 다시 묻게 한다.
- Unit `:app:testDebugUnitTest` 361개 통과(신규 `CheckChoicesTest`, 날짜·시각·승객·역 사례 추가). 기존 기대값 3개는 규칙을 바꿔 고쳤다: 환승역 문장의 출발역은 서울, '1시 기차 말고 2시'는 14:00, '어른 한 명이요'에서 모델이 비운 승객은 어른 1.
- Integration/빌드: `:app:assembleDebug :app:assembleRelease :app:lintDebug :app:assembleDebugAndroidTest` 성공, Lint 오류 0.
- 기기(S25+, `adb install -r`, 모델 파일 유지): `TripEvalDeviceTest -e backend gpu -e set holdout|fresh`를 같은 기기에서 main과 이 변경으로 각각 실행했다.

  | 구성 | holdout | fresh | 합계 | 틀린 값 문항 | p50 |
  |---|---|---|---|---|---|
  | main `669a5e8` | 43/51 | 35/47 | 78/98 | 6 | 1.97 / 2.04초 |
  | 이 변경 | 45/51 | 41/47 | 86/98 | 0 | 1.88 / 2.05초 |

  - 짝 비교: 새로 맞은 문항 8, 나빠진 문항 0.
  - 규칙은 이 두 세트의 실패 유형을 보고 만들었으므로, 이 표의 개선 폭에는 이 세트에 맞춘 몫이 포함된다.
- 미실행: App(E2E) 실제 요청 해석 흐름 수동 확인. 검증 명령 미정의(엔진 구현 Unit·Integration — 위 Android 제품 계층과 기기 측정으로 대신함).

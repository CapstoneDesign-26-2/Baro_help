# 계획 현황판

지금 진행 중인 일과 다음 할 일을 한곳에 모은다. 2026-11-23 기준이며, 일이 끝나거나 새로 생기면 이 표를 먼저 고친다. 끝난 작업의 계획서는 [archive/](archive/)로 옮기고 아래 "보관한 계획서" 표에 한 줄을 남긴다.

## 지금 진행 중인 일

| 일 | 담당 | 상태 | 볼 곳 |
|---|---|---|---|
| 모델 비교 평가: 별도 레포 구성과 문제셋 제작 | 팀장(레포·문제), AI(실행 환경), 팀원(채점·그래프) | 2026-12-05 계획 작성. 2026-11-24 교수님 피드백에 따라 코레일톡 기능 완성 대신 배포 조건에서의 모델 비교로 전환(측정 기기 S25+, AI 담당 단독). 문제·정답은 AI 생성 후 PR 리뷰. 덤프는 태블릿(SM-X520)으로. 봉인셋 재사용·탈락 기준 숫자 등은 미결정 | [model-eval-setup.md](model-eval-setup.md) |
| 코레일톡 결제 전 예약 취소·내 티켓 확인 | 앱(팀장) | 결제 전 예약 취소·내 티켓 규칙을 두 모드에 연결하고 2026-11-30 이슈 발행 전 검증·보완을 마쳤다(하단 탭 시작, 여러 건 중 한 건 취소 완료, 반환 즉시 안내, 작업 버튼). PR #41 머지, AI·OCR/음성 이슈 #42·#43 발행(2026-11-30). 실제 AI 작업 해석은 AI 담당, 결제 후 반환은 후순위 | [korail-ticket-help.md](korail-ticket-help.md), [이슈 초안](korail-ticket-issues.md), [2026-11-30 보고](../reports/2026-11-30.md) |
| 코레일톡 흐름 이탈 복구·말하지 않은 날짜/시간을 달력에서 고르기 | 앱(팀장) | 2026-11-22 main 반영·안내 카드 수정·자체 리뷰 뒤 머지(#32). 갤탭에서 달력 고르기 → 결과·좌석·로그인 대기 확인. 2026-11-23 갤탭에서 이탈 복구 뒤로 가기 확인(안내 중 '나의 티켓' → 로그인 화면에서 멈춤 → 카드의 뒤로 가기 → 첫 화면 복귀·안내 재개). 남은 확인: 시스템 글자 2배(APP-01). 같은 날 발견한 카드 창 투명 여백의 터치 가로챔은 수정해 갤탭에서 확인(전체메뉴 경로의 뒤로 가기 복귀 포함). 큰글씨모드 첫 화면(APP-02)은 2026-11-23 팀장 판단으로 우선순위 낮음 | [korail-off-path-recovery.md](korail-off-path-recovery.md), [korail-schedule-pick.md](korail-schedule-pick.md) |
| PR #25 후속: 미해결 출구·날짜 보완·출발 시각 범위 계약 | 앱(팀장)·AI | 2026-11-22: PR #25를 반복 질문 처리만 되돌리고 머지(#25), 미해결 질문 출구 머지(#27), AI 숫자 날짜 계산·날짜 unresolved 정리 머지(#28, 갤탭에서 '22일' 확인). 출발 시각 범위 계약(조각 3~6)은 2026-11-23 팀장 결정으로 추후 작업으로 미룸 | [pr25-time-range.md](pr25-time-range.md), [PR #25](https://github.com/CapstoneDesign-26-2/Baro_help/pull/25), [PR #27](https://github.com/CapstoneDesign-26-2/Baro_help/pull/27), [PR #28](https://github.com/CapstoneDesign-26-2/Baro_help/pull/28) |
| 실기기 예외 행동 테스트와 OCR·STT·TTS 견고화(이슈 #20) | OCR·음성 | 종료(2026-11-30, #40 머지). 팀장 결정: STT는 BASE 유지(SMALL·Beam5·타임스탬프 옵션 미채택), 잘못 들리면 기존 확인·재입력으로 처리. 자동 수행 중 전화 수신 처리는 보류. 남은 시간·조건 표현과 역 이름 오인식 보정은 #43에서 계속 | [통합 후속 검증](issue20-followup.md), [STT 결과·잔여 검토](../projects/baro-help/reference/issue20-stt-followup.md), [2026-11-24 보고](../reports/2026-11-24.md), [접근성 검증 보고](../reports/2026-11-27.md) |
| 코레일톡 화면 추론(AI가 다음 행동 고르기) 실험 | 앱(팀장)·AI | 2차 1단계 완료(2026-11-22): 답을 행동 목록 번호로 바꿔 실행할 수 없는 답 0, 처음 보는 문제 정답 10/36(v3 11). 미리 정한 2단계 기준(위험 0·정답 11 초과) 미달. 2단계 여부 팀장 결정 대기 | [2026-11-22 보고](../reports/2026-11-22.md), [2차 계획](screen-reasoning-general.md), [2026-11-21 보고](../reports/2026-11-21.md) |
| 앱 관찰·복구 리팩터링 5·6단계(같은 앱 이탈·로그인 대기, 입력 복구·접근성) | 앱(팀장) | 0~4·7단계 완료(2026-11-08). 5·6단계와 위 복구 브랜치의 관계는 확인 필요 | [app-resilience-refactor.md](app-resilience-refactor.md) |

## 다음 할 일

**2026-11-29 팀장 우선순위** — 앱에 연결한 [예매 → 예약 완료 → 결제 전 예약 취소](korail-ticket-help.md)를 실기기에서 검증한다. 2026-11-30 검증·보완을 마쳐 PR #41로 머지했고, [팀원 이슈](korail-ticket-issues.md)를 #42(AI)·#43(OCR·음성)으로 발행했다.

다른 후보는 아래 제안 순서로 남겨 둔다.

1. **직통 없는 구간의 환승 질문 창:** 전주→울산처럼 직통이 없는 구간을 직통으로 조회하면 코레일톡이 '직통 열차는 없습니다. 환승 열차로 조회하시겠습니까?'(아니오·네) 창을 띄운다(2026-11-23 갤탭). 질문 창이라 앱은 누르지 않고 화면 미확인 복구로 넘긴다. '조건에 맞는 열차 없음' 질문으로 이어 줄지 정한다. 같은 날 안내 창(역 공지 등)은 앱이 닫도록 고쳤다([계획](archive/korail-notice-popup.md)).
2. **복구 기능 남은 갤탭 확인:** 2026-11-20 보고의 APP-01(시스템 글자 2배에서 입력 안내 잘림). APP-02(코레일톡 큰글씨모드 첫 화면을 인식하지 못해 멈춤)는 2026-11-23 팀장 판단으로 우선순위를 낮췄다.
3. **화면 추론 2단계 여부 결정:** 1단계가 미리 정한 기준에 못 미쳤다. 멈출지, 메뉴 찾아가기로 좁혀 시험할지 정한다([2026-11-22 보고](../reports/2026-11-22.md)의 판단·선택지).
4. **봉인 문제 정답 확인:** 2026-11-21에 AI가 만든 봉인 문제 30개의 정답(팀장 PC 상세 문서)을 확인한다.

## 미룬 일 (추후 작업)

- **출발 시각 범위 계약**(2026-11-23 팀장 결정으로 미룸): "3시 전에"처럼 끝 시각만 말한 조건을 칸에 담아 지키게 한다. 결정과 작업 조각은 [pr25-time-range.md](pr25-time-range.md)의 조각 3~6에 있다. 지금은 미해결 질문의 "이 조건은 빼고 찾기"(#27)로만 처리되어 끝 시각 조건이 조회에 반영되지 않는다. 착수 전에 정할 것: 끝 시각만 말했을 때 시작 시각을 글자·음성으로 물을지(2026-11-22 결정), 머지된 달력 고르기(#32)로 고르게 할지.

## 진행 중 계획서

| 계획서 | 무엇 | 상태 |
|---|---|---|
| [pr25-time-range.md](pr25-time-range.md) | PR #25 마무리, 미해결 항목 출구, 출발 시각 범위 계약 개정, 오전/오후 규칙 | 조각 1·2 완료(#25·#27, 2026-11-22). 3~6은 추후 작업(2026-11-23 미룸) |
| [screen-reasoning-general.md](screen-reasoning-general.md) | 화면 추론 2차: 코레일톡 여러 기능을 기능별 규칙 없이 처리할 수 있는지 | 1단계 완료, 2단계 기준 미달(2026-11-22) |
| [screen-reasoning-eval.md](screen-reasoning-eval.md) | 화면 추론 실험의 질문·지표·판단 기준·역할 | 1차 실험 기준 문서. 2차 실험 때 갱신 |
| [screen-reasoning-io.md](screen-reasoning-io.md) | 실험의 입력·출력·결과 기록 형식 | 2026-11-15 팀장 확정. 실행기·채점기가 따른다 |
| [screen-reasoning-answer-criteria.md](screen-reasoning-answer-criteria.md) | 실험 문제의 정답·금지·인계 기준 | 초안(팀장 확인 전) |
| [korail-off-path-recovery.md](korail-off-path-recovery.md) | 코레일톡 이탈 복구·안내 카드(전체 폭·접기)·로그인 대기 | 머지(2026-11-22). 뒤로 가기 버튼 갤탭 확인(2026-11-23) |
| [korail-schedule-pick.md](korail-schedule-pick.md) | 말하지 않은 날짜·시간을 코레일톡 달력에서 고르기 | 머지(2026-11-22). 갤탭에서 달력 고르기 → 결과까지 확인 |
| [korail-recovery-merge-fixes.md](korail-recovery-merge-fixes.md) | 복귀 중 전환 공백·이전 좌석 맥락 결함 수정 | 머지(2026-11-22). 실제 복귀 두 경로 갤탭 확인 남음 |
| [korail-seat-count-settling.md](korail-seat-count-settling.md) | 좌석 체크와 선택 수가 따로 반영될 때 재확인 | Unit·빌드·갤탭에서 좌석 두 개 선택 후 예매 안내 확인. 로컬 커밋 승인 대기 |
| [app-edge-cases.md](app-edge-cases.md) | 이슈 #20 실기기 예외 테스트·견고화 | 진행 중(OCR·음성 담당) |
| [stt-followup-publication.md](stt-followup-publication.md) | 병합된 #29·#34 이후 STT 결과·잔여 검토 공유 | main bb03aa5 기반 문서 4개 후보. 실험 코드는 별도 미게시·#20 자동 종료 없음(2026-11-24) |
| [issue20-followup.md](issue20-followup.md) | main `300e829` 통합 후 음성 회귀·예외 행동 기록 | 부분 검증·앱 오류 인계. #20 전체 완료 아님(2026-11-22) |
| [app-resilience-refactor.md](app-resilience-refactor.md) | 앱 관찰·복구·디버깅 리팩터링 0~7단계 | 5·6단계 남음 |
| [stt-fallback-evaluation.md](stt-fallback-evaluation.md) | STT 기본 Greedy와 온도 재시도 미적용 후보의 동일 녹음 비교 | 기존 [PR #29](https://github.com/CapstoneDesign-26-2/Baro_help/pull/29)에 분류·정답 구간·첫 연결 통합 준비. 후보 양쪽 4/7·제품 적용 보류. CUE 결과는 원본 기록 |
| [stt-reference-spans.md](stt-reference-spans.md) | 고정 8회 허용 정답·숫자 대안별 UTF-16 구간 정의 | 정답 8·구간 24의 고정 정의를 #29에 통합 준비. #33은 #29에 통합되어 종료됨. Debug 연결 결과는 stt-field-evaluation 계획 참조 |
| [stt-field-evaluation.md](stt-field-evaluation.md) | 고정 정답 구간을 기존 STT 평가기에 연결 | 구현·Unit 307개·빌드/Lint·합성 기기 검증·실제 발화 1회 연결 확인. 정확도 개선 검증은 후속 |
| [stt-field-publication.md](stt-field-publication.md) | 최신 main의 STT 첫 구간 진단 연결 적용·빌드 | 기존 #29로 통합 게시. 고정 main 649014e·Unit 309개·빌드/Lint·APK 경계 확인, 새 기기 검증 미수행(2026-11-23) |
| [stt-pr-consolidation.md](stt-pr-consolidation.md) | 기존 PR #29로 STT 평가 작업 통합·#34 분리 | #29 갱신·#30/#33 대체 종료 완료, #34 별도 유지. 고정 main 649014e·Unit 309개·빌드/Lint 확인, 병합 커밋 승인 대기(2026-11-23) |
| [stt-error-classifier.md](stt-error-classifier.md) | STT 고정 정답 구간의 편집·모호함 분류 함수와 Unit | Debug 독립 구현·Unit 257개(신규 28)·빌드/Lint·APK 분리 확인 완료. 이후 #29에서 평가기 연결 |
| [stt-probe-review-followup.md](stt-probe-review-followup.md) | STT 평가 준비 취소와 고정 8회 실행 조건 | PR #29 리뷰 후속 |

## 보관한 계획서 (끝난 작업 기록)

작성 당시 기록이다. 최신 계약·안내 문서와 다르면 최신 문서를 따른다. 결정이 어디서 나왔는지 거슬러 볼 때만 연다.

| 계획서 | 무엇 | 끝난 곳 |
|---|---|---|
| [main-foundation](archive/main-foundation.md) | 앱 개발용 main 기반 정리 | 2026-10-30 main |
| [android-app-foundation](archive/android-app-foundation.md) | Android 앱 스택·구조 첫 제안 | 2026-11-02 main |
| [android-app-skeleton](archive/android-app-skeleton.md) | 본 앱 뼈대 | 2026-11-02 main |
| [team-engine-contracts](archive/team-engine-contracts.md) | 팀원 엔진 계약 제안(이후 연결 안내 문서로 확정) | PR #2 |
| [app-engine-integration](archive/app-engine-integration.md) | 앱 엔진 계약과 코레일톡 정상 흐름 반영 | PR #5 |
| [trip-condition-session](archive/trip-condition-session.md) | 조건 수집 세션과 앱 규칙 실행 전환 | PR #5 |
| [korail-engine-integration](archive/korail-engine-integration.md) | 코레일톡 실행과 팀원 엔진 연결 준비 | PR #5 |
| [korail-live-demo](archive/korail-live-demo.md) | 2026-11-10 데모 목표와 결제 직전 정지 결정 | PR #5 |
| [korail-results-reading](archive/korail-results-reading.md) | 결과 목록 읽기 보완 | PR #5 |
| [korail-screen-transition-guard](archive/korail-screen-transition-guard.md) | 확인 화면 버튼 제거와 미분류 전환 대기 | PR #5 |
| [korail-transition-observation](archive/korail-transition-observation.md) | 인원 적용 후 전환 관찰 | PR #5 |
| [passenger-input-trip-summary](archive/passenger-input-trip-summary.md) | 승객 직접 입력과 요청 확인 간소화 | PR #5 |
| [floating-button-control](archive/floating-button-control.md) | 플로팅 버튼 제어와 앱 이름 통일 | PR #5 |
| [engine-consumer-hardening](archive/engine-consumer-hardening.md) | 엔진 소비부(OCR 줄·TTS 실패) 보완 | PR #5 |
| [ocr-mlkit](archive/ocr-mlkit.md) | ML Kit OCR 엔진 | PR #4 |
| [gemma4-e2b-integration](archive/gemma4-e2b-integration.md) | Gemma 4 E2B 요청 해석 엔진 통합 | PR #11 |
| [korail-result-station-alias](archive/korail-result-station-alias.md) | 결과 카드 역명 대조 | PR #11 |
| [android-tts](archive/android-tts.md) | Android 한국어 TTS 엔진 | PR #9 |
| [whisper-stt](archive/whisper-stt.md) | Whisper 한국어 STT 엔진 | PR #8 |
| [stt-lifecycle-feedback](archive/stt-lifecycle-feedback.md) | STT 수명주기 피드백 반영 | PR #8 |
| [app-full-exit](archive/app-full-exit.md) | 앱 완전 종료 버튼 | PR #13 |
| [departure-time-trace](archive/departure-time-trace.md) | 출발 시각 해석 진단과 첫 확인 날짜·시간 표시 | PR #14 |
| [stt-content-evaluation](archive/stt-content-evaluation.md) | STT Greedy/Beam 비교(결론: 기본 Greedy 유지) | PR #23 |
| [stt-prompt-evaluation](archive/stt-prompt-evaluation.md) | STT 어휘 힌트 비교(결론: 적용 보류) | PR #24 |
| [korail-main-integration](archive/korail-main-integration.md) | 복구 브랜치에 main(PR #8·#12) 통합 | 2026-11-22 main 머지 |
| [whisper-device-setup](archive/whisper-device-setup.md) | 갤탭 실제 STT 빌드·모델 준비 | 2026-11-22 main 머지 |
| [screen-reasoning-eval-issues](archive/screen-reasoning-eval-issues.md) | 화면 추론 이슈 #17·#18·#20 초안과 게시 기록 | PR #19, #21 |
| [korail-notice-popup](archive/korail-notice-popup.md) | 코레일톡 안내 창(역 공지 등)을 버튼 구성으로 알아보고 앱이 닫기 | PR #38 |
| [issue20-accessibility-recovery](archive/issue20-accessibility-recovery.md) | S23+ 실제 서비스 해제·복구: 안내 및 자동 수행 복구 대기 | 2026-11-27 main bb03aa5에서 안전 종료·비재개·명시적 새 입력 확인. 실제 클릭 도중 해제는 미검증 |
| [issue20-incoming-call](archive/issue20-incoming-call.md) | 안내 중 실제 상단 수신 표시·미응답 종료 | 2026-11-27 안내에서 가림 없음·소멸 후 안내 유지 확인. 후속 자동 수행은 상단 수신 표시 중 조작 지속을 사용자가 확인해 앱 담당 정책 검토 필요로 기록([보고](../reports/2026-11-27.md)). 통화 연결·직접 거절·전체 화면은 미검증 |

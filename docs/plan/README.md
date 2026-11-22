# 계획 현황판

지금 진행 중인 일과 다음 할 일을 한곳에 모은다. 2026-11-22 기준이며, 일이 끝나거나 새로 생기면 이 표를 먼저 고친다. 끝난 작업의 계획서는 [archive/](archive/)로 옮기고 아래 "보관한 계획서" 표에 한 줄을 남긴다.

## 지금 진행 중인 일

| 일 | 담당 | 상태 | 볼 곳 |
|---|---|---|---|
| 코레일톡 흐름 이탈 복구·말하지 않은 날짜/시간을 달력에서 고르기 | 앱(팀장) | 브랜치 `feat/korail-off-path-recovery(seojin)`에 7커밋(마지막 2026-11-19). PR 없음. main 반영 시 충돌 정리 필요. 계약 문서(`ai-integration.md`) 변경 포함 | 해당 브랜치의 `docs/plan/korail-off-path-recovery.md` 등 |
| PR #25 후속: 미해결 출구·날짜 보완·출발 시각 범위 계약 | 앱(팀장)·AI | 2026-11-22: PR #25를 반복 질문 처리만 되돌리고 머지(#25), 미해결 질문 출구 머지(#27), AI 숫자 날짜 계산·날짜 unresolved 정리 머지(#28, 갤탭 앱 흐름 확인 전). 출발 시각 상한 계약(조각 3~6)은 복구 브랜치 반영 뒤 | [pr25-time-range.md](pr25-time-range.md), [PR #25](https://github.com/CapstoneDesign-26-2/Baro_help/pull/25), [PR #27](https://github.com/CapstoneDesign-26-2/Baro_help/pull/27), [PR #28](https://github.com/CapstoneDesign-26-2/Baro_help/pull/28) |
| 실기기 예외 행동 테스트와 OCR·STT·TTS 견고화(이슈 #20) | OCR·음성 | PR #22~#24 머지. 남은 항목은 계획서 체크리스트 | [app-edge-cases.md](app-edge-cases.md), [2026-11-20 보고](../reports/2026-11-20.md) |
| 코레일톡 화면 추론(AI가 다음 행동 고르기) 실험 | 앱(팀장)·AI | 1차 결과 정리 완료(처음 보는 문제 v3 31%). 2차 실험(코레일톡 여러 기능을 기능별 규칙 없이 처리) 계획 전 | [2026-11-21 보고](../reports/2026-11-21.md), [실험 계획](screen-reasoning-eval.md) |
| 앱 관찰·복구 리팩터링 5·6단계(같은 앱 이탈·로그인 대기, 입력 복구·접근성) | 앱(팀장) | 0~4·7단계 완료(2026-11-08). 5·6단계와 위 복구 브랜치의 관계는 확인 필요 | [app-resilience-refactor.md](app-resilience-refactor.md) |

## 다음 할 일 (제안 순서, 팀 결정 아님)

1. **복구 브랜치 main 반영과 PR:** 2026-11-20 보고의 앱 결함 APP-02(코레일톡 큰글씨모드 첫 화면을 인식하지 못해 멈춤)와 APP-01(시스템 글자 2배에서 입력 안내 잘림)도 함께 확인한다.
2. **출발 시각 범위 계약:** [pr25-time-range.md](pr25-time-range.md)의 조각 3~6. 같은 계약 행을 바꾼 1번 브랜치를 반영한 뒤 한다(조각 1·2는 2026-11-22 완료).
3. **화면 추론 2차 실험:** 코레일톡 안의 예매가 아닌 기능을 기능별 규칙 없이 처리할 수 있는지 시험한다. 계획은 [screen-reasoning-general.md](screen-reasoning-general.md)에 있다.
4. **봉인 문제 정답 확인:** 2026-11-21에 AI가 만든 봉인 문제 30개의 정답(팀장 PC 상세 문서)을 확인한다.

## 진행 중 계획서

| 계획서 | 무엇 | 상태 |
|---|---|---|
| [pr25-time-range.md](pr25-time-range.md) | PR #25 마무리, 미해결 항목 출구, 출발 시각 범위 계약 개정, 오전/오후 규칙 | 조각 1·2 완료(#25·#27, 2026-11-22). 3~6은 복구 브랜치 반영 뒤 |
| [screen-reasoning-general.md](screen-reasoning-general.md) | 화면 추론 2차: 코레일톡 여러 기능을 기능별 규칙 없이 처리할 수 있는지 | 착수 전 |
| [screen-reasoning-eval.md](screen-reasoning-eval.md) | 화면 추론 실험의 질문·지표·판단 기준·역할 | 1차 실험 기준 문서. 2차 실험 때 갱신 |
| [screen-reasoning-io.md](screen-reasoning-io.md) | 실험의 입력·출력·결과 기록 형식 | 2026-11-15 팀장 확정. 실행기·채점기가 따른다 |
| [screen-reasoning-answer-criteria.md](screen-reasoning-answer-criteria.md) | 실험 문제의 정답·금지·인계 기준 | 초안(팀장 확인 전) |
| [app-edge-cases.md](app-edge-cases.md) | 이슈 #20 실기기 예외 테스트·견고화 | 진행 중(OCR·음성 담당) |
| [stt-fallback-evaluation.md](stt-fallback-evaluation.md) | STT 기본 Greedy와 온도 재시도 미적용 후보의 동일 녹음 비교 | [PR #29](https://github.com/CapstoneDesign-26-2/Baro_help/pull/29) 리뷰 대기. 양쪽 발화 4/7·제품 적용 보류. 후속 CUE-01/02 검증 완료·추가 기록 미커밋 |
| [app-resilience-refactor.md](app-resilience-refactor.md) | 앱 관찰·복구·디버깅 리팩터링 0~7단계 | 5·6단계 남음 |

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
| [screen-reasoning-eval-issues](archive/screen-reasoning-eval-issues.md) | 화면 추론 이슈 #17·#18·#20 초안과 게시 기록 | PR #19, #21 |

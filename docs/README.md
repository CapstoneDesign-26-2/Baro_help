# Baro Help 문서 지도

**지금 무엇을 하고 있고 다음에 무엇을 할지는 [계획 현황판](plan/README.md)에서 먼저 본다.**

## 처음 읽을 것

| 목적 | 문서 |
|---|---|
| 지금 진행 중인 일·다음 할 일·계획서 목록 | [계획 현황판](plan/README.md) |
| 개요·확정/미확정 범위 | [개요](projects/baro-help/guide/overview.md) |
| 브랜치·PR·리뷰·역할 등 협업 방식 | [협업 방식](collaboration.md) |
| 앱 구조·요청 흐름·안전 장치 설명 | [아키텍처 설명](projects/baro-help/guide/architecture.html) |

프로젝트 맥락은 개요 → 서비스 범위 → 기술 방향 순서로 읽는다. 발표 자료의 검토 후보·실험 관찰·미결정과 팀·팀장 결정(2026-11-02 Gemma 4 E2B + LiteRT, 최소 사양 S23 / 2026-11-03 ML Kit OCR)을 구분한다.

## 제품 범위와 방향

| 목적 | 문서 |
|---|---|
| 지원 후보·자동 수행 경계·MVP 결정 항목 | [서비스 범위](projects/baro-help/guide/scope.md) |
| 코레일톡 다음 구현 순서와 팀원 인계 범위 | [결제 전 예약 취소·내 티켓 확인 계획](plan/korail-ticket-help.md) |
| 접근성·OCR·모델 후보·안내 방식과 미결정 기술 | [기술 방향](projects/baro-help/guide/technical-direction.md) |

## 앱과 엔진 사이 계약·연결

| 목적 | 문서 |
|---|---|
| AI 담당: 요청 해석 입력·출력 계약 | [AI 연결 안내](projects/baro-help/guide/ai-integration.md) |
| OCR·음성 담당: OCR·STT·TTS 입력·출력 계약 | [OCR·음성 연결 안내](projects/baro-help/guide/ocr-speech-integration.md) |
| 앱 소비부·구성 교체·담당자 전달물과 검증 경계 | [엔진 전달·연결 안내](projects/baro-help/guide/engine-handoff.md) |
| Android 한국어 TTS 엔진 인계 | [TTS 인계](projects/baro-help/guide/android-tts.md) |

## 코드 작업

| 목적 | 문서 |
|---|---|
| 코드 탐색·문서 갱신 매핑 | [코드맵](projects/baro-help/code/baro-help.code.md) |
| 소유권·연관·검증 경계 | [엣지맵](projects/baro-help/code/baro-help.edges.md) |
| 검증 명령·한계·검증 기록 | [검증 지침](projects/baro-help/verification/verification.md) |
| debug 진단 로그 위치·기록 범위·HUD 읽는 법 | [진단 로그와 상태 표시](projects/baro-help/guide/diagnostics.md) |
| 개발 하네스 설치·실행·신뢰 | [하네스](harness.md) |

## 진행 중 실험

| 목적 | 문서 |
|---|---|
| 코레일톡 화면 추론(AI 다음 행동 판단) 실험 범위·지표·역할 | [화면 추론 실험 계획](plan/screen-reasoning-eval.md) |
| 화면 추론 실험 입력·출력 형식(2026-11-15 팀장 확정) | [입출력 형식](plan/screen-reasoning-io.md) |
| 화면 추론 문제의 정답·금지·인계 기준(초안) | [정답 작성 기준](plan/screen-reasoning-answer-criteria.md) |
| 화면 덤프 → 문제 만들기 → AI 실행 → 채점 순서 | [화면 추론 실험 도구](projects/baro-help/guide/screen-reasoning-eval-tools.md) |
| 화면 추론 1차 결과(처음 보는 사람용 설명 포함) | [2026-11-21 보고](reports/2026-11-21.md) |
| 화면 추론 2차 1단계 결과(행동 목록 번호 형식) | [2026-11-22 보고](reports/2026-11-22.md) |
| 실기기 예외 행동 테스트·OCR/STT/TTS 견고화(이슈 #20) | [예외 테스트 계획](plan/app-edge-cases.md) |
| STT Greedy/Beam·어휘 힌트·온도 재시도 같은 녹음 비교 방법 | [STT 내용 평가](projects/baro-help/guide/stt-content-evaluation.md) |
| STT 정답 구간별 편집·모호함 분류(개발 평가용 독립 함수) | [기준 구간 오류 분류](projects/baro-help/guide/stt-error-classification.md) |
| STT 고정 8회 정답 대안·구간 좌표(후속 평가 준비, 코드 미연결) | [고정 정답 구간 정의](projects/baro-help/guide/stt-fixed-reference-spans.md) |
| STT 고정 정답 구간을 평가기에 연결·오류 상태 해석 | [STT 구간 진단 평가](projects/baro-help/guide/stt-field-evaluation.md) |

## 근거·참고 자료

| 목적 | 문서 |
|---|---|
| AI 해석 엔진 내부 설계 선택·트레이드오프·실측 | [AI 엔진 트레이드오프](projects/baro-help/reference/ai-engine-tradeoffs.md) |
| 코레일톡 조건·열차·좌석 선택과 예매 직전 실제 관찰 | [실기기 관찰](projects/baro-help/reference/korail-flow-observation.md) |
| OCR 엔진 선택 근거(코레일톡 실측) | [한국어 OCR 비교](projects/baro-help/reference/korean-ocr-benchmark.md) |
| STT 발화 범위 평가·반복 오류·통합 점검 인계 | [한국어 STT 평가 인계](projects/baro-help/reference/korean-stt-evaluation-handoff.md) |
| 유사 서비스·공개 소스의 기술 선택 근거 | [Android 기술 스택 사례 분석](projects/baro-help/reference/android-stack-research.md) |
| 발표 자료의 앱별 실험 관찰과 재검증 한계 | [기술 타당성 관찰](projects/baro-help/reference/feasibility.md) |
| v2 웹 프로토타입·출처·구현 한계 | [프로토타입](projects/baro-help/reference/prototype/README.md) |

## 기록

- [reports/](reports/): 날짜별 실기기 확인·오류 조사·검증 기록(`yyyy-MM-dd.md`).
- [plan/archive/](plan/archive/): 끝난 작업의 계획서. 무엇이 어떤 PR로 끝났는지는 [계획 현황판](plan/README.md)의 "보관한 계획서" 표에 있다. 작성 당시 기록이므로 최신 문서와 다르면 최신 문서를 따른다.

웹 프로토타입은 Android 구현 완료나 최종 요구사항이 아니다. FunctionGemma 평가·튜닝·실기기 테스트 코드와 전용 문서는 커밋 `86d66c3`에서 확인한다. `main`에서는 해당 실행 경로와 기록을 제외하며, 브랜치 구분과 로컬 산출물 보존은 [루트 안내](../README.md)를 따른다.

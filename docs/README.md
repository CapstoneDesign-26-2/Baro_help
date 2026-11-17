# Baro Help 문서 지도

| 목적 | 문서 |
|---|---|
| 개요·확정/미확정 범위 | [개요](projects/baro-help/guide/overview.md) |
| 지원 후보·자동 수행 경계·MVP 결정 항목 | [서비스 범위](projects/baro-help/guide/scope.md) |
| 접근성·OCR·모델 후보·안내 방식과 미결정 기술 | [기술 방향](projects/baro-help/guide/technical-direction.md) |
| 발표 자료의 앱별 실험 관찰과 재검증 한계 | [기술 타당성 관찰](projects/baro-help/reference/feasibility.md) |
| v2 웹 프로토타입·출처·구현 한계 | [프로토타입](projects/baro-help/reference/prototype/README.md) |
| 브랜치·PR·리뷰·역할 등 협업 방식 | [협업 방식](collaboration.md) |
| 개발 하네스 설치·실행·신뢰 | [하네스](harness.md) |
| 코드 탐색·문서 갱신 매핑 | [코드맵](projects/baro-help/code/baro-help.code.md) |
| 앱 구조·요청 흐름·안전 장치 설명 | [아키텍처 설명](projects/baro-help/guide/architecture.html) |
| 소유권·연관·검증 경계 | [엣지맵](projects/baro-help/code/baro-help.edges.md) |
| 검증 명령·한계 | [검증 지침](projects/baro-help/verification/verification.md) |
| (과거 계획) 앱 개발 기준 브랜치 정리 | [main 기반 정리 계획](plan/main-foundation.md) |
| (과거 계획) Android 앱 스택·아키텍처·음성·OCR 개발 기반 제안 | [Android 앱 기반 계획](plan/android-app-foundation.md) |
| (과거 계획) 에뮬레이터 우선 본 앱 뼈대·핵심 기능 연결 구조 | [본 앱 뼈대 구현 계획](plan/android-app-skeleton.md) |
| 유사 서비스·공개 소스의 기술 선택 근거와 비교 실험 | [Android 기술 스택 사례 분석](projects/baro-help/reference/android-stack-research.md) |
| OCR 엔진 선택 근거(코레일톡 실측) | [한국어 OCR 비교](projects/baro-help/reference/korean-ocr-benchmark.md) |
| STT 발화 범위 평가·반복 오류·AI/앱 통합 점검 인계 | [한국어 STT 평가 인계](projects/baro-help/reference/korean-stt-evaluation-handoff.md) |
| AI 담당 1차 입력·출력 제안 계약 | [AI 연결 안내](projects/baro-help/guide/ai-integration.md) |
| AI 해석 엔진 내부 설계 선택·트레이드오프·스파이크 실측 | [AI 엔진 트레이드오프](projects/baro-help/reference/ai-engine-tradeoffs.md) |
| OCR·STT·TTS 담당 1차 제안 계약 | [OCR·음성 연결 안내](projects/baro-help/guide/ocr-speech-integration.md) |
| 요청 해석 계약을 사용하는 조건 수집·앱 규칙 세션 구현 범위 | [조건 수집 세션 계획](plan/trip-condition-session.md) |
| 앱 소비부·구성 교체·담당자 전달물과 검증 경계 | [엔진 전달·연결 안내](projects/baro-help/guide/engine-handoff.md) |
| debug 진단 로그 위치·기록 범위·HUD 읽는 법 | [진단 로그와 상태 표시](projects/baro-help/guide/diagnostics.md) |
| 코레일톡 화면 추론(AI 다음 행동 판단) 실험 범위·지표·역할 | [화면 추론 실험 계획](plan/screen-reasoning-eval.md) |
| 화면 추론 실험 입력·출력 형식(2026-11-15 팀장 확정) | [입출력 형식](plan/screen-reasoning-io.md) |
| 화면 추론 사례의 정답·금지·인계 기준(초안) | [정답 작성 기준](plan/screen-reasoning-answer-criteria.md) |
| 화면 덤프 → 사례 만들기 → 채점 순서 | [화면 추론 실험 도구](projects/baro-help/guide/screen-reasoning-eval-tools.md) |
| 11월 10일 결제 실행 직전까지의 통합 목표·남은 작업·완료 기준 | [코레일톡 라이브 데모 계획](plan/korail-live-demo.md) |
| 코레일톡 조건·열차·좌석 선택과 예매 직전 실제 관찰 | [실기기 관찰](projects/baro-help/reference/korail-flow-observation.md) |

프로젝트 맥락은 개요 → 서비스 범위 → 기술 방향 순서로 읽는다. 발표 자료의 검토 후보·실험 관찰·미결정과 팀·팀장 결정(2026-11-02 Gemma 4 E2B + LiteRT, 최소 사양 S23 / 2026-11-03 ML Kit OCR)을 구분한다. 웹 프로토타입은 Android 구현 완료나 최종 요구사항이 아니다. ‘과거 계획’은 작성 당시 기록이며, 최신 문서(연결 안내·라이브 데모 계획 등)와 다르면 최신 문서를 따른다.

FunctionGemma 평가·튜닝·실기기 테스트 코드와 전용 문서는 커밋 `86d66c3`에서 확인한다. `main`에서는 해당 실행 경로와 기록을 제외하며, 브랜치 구분과 로컬 산출물 보존은 [루트 안내](../README.md)를 따른다.

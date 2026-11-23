# Baro Help — 공통 AI 작업 규칙

> 이 파일은 이 저장소에서 사용하는 코딩 에이전트의 **공통 규칙 원본**이다.
> Codex는 이 파일을 직접 읽고, Claude Code는 `.claude/CLAUDE.md`의 import를 통해 같은 내용을 읽는다.
> 항상 필요한 규칙만 두고 **150줄 이하**로 유지한다. 긴 설명·예시·반복 절차는 문서나 skill로 분리한다.

Baro Help는 대학생 3인의 캡스톤디자인 프로젝트로, 고령층의 앱 사용 보조를 목표로 한다. 제품 맥락은 아래 개요에서 시작하며, 검토 후보를 확정 요구사항이나 구현 완료로 해석하지 않는다.

## 공통 행동 규칙

- **한국어로 설명** — 별도 지시가 없으면 한국어로 답한다. 문서·skill·hook 메시지도 같은 언어를 쓴다.
- **근거 기반** — 클래스·필드·메서드·동작을 소스 확인 없이 단정하지 않는다. 확인하지 못한 것은 "확인 필요"라고 적는다.
- **추측 수정 금지** — 버그 원인이 확실하지 않으면 임의로 고치지 않고 로그로 실제 값을 확인한다.
- **최소 변경** — 기존 코드와 패턴을 우선하며, 요청 범위를 벗어난 정리·추상화·리팩터링을 함께 하지 않는다.
- **구현 사다리** — 필요성 확인 → 기존 코드 재사용 → 표준 라이브러리 → 플랫폼 기능 → 기존 의존성 → 최소 작성 순으로 검토한다. 단일 구현용 인터페이스·팩토리를 만들지 않는다.
- **검증과 사실을 구분** — 빌드 성공과 실제 기능 동작을 구분하고, 수행하지 못한 검증을 성공했다고 표현하지 않는다.
- **커밋과 외부 행동** — AI는 커밋 대상과 메시지를 먼저 제안하고, 사용자가 해당 제안을 명시적으로 승인한 뒤에만 `git commit`을 실행한다. `git push`처럼 저장소 밖으로 나가는 행동은 사용자가 명시적으로 요청할 때만 한다.

## 필수 코딩 규칙

> 현재 개발 AI 하네스에 적용할 규칙이다. 제품 구현 규칙은 스택과 계약이 확정되면 보완한다.

- **소유권 보존** — 우리가 만들지 않은 값은 우리가 고치지 않는다. 버그는 그 값을 해석·가공한 우리 코드에서 해결한다.
- **연관 기능 확인** — 코드 수정 전 edges 문서에서 데이터 소유권, 연관 기능, 의미론적 충돌을 확인한다.
- **하네스 의존 방향** — 어댑터는 공용 훅만 호출하고, 형식 검사는 공용 모듈에서 수행한다.
- **승인 경계** — 커밋 제안을 읽은 사용자의 명시적 승인 전에 커밋하지 않는다. push는 별도 요청이 필요하다.
- **실행 근거** — 직접 훅 호출과 실제 에이전트 이벤트 전달을 구분하고, 신뢰 설정을 자동 승인하지 않는다.
- **범위** — 날짜와 결정 주체(팀 회의·팀장)가 기록된 결정만 확정으로 본다. 검토 자료의 후보나 제안 계약을 구현된 기능으로 기록하지 않는다.
- **개인정보** — 화면·접근성 트리·음성의 실제 개인정보를 진단 로그나 외부 도구로 무심코 전송하지 않는다.

## 문서 선택 규칙

> 필요한 역할의 문서만 읽는다. 자연어 이해를 위해 코드맵까지 전부 읽지 않는다.

| 상황 | 읽을 문서 |
|---|---|
| 전체 문서 지도 | `docs/README.md` |
| 브랜치·PR·리뷰·역할 등 협업 방식 | `docs/collaboration.md` |
| AI 담당: 요청 해석 엔진의 입출력 계약 | `docs/projects/baro-help/guide/ai-integration.md` |
| OCR·음성 담당: OCR·STT·TTS 엔진의 입출력 계약 | `docs/projects/baro-help/guide/ocr-speech-integration.md` |
| 지금 진행 중인 일·다음 할 일·계획서 목록 | `docs/plan/README.md` |
| 프로젝트 개요·목적 | `docs/projects/baro-help/guide/overview.md` |
| 지원 후보·자동 수행 경계·MVP 미결정 | `docs/projects/baro-help/guide/scope.md` |
| 기술 방향·모델 역할·기술 미결정 | `docs/projects/baro-help/guide/technical-direction.md` |
| 발표 자료의 앱별 실험 관찰·한계 | `docs/projects/baro-help/reference/feasibility.md` |
| 웹 프로토타입·출처·시연 한계 | `docs/projects/baro-help/reference/prototype/README.md` |
| 과거 FunctionGemma 실험·평가·튜닝 | 커밋 `86d66c3`에서 `git show 86d66c3:<경로>`로 확인. main의 현재 제품 계약으로 해석하지 않는다. |
| 팀원 엔진을 앱에 연결·구성 교체 | `docs/projects/baro-help/guide/engine-handoff.md` |
| STT greedy/beam 동일 입력 평가 | `docs/projects/baro-help/guide/stt-content-evaluation.md` |
| STT 정답 구간별 불일치 분류(개발 평가용) | `docs/projects/baro-help/guide/stt-error-classification.md` |
| STT 고정 정답 구간의 평가기 연결·결과 해석 | `docs/projects/baro-help/guide/stt-field-evaluation.md` |
| debug 진단 로그·현재 상태 표시(HUD) 확인 | `docs/projects/baro-help/guide/diagnostics.md` |
| 앱 구조 설명 | `docs/projects/baro-help/guide/architecture.html` |
| 코드 수정·탐색 | `docs/projects/baro-help/code/baro-help.code.md` |
| 코드 수정 전 연관·소유권 확인 | `docs/projects/baro-help/code/baro-help.edges.md` |
| 코드 변경 후 검증 | `docs/projects/baro-help/verification/verification.md` |
| 외부 규격 확인 | `docs/projects/baro-help/reference/*.md` |
| 상세 코딩 근거·예시 | `docs/harness.md` |

## 코드 작업 절차

0. 여러 파일·새 기능·외부 인터페이스 변경 등 비자명한 작업이면 착수 전 `plan` skill로 의도·연관·수용기준을 고정한다.
1. 코드 수정·탐색이면 코드맵에서 관련 파일과 심볼을 찾는다.
2. 수정 전에 edges 문서에서 소유권과 연관 기능을 확인한다.
3. 원인이 불확실한 버그는 로그로 실제 값을 확인한 뒤 수정한다.
4. 변경 후 verification 문서의 적용 가능한 Unit → Integration → App(E2E) 자동 검증과 수동 검증을 수행한다.
5. 비자명한 변경은 커밋 전 `review` skill로 회귀·범위·소유권을 자기 점검한다. review에서 수정이 발생하면 해당 검증 계층을 재실행한다.
6. 동작·구조·규약이 바뀌면 `update-docs` skill로 영향 문서를 갱신한다.
7. 종료 전 `git status --porcelain`로 변경 파일을 확인한다.
8. 작업이 일단락되면 `prepare-commit` skill로 **이번 작업분만** 커밋 메시지를 제안한다. 사용자 승인 전에는 커밋하지 않는다.

**워크플로우는 규모에 맞춰 탄다.** 작은 변경은 `구현 → 해당 계층 verify → 커밋 제안`으로 충분하고,
plan·review는 조건이 맞거나 사용자가 `/plan`·`/review`로 부를 때 수행한다. 각 단계는 AI가 제안하고 사용자가 켜고 끈다.
사용자가 생략을 지시하면 사유를 한 줄 남기고 건너뛴다(몰래 스킵 금지, 이유 있는 생략은 허용).

적용 대상인 검증 계층에 명령이 없으면 `검증 명령 미정의(<계층>)`라고 보고하고 임의로 통과 처리하지 않는다. AI가 직접 실행할 수 없는 검증은
사용자가 제공해야 할 로그·화면·응답을 구체적으로 요청한다.

## 문서 동기화

- 갱신 대상은 코드맵의 "코드 → 문서 역방향 매핑"으로 결정한다.
- 동작·구조·규약 변경은 문서를 갱신한다.
- 오타·리네임·포맷팅·주석·진단 로그처럼 계약이 불변이면 갱신하지 않고 사유를 보고한다.
- 에러 리포트는 `docs/reports/yyyy-MM-dd.md` 형식으로 작성한다.

## Subagent 사용 규칙

- 독립적으로 나눌 수 있는 **읽기 중심** 작업에만 subagent를 사용한다.
- 작은 수정이나 동일 문맥을 계속 공유해야 하는 작업에는 사용하지 않는다.
- 코드 탐색, 테스트 실행, 로그 분석, 보안·문서 검토는 병렬화할 수 있다.
- 여러 subagent가 같은 파일을 동시에 수정하게 하지 않는다.
- 최종 판단과 변경 통합은 메인 에이전트가 담당한다.
- subagent에는 범위·금지사항·반환 형식을 명시하고, 결과는 근거가 포함된 요약으로 받는다.

## Skill과 hook

- **Skill**은 의미 판단이 필요한 반복 절차다. 착수 계획은 `plan`, 커밋 전 자기점검은 `review`, 문서 동기화는 `update-docs`, 커밋 메시지 작성은 `prepare-commit`을 사용한다.
- Skill 원본은 `.agents/skills/*/SKILL.md`다. 하네스별 skill 파일은 원본을 가리키는 래퍼이며 절차를 복제하지 않는다.
- Skill은 저장소 자산(`edges`·`verification`·`plan` 문서)만으로 완결되게 쓴다. 특정 하네스의 내장 도구에 의존하지 않는다(있으면 선택적 강화).
- **Hook**은 고정된 시점의 기계적 검사다. Stop 시 `finish-check`가 문서 동기화와 커밋 제안 누락을 확인한다.
- Hook 원본은 `.agents/hooks/finish-check.mjs` 하나이며 모든 하네스가 이 스크립트를 공유한다. 하네스별 설정 파일은 호출만 한다.
- Hook이 실행되지 않는 환경에서도 위 "코드 작업 절차"의 종료 검사를 수동으로 수행한다.

커밋 제목의 분류는 `Add/Update/Remove/Docs/Test/Config/Improve/Refactor/Fix` 중 하나를 영어로 쓴다(`[Add] 한국어 제목`). 제목 문장과 본문은 한국어로 쓴다. 커밋 제안은 규정 형식의 코드블록으로 제시하고 파일별 본문을 포함한다. 종료 전에 마지막 응답의 형식을 검사한다.

## 문서 파일명 규칙

- 소문자 kebab-case를 사용한다. 약자도 소문자로 쓰고 camelCase·공백·`_`는 사용하지 않는다.
- 예외: `code/`의 `baro-help.code.md`·`baro-help.edges.md`, `reports/`의 `yyyy-MM-dd.md`.

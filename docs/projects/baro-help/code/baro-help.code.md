# Baro Help 코드맵

Android 제품 코드·APK는 아직 없다. `main`은 프로젝트 문서·개발 하네스·참고용 웹 프로토타입을 보관한다. FunctionGemma 실험은 `seojin` 브랜치(분리 기준 `86d66c3`)에서 확인한다.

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
| `.codex/hooks.json`, `.claude/settings.json`, `inspect-codex-hooks.mjs` | `docs/harness.md`, 엣지맵 |
| `.agents/skills/prepare-commit/`, Claude 래퍼 | `AGENTS.md`, `docs/harness.md` |
| 하네스 테스트 | 검증 지침 |
| 실험 코드·계약의 main 제외 | 루트 README, `docs/README.md`, `AGENTS.md`, 개요·기술 방향·이 코드맵·엣지맵·검증 지침 |
| `reference/prototype/b-helper-v2.html`, `support.js` | 프로토타입 README, 이 코드맵, 엣지맵, 검증 지침; 제품 해석이 바뀌면 개요·서비스 범위·기술 방향 |
| 제품 코드 신규 도입 | 개요·이 코드맵·엣지맵·검증 지침에 실제 계약/심볼 추가 |

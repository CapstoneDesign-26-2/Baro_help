# Baro Help

대학생 3인의 캡스톤디자인 프로젝트. 고령층의 앱 사용을 돕는 AI 에이전트를 검토하고 있다. 현재 저장소에는 개발 AI 하네스와 도입 전 검토 자료가 있으며 제품 구현·스택·첫 지원 앱은 아직 확정하지 않았다.

Claude Code와 Codex는 루트 `AGENTS.md`의 공통 규칙을 사용한다. 커밋은 파일별 메시지 제안 후 사용자 승인 시에만 실행한다.

- [프로젝트 문서 지도](docs/README.md)
- [하네스 설치·실행 확인](docs/harness.md)
- [도입 전 점검](docs/reviews/ai-template-audit.md)

```sh
node --test .agents/hooks/*.test.mjs
```

Git과 Node.js 18+가 필요하다. `ai_template/`은 검토용 독립 클론으로 루트 버전관리에서 제외한다. 제품 런타임에 Node.js 사용을 강제하지 않는다.

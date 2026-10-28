# Baro Help

대학생 3인의 캡스톤디자인 프로젝트. 고령층의 앱 사용을 보조하고 직접 수행해야 하는 단계를 화면·음성으로 안내하는 서비스를 목표로 한다. Android 접근성 기반·온디바이스 중심 처리를 지향하며, 첫 지원 앱·MVP·구체 기술은 아직 확정하지 않았다.

현재 저장소에는 개발 AI 하네스, 프로젝트 맥락 문서, 기기 연결 전 모델 평가 코드가 있다. 발표 자료의 실험·프로토타입을 제품 구현 완료로 취급하지 않는다.

Claude Code와 Codex는 루트 `AGENTS.md`의 공통 규칙을 사용한다. 커밋은 파일별 메시지 제안 후 사용자 승인 시에만 실행한다.

- [프로젝트 문서 지도](docs/README.md)
- [프로젝트 개요](docs/projects/baro-help/guide/overview.md)
- [하네스 설치·실행 확인](docs/harness.md)
- [FunctionGemma 평가 코드 실행](experiments/functiongemma/README.md)

```sh
node --test .agents/hooks/*.test.mjs
```

Git과 Node.js 18+가 필요하다. 제품 런타임에 Node.js 사용을 강제하지 않는다.

# Codex 어댑터

공통 규칙은 `AGENTS.md`, 스킬 원본은 `.agents/skills/`, 공용 종료 훅은 `.agents/hooks/finish-check.mjs`다.

`.codex/hooks.json`의 명령은 Node에서 Git 루트를 찾아 공용 훅의 절대 경로를 실행한다. 셸의 경로 확장을 사용하지 않고 stdin/stdout/stderr와 자식 종료 코드를 전달한다. Claude 어댑터도 같은 명령을 사용한다.

루트 설정 파일 존재만으로 실제 세션에서 실행되는 것은 아니다. Codex에서 `/hooks`로 루트 Stop 정의를 검토·신뢰해야 한다. 검사 도구가 신뢰 기록을 자동으로 쓰지는 않는다.

설치·검증·진단과 제한은 [하네스 안내](../docs/harness.md)를 따른다.

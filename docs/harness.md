# 개발 AI 하네스

## 적용 상태

Claude Code와 Codex 공통 규칙·스킬·Stop 훅을 **Baro_help 루트**에 배치했다. 현재 루트가 프로젝트 하네스의 원본이다.

Git과 Node.js 18+가 필요하다. 에이전트가 커밋 대상·메시지를 제안한 뒤 사용자가 그 제안을 명시적으로 승인한 경우에만 커밋한다. 스킬 호출이나 무응답은 승인이 아니다.

`git push`는 사용자가 명령한 경우에만 실행한다. Claude Code는 `.claude/settings.json`의 `ask` 규칙으로 실행 때마다 확인 창을 띄운다. Codex는 `AGENTS.md`의 규칙을 따르며 기계적으로 막지 않는다.

## 훅의 역할

- 두 어댑터는 세션 cwd에서 Git 루트를 찾고 공용 훅을 절대 경로로 실행한다.
- 마지막 응답의 커밋 코드블록을 검사한다. 분류/제목, `파일 수정`·`추가`·`제거` 절, `- 경로: 설명` 행을 요구한다. 빈 절·설명 누락·중복·현재 변경에 없는 경로·잘못된 파일 분류는 피드백한다.
- 커밋 분류는 `Add/Update/Remove/Docs/Test/Config/Improve/Refactor/Fix`다. 제목 문장과 본문은 한국어다. 분류가 목록에 없어도 본문 절이 있는 코드블록이면 제안으로 보고 피드백한다. 일반 답변과 일반 코드는 커밋 제안으로 취급하지 않는다.
- 형식 오류는 이전 리마인더 캐시와 `stop_hook_active`에 가려지지 않게 먼저 검사한다. 올바른 제안 이후에는 같은 커밋 제안 요청을 반복하지 않는다. 문서 검토 리마인더는 별도로 유지한다.
- 현재 변경 중 어떤 파일이 이번 작업 소유인지는 자동 추정하지 않는다. 제안에 나열된 경로와 분류만 기계적으로 대조한다. 설명의 정확성과 빠뜨린 소유 변경은 에이전트의 diff 검토와 사용자의 리뷰가 필요하다.
- 코드블록 없이 제안 자체를 생략한 답변을 완전하게 판별하지는 못한다. 제안 내용의 의미·승인 여부를 보증하는 보안 장치도 아니다.
- 호스트에 마지막 응답 필드가 없으면 형식 검사를 할 수 없고 일반 변경 리마인더만 수행한다. 호스트의 재진입 한계를 넘어 종료를 강제 차단한다고 보장하지 않는다.

실행 때 `.agents/.cache/finish-check.events.jsonl`에 시간·세션/턴 식별자·이벤트·판정·오류 수만 기록한다. 대화 원문·파일 내용은 기록하지 않는다. 이 경로는 Git에서 제외한다. `direct`는 직접 호출이며 실제 호스트 이벤트 전달 증거와 구분한다.

## 검증

```sh
node --test .agents/hooks/*.test.mjs
node --check .agents/hooks/finish-check.mjs
node .agents/hooks/inspect-codex-hooks.mjs
```

마지막 명령은 설치된 Codex app-server의 공개 `hooks/list`를 읽어 루트 정의와 신뢰 상태를 출력한다. 모델을 호출하거나 신뢰 설정을 쓰지 않는다.

직접 통합 검사에서는 제목만 제시한 응답 → 형식 피드백 → 본문을 갖춘 응답 → 통과를 검증한다. 이 결과는 실제 Claude/Codex 세션에서의 Stop 전달과 별개다. macOS에서 검증했으며 Windows/Linux는 미검증이다.

## 실제 세션 활성화

1. 프로젝트 루트 `/Users/hadan2/orca/Baro_help`에서 Claude Code/Codex 세션을 새로 열거나 다시 시작한다. 기존 세션의 설정 자동 재로딩을 전제하지 않는다.
2. Codex `/hooks`에서 **이 루트의 `.codex/hooks.json` → Stop** 정의와 호출하는 `.agents/hooks/` 코드를 검토하고 신뢰한다. 신뢰 상태는 위 조회 명령으로 확인한다. 프로젝트 trusted만으로 개별 훅이 승인되지는 않는다.
3. Claude Code는 프로젝트 설정 신뢰 절차 후 `/hooks`에서 `.claude/settings.json`의 Stop 항목을 확인한다. 두 호스트의 승인 절차가 동일하다고 전제하지 않는다.
4. 임의 커밋 없이 제목만 있는 커밋 제안을 요청해 형식 보완 피드백이 발생하는지 확인한다. 이어 파일별 본문을 포함한 제안이 종료 가능한지 확인한다.
5. `.agents/.cache/finish-check.events.jsonl`의 해당 세션 `Stop` 이벤트와 `commit-format` 판정을 확인한다. 직접 테스트 로그를 호스트 로그로 기록하지 않는다.

Codex 정의 변경 시 해시가 달라져 재검토가 필요할 수 있다. 자동으로 신뢰 기록을 쓰거나 우회 옵션으로 실제 승인 검증을 대체하지 않는다.

공식 규격: [OpenAI Hooks](https://learn.chatgpt.com/docs/hooks), [Claude Code Hooks](https://code.claude.com/docs/en/hooks).

## 남은 기존 문제

일반 문서 리마인더는 관련 없는 Markdown 변경에도 생략될 수 있고, 기존 변경 캐시는 index만 바뀐 내용을 놓칠 수 있다. 이번 형식 검사는 그 캐시와 독립적이지만 기존 리마인더 전체를 개선한 것은 아니다.

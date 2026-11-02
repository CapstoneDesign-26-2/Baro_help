import assert from 'node:assert/strict';
import test from 'node:test';
import { inspectCommitProposals } from './commit-message.mjs';
const wrap = (s) => '```text\n' + s + '\n```';
const entries = [{ path: 'AGENTS.md', status: ' M' }, { path: 'new.mjs', status: '??' }, { path: 'old.mjs', status: ' D' }];
const cases = [
  ['일반 답변', '수정했습니다. 아직 커밋하지 않았습니다.', false, true],
  ['배열 코드', '```js\n[1, 2]\n```', false, true],
  ['제목 누락', wrap('[Update]\n\n파일 수정\n- AGENTS.md: 설명'), true, false],
  ['닫지 않은 코드블록', '```text\n[Update] 제목', true, false],
  ['일반 코드', '```js\nconst values = [1, 2];\n```', false, true],
  ['제목만', wrap('[Update] 제목'), true, false],
  ['울타리 없는 제목', '[Update] 제목', true, false],
  ['빈 절', wrap('[Update] 제목\n\n파일 수정'), true, false],
  ['설명 누락', wrap('[Update] 제목\n\n파일 수정\n- AGENTS.md:'), true, false],
  ['변경되지 않은 경로', wrap('[Update] 제목\n\n추가\n- missing.mjs: 설명'), true, false],
  ['잘못된 분류', wrap('[Update] 제목\n\n추가\n- AGENTS.md: 설명'), true, false],
  ['중복 파일', wrap('[Update] 제목\n\n파일 수정\n- AGENTS.md: 설명\n- AGENTS.md: 설명'), true, false],
  ['마침표', wrap('[Update] 제목.\n\n파일 수정\n- AGENTS.md: 설명'), true, false],
  ['틀린 분류 이름', wrap('[수정] 제목\n\n파일 수정\n- AGENTS.md: 설명'), true, false],
  ['유효한 수정', wrap('[Update] 제목\n\n파일 수정\n- AGENTS.md: 설명'), true, true],
  ['추가·제거', wrap('[Update] 제목\n\n추가\n- new.mjs: 설명\n\n제거\n- old.mjs: 설명'), true, true],
  ['여러 제안 중 오류', wrap('[Update] 제목\n\n파일 수정\n- AGENTS.md: 설명') + '\n' + wrap('[Add] 제목'), true, false],
];
for (const [name, message, found, valid] of cases) {
  test(name, () => {
    const result = inspectCommitProposals(message, entries);
    assert.equal(result.found, found);
    assert.equal(result.errors.length === 0, valid, result.errors.join('\n'));
  });
}

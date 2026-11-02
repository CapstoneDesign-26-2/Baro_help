import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import { mkdtempSync, mkdirSync, copyFileSync, readFileSync, writeFileSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import test from 'node:test';

const source = resolve(dirname(fileURLToPath(import.meta.url)), '../..');
const adapters = ['.codex/hooks.json', '.claude/settings.json'];

function fixture(t, spaced) {
  const temp = mkdtempSync(join(tmpdir(), 'harness-hook-'));
  t.after(() => rmSync(temp, { recursive: true, force: true }));
  const root = join(temp, spaced ? 'project with spaces 한글' : 'project');
  mkdirSync(join(root, '.agents/hooks'), { recursive: true });
  mkdirSync(join(root, 'src/nested'), { recursive: true });
  copyFileSync(join(source, '.agents/hooks/finish-check.mjs'), join(root, '.agents/hooks/finish-check.mjs'));
  copyFileSync(join(source, '.agents/hooks/commit-message.mjs'), join(root, '.agents/hooks/commit-message.mjs'));
  const init = spawnSync('git', ['init', '-q', root], { encoding: 'utf8' });
  assert.equal(init.status, 0, init.stderr);
  writeFileSync(join(root, 'src/main.demo'), 'changed\n');
  return root;
}

function runAdapter(adapter, cwd, payload) {
  const config = JSON.parse(readFileSync(join(source, adapter), 'utf8'));
  const command = config.hooks.Stop[0].hooks[0].command;
  return spawnSync(command, {
    shell: true, cwd, input: JSON.stringify(payload), encoding: 'utf8', timeout: 10000,
  });
}

for (const adapter of adapters) {
  for (const spaced of [false, true]) {
    for (const nested of [false, true]) {
      test(`${adapter}: spaced=${spaced}, nested=${nested}`, (t) => {
        const root = fixture(t, spaced);
        const result = runAdapter(adapter, nested ? join(root, 'src/nested') : root, {});
        assert.equal(result.status, 0, result.stderr);
        const output = JSON.parse(result.stdout);
        assert.equal(output.decision, 'block');
        assert.match(output.reason, /커밋 대상과 메시지를 제안/);
        assert.match(output.reason, /명시적으로 승인한 뒤에만 커밋/);
        assert.match(output.reason, /src\/main\.demo/);
      });
    }
  }
  test(`${adapter}: forwards stop_hook_active stdin`, (t) => {
    const root = fixture(t, true);
    const result = runAdapter(adapter, join(root, 'src/nested'), { stop_hook_active: true });
    assert.equal(result.status, 0, result.stderr);
    assert.equal(result.stdout, '');
  });
  test(`${adapter}: missing shared hook reports failure`, (t) => {
    const root = fixture(t, true);
    rmSync(join(root, '.agents/hooks/finish-check.mjs'));
    const result = runAdapter(adapter, join(root, 'src/nested'), {});
    assert.notEqual(result.status, 0);
    assert.match(result.stderr, /MODULE_NOT_FOUND/);
  });
}

const validProposal = '```text\n[Update] 승인 정책 반영\n\n추가\n- src/main.demo: 테스트 입력 추가\n```';
for (const adapter of adapters) {
  test(`${adapter}: rejects title-only proposal even after reminder cache and active stop`, (t) => {
    const root = fixture(t, true);
    runAdapter(adapter, root, {});
    const invalid = { stop_hook_active: true, last_assistant_message: '```text\n[Update] 제목만 제시\n```' };
    for (let i = 0; i < 2; i++) {
      const r = runAdapter(adapter, root, invalid);
      assert.equal(r.status, 0, r.stderr);
      assert.match(JSON.parse(r.stdout).reason, /파일별 본문이 없습니다/);
    }
  });
  test(`${adapter}: accepts corrected proposal and records invocation`, (t) => {
    const root = fixture(t, true);
    const r = runAdapter(adapter, root, { stop_hook_active: true, last_assistant_message: validProposal });
    assert.equal(r.status, 0, r.stderr);
    assert.equal(r.stdout, '');
    const event = JSON.parse(readFileSync(join(root, '.agents/.cache/finish-check.events.jsonl'), 'utf8').trim());
    assert.equal(event.check, 'commit-format');
    assert.equal(event.decision, 'pass');
  });
}

test('valid proposal does not suppress a missing documentation reminder', (t) => {
  const root = fixture(t, false);
  const r = runAdapter('.codex/hooks.json', root, { last_assistant_message: validProposal });
  assert.equal(r.status, 0, r.stderr);
  const output = JSON.parse(r.stdout);
  assert.match(output.reason, /코드가 변경됐으나 문서 변경이 없습니다/);
  assert.doesNotMatch(output.reason, /2\) 작업이 일단락/);
});

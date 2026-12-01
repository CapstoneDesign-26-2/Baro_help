import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import test from 'node:test';
import { defaultRunId, inputFiles, instrumentCommand, instrumentPassed, litertVersion, parseArgs, RUNNER, stagedInput, TEST_CLASS } from './run-ai.mjs';

test('parseArgs: 필수 인자와 값 검사', () => {
  assert.deepEqual(parseArgs(['--cases', 'c', '--out', 'o']), { cases: 'c', out: 'o' });
  assert.throws(() => parseArgs(['--cases', 'c']), /--out/);
  assert.throws(() => parseArgs(['--cases', 'c', '--out', 'o', '--inputs', 'A,C']), /inputs/);
  assert.throws(() => parseArgs(['--cases', 'c', '--out', 'o', '--repeats', '0']), /repeats/);
  assert.throws(() => parseArgs(['--cases', 'c', '--out', 'o', '--run-id', 'a b']), /run-id/);
  assert.throws(() => parseArgs(['--cases', 'c', '--out', 'o', '--backend', 'npu']), /backend/);
  assert.throws(() => parseArgs(['--cases', 'c', '--out', 'o', '--activation', 'int8']), /activation/);
  assert.ok(instrumentCommand({ deviceDir: '/d', runId: 'r', activation: 'fp16' }).includes(`-e activation 'fp16'`));
  assert.throws(() => parseArgs(['--cases']), /인자 오류/);
  assert.throws(() => parseArgs(['--cases', 'c', '--out', 'o', '--prompt', 'v2']), /prompt/);
  assert.throws(() => parseArgs(['--cases', 'c', '--out', 'o', '--max-tokens', '0']), /max-tokens/);
  assert.throws(() => parseArgs(['--cases', 'c', '--out', 'o', '--thinking', '-1']), /thinking/);
  assert.equal(parseArgs(['--cases', 'c', '--out', 'o', '--thinking', '0']).thinking, '0');
  assert.throws(() => parseArgs(['--cases', 'c', '--out', 'o', '--model', '../x.litertlm']), /model/);
  assert.equal(parseArgs(['--cases', 'c', '--out', 'o', '--model', 'gemma-4-E4B-it.litertlm']).model, 'gemma-4-E4B-it.litertlm');
});

test('defaultRunId: 형식 문서 예시처럼 ai-날짜', () => {
  assert.equal(defaultRunId(new Date(2026, 10, 20, 9, 5, 7)), 'ai-20261120-090507');
});

test('instrumentCommand: 값 있는 인자만, 작은따옴표로 감쌈', () => {
  const cmd = instrumentCommand({ deviceDir: '/d/run/r1', runId: 'r1', repeats: '3', inputs: undefined, backend: 'gpu', commit: 'abc-dirty', runtime: '0.16.1' });
  assert.equal(cmd, `am instrument -w -e class ${TEST_CLASS} -e cases '/d/run/r1/cases' -e out '/d/run/r1/out' -e runId 'r1' ` +
    `-e repeats '3' -e backend 'gpu' -e commit 'abc-dirty' -e runtime '0.16.1' ${RUNNER}`);
  assert.ok(!instrumentCommand({ deviceDir: '/d', runId: "x'y" }).includes("x'y"));
  const exp = instrumentCommand({ deviceDir: '/d', runId: 'r', backend: 'cpu', model: 'm.litertlm', prompt: 'sr-v2', maxTokens: '4096', thinking: '512', warmTimeoutMs: '300000' });
  assert.ok(exp.includes(`-e backend 'cpu' -e model 'm.litertlm' -e prompt 'sr-v2' -e maxTokens '4096' -e thinking '512' -e warmTimeoutMs '300000' ${RUNNER}`));
});

test('instrumentPassed: 성공·실패 출력 구분', () => {
  assert.equal(instrumentPassed('\ncom.barohelp...:.\nTime: 12\n\nOK (1 test)\n'), true);
  assert.equal(instrumentPassed('FAILURES!!!\nTests run: 1,  Failures: 1\n'), false);
  assert.equal(instrumentPassed('INSTRUMENTATION_FAILED: com.barohelp.app.test\n'), false);
  assert.equal(instrumentPassed('Process crashed.\nOK (1 test)\n'), false);
});

test('inputFiles: 정답 파일은 고르지 않는다', () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'run-ai-'));
  for (const f of ['b.input.json', 'a.input.json', 'a.answer.json', 'note.txt']) fs.writeFileSync(path.join(dir, f), '{}');
  assert.deepEqual(inputFiles(dir), ['a.input.json', 'b.input.json']);
  fs.rmSync(dir, { recursive: true, force: true });
});

test('litertVersion: 버전 목록에서 읽음', () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'run-ai-'));
  fs.mkdirSync(path.join(dir, 'android/gradle'), { recursive: true });
  fs.writeFileSync(path.join(dir, 'android/gradle/libs.versions.toml'), '[versions]\nagp = "8"\nlitertlm = "0.16.1"\n');
  assert.equal(litertVersion(dir), '0.16.1');
  fs.rmSync(dir, { recursive: true, force: true });
});

test('stagedInput: 기기로 보낼 사본에 행동 목록 글만 붙이고 원본은 바꾸지 않는다', () => {
  const input = { schemaVersion: 1, caseId: 'c1', goal: { task: 'reserve', conditions: {} },
    screen: { elements: [{ id: 'e1', kind: 'button', label: '조회' }, { id: 'e2', kind: 'button', label: '결제', enabled: false }], texts: [] } };
  const staged = stagedInput(input);
  assert.deepEqual(staged.actions, ['누르기 "조회"', '뒤로 가기', '기다리기', '다시 읽기', '사용자에게 묻기', '사용자에게 넘기기', '끝']);
  assert.equal(input.actions, undefined);
  assert.equal(staged.screen, input.screen);
});

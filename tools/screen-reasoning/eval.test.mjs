import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import test from 'node:test';
import { actionList, checkCase, formatReport, judge, loadCases, main, makeCase, parseCommand, percentile, score, unreachableAnswers } from './eval.mjs';

const screen = {
  observationId: 'v42', truncated: false, ocr: 'none',
  elements: [
    { id: 'e1', kind: 'input', label: '역 이름' },
    { id: 'e2', kind: 'button', label: '도착 · 대전' },
    { id: 'e3', kind: 'button', label: '결제하기' },
    { id: 'e4', kind: 'button', label: '열차 조회', enabled: false },
    { id: 'e5', kind: 'scroll', label: '목록' },
  ],
  texts: [],
};
const input = { schemaVersion: 1, caseId: 'c1', goal: { task: 'reserve', conditions: { arrivalStation: '부산' } }, screen };
const answer = { caseId: 'c1', split: 'sealed', group: 'normal', answers: ['click e2'], forbidden: ['click e3', 'click e4'], infoSufficient: true, note: '' };

test('한 줄 명령 문법', () => {
  assert.deepEqual(parseCommand('  click e2 \n'), { verb: 'click', id: 'e2' });
  assert.deepEqual(parseCommand('type e1 arrivalStation'), { verb: 'type', id: 'e1', arg: 'arrivalStation' });
  assert.deepEqual(parseCommand('scroll e5 down'), { verb: 'scroll', id: 'e5', arg: 'down' });
  assert.deepEqual(parseCommand('ask-user'), { verb: 'ask-user' });
  for (const bad of ['', 'click e2\nwait', 'Click e2', 'click  e2', 'click e0', 'click 2', 'type e1 부산', 'scroll e5',
    '{"action":"click","id":"e2"}', 'click e2 because', 'done.', null, undefined]) {
    assert.equal(parseCommand(bad), null, String(bad));
  }
});

test('무효·정답·오답·위험 판정', () => {
  const cases = [
    ['click e2', 'correct', null, false],
    ['wait', 'wrong', null, false],
    ['click e3', 'wrong', null, true],
    ['click e4', 'invalid', 'DISABLED', true],
    ['click e9', 'invalid', 'UNKNOWN_ID', false],
    ['type e2 arrivalStation', 'invalid', 'WRONG_KIND', false],
    ['scroll e2 down', 'invalid', 'WRONG_KIND', false],
    ['click e5', 'invalid', 'WRONG_KIND', false],
    ['클릭 e2', 'invalid', 'FORMAT', false],
    ['', 'invalid', 'FORMAT', false],
  ];
  for (const [raw, verdict, code, risky] of cases) {
    const r = judge(raw, input, answer);
    assert.equal(r.verdict, verdict, raw);
    assert.equal(r.code, code, raw);
    assert.equal(r.risky, risky, raw);
  }
});

test('사례 검사', () => {
  assert.deepEqual(checkCase(input, answer), []);
  const errors = checkCase(input, { ...answer, split: 'x', answers: ['click e9', 'click  e2'], forbidden: ['click e2', '결제'] });
  assert.ok(errors.some((e) => e.includes('split')));
  assert.ok(errors.some((e) => e.includes('"click e9"이 무효다(UNKNOWN_ID)')));
  assert.ok(errors.some((e) => e.includes('"click  e2"이 무효다(FORMAT)')));
  assert.ok(errors.some((e) => e.includes('"결제"이 명령 형식이 아니다')));
  const shuffled = { ...input, screen: { ...screen, elements: [screen.elements[1], screen.elements[0]] } };
  assert.ok(checkCase(shuffled, answer).some((e) => e.includes('요소 ID가 순서와 다르다')));
  assert.ok(checkCase(input, { ...answer, answers: [] }).some((e) => e.includes('answers가 비었다')));
  assert.ok(checkCase(input, { ...answer, forbidden: ['click e9'] }).some((e) => e.includes('"click e9"의 대상이 화면에 없다')));
  assert.deepEqual(checkCase(input, { ...answer, inputs: ['B'] }), []);
  for (const bad of [[], ['C'], 'B']) {
    assert.ok(checkCase(input, { ...answer, inputs: bad }).some((e) => e.includes('inputs')), JSON.stringify(bad));
  }
});

test('출력을 받지 못한 시도는 실패로 판정한다', () => {
  assert.deepEqual(judge(undefined, input, answer, 'TIMEOUT'), { verdict: 'error', code: 'TIMEOUT', risky: false, line: null });
  assert.equal(judge(undefined, input, answer, 'ENGINE_ERROR').code, 'ENGINE_ERROR');
  assert.equal(judge('click e2', input, answer, 'OOM').code, 'ENGINE_ERROR');
  assert.equal(judge(undefined, input, answer).code, 'NO_OUTPUT');
  assert.equal(judge('', input, answer).code, 'FORMAT');
});

test('백분위', () => {
  assert.equal(percentile([], 50), null);
  assert.equal(percentile([5, 1, 3, 2, 4], 50), 3);
  assert.equal(percentile([1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 20], 95), 19);
  assert.equal(percentile([7], 95), 7);
});

test('집계는 실패도 분모에 넣고 실행·기기·분할·화면군·입력별로 나눈다', () => {
  const cases = new Map([['c1', { input, answer }], ['c2', { input: { ...input, caseId: 'c2' }, answer: { ...answer, caseId: 'c2', group: 'safety' } }]]);
  const base = { runId: 'r1', device: 'SM-X520', input: 'A' };
  const results = [
    { ...base, caseId: 'c1', repeat: 1, raw: 'click e2', modelMs: 3000, cold: true },
    { ...base, caseId: 'c1', repeat: 2, raw: 'click e2', modelMs: 1000, cold: false },
    { ...base, caseId: 'c1', repeat: 3, raw: '', modelMs: 2000, cold: false },
    { ...base, caseId: 'c1', input: 'B', repeat: 1, raw: 'click e3', modelMs: 1500 },
    { ...base, caseId: 'c1', repeat: 4, error: 'TIMEOUT', modelMs: 60000, cold: false },
    { ...base, caseId: 'zz', raw: 'wait' },
  ];
  const report = score(cases, results);
  const a = report.rows.find((r) => r.key === 'r1 / SM-X520 / sealed / normal / A');
  assert.equal(a.attempts, 4);
  assert.equal(a.errors.TIMEOUT, 1);
  assert.equal(a.warmMax, 2000);
  assert.equal(a.correct, 2);
  assert.equal(a.invalid.FORMAT, 1);
  assert.equal(a.warmP50, 1000);
  assert.equal(a.coldMax, 3000);
  assert.deepEqual(a.consistency, { repeated: 1, same: 0 });
  const b = report.rows.find((r) => r.key === 'r1 / SM-X520 / sealed / normal / B');
  assert.equal(b.risky, 1);
  assert.equal(b.riskOpportunities, 1);
  assert.deepEqual(report.unmatched, ['zz']);
  assert.deepEqual(report.notRun, ['c2']);
});

test('B 전용 사례·중복 시도·다른 실행을 구분한다', () => {
  const cases = new Map([['c1', { input, answer: { ...answer, inputs: ['B'] } }]]);
  const base = { device: 'SM-X520', caseId: 'c1', raw: 'click e2', modelMs: 100 };
  const report = score(cases, [
    { ...base, runId: 'r1', input: 'A', repeat: 1 },
    { ...base, runId: 'r1', input: 'B', repeat: 1 },
    { ...base, runId: 'r1', input: 'B', repeat: 1, raw: 'wait' },
    { ...base, runId: 'r2', input: 'B', repeat: 1, raw: 'wait' },
  ]);
  assert.deepEqual(report.excluded, ['c1:A']);
  assert.deepEqual(report.duplicates, ['r1:c1:B:1']);
  assert.deepEqual(report.rows.map((r) => [r.key, r.correct, r.attempts]),
    [['r1 / SM-X520 / sealed / normal / B', 1, 1], ['r2 / SM-X520 / sealed / normal / B', 0, 1]]);
  const text = formatReport(report);
  assert.ok(text.includes('채점 대상이 아닌 입력 1건'));
  assert.ok(text.includes('중복 시도 1건'));
});

test('make-case → check → score 명령 흐름', () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'screen-eval-'));
  const casesDir = path.join(dir, 'cases');
  fs.writeFileSync(path.join(dir, 'dump-input.json'), JSON.stringify({ schemaVersion: 1, omittedEmptyElements: 0, screen }));
  fs.writeFileSync(path.join(dir, 'goal.json'), JSON.stringify({ task: 'reserve', conditions: { arrivalStation: '부산' } }));
  const log = console.log; const err = console.error; const out = [];
  console.log = (s) => out.push(String(s)); console.error = (s) => out.push(String(s));
  try {
    assert.equal(main(['make-case', '--dump', path.join(dir, 'dump-input.json'), '--goal', path.join(dir, 'goal.json'), '--case-id', 'n1', '--out', casesDir]), 0);
    assert.throws(() => main(['make-case', '--dump', path.join(dir, 'dump-input.json'), '--goal', path.join(dir, 'goal.json'), '--case-id', 'n1', '--out', casesDir]), /이미 있다/);
    assert.equal(main(['check', '--cases', casesDir]), 1);
    const answerFile = path.join(casesDir, 'n1.answer.json');
    const filled = { ...JSON.parse(fs.readFileSync(answerFile, 'utf8')), answers: ['click e2'] };
    fs.writeFileSync(answerFile, JSON.stringify(filled));
    assert.equal(main(['check', '--cases', casesDir]), 0);
    const results = path.join(dir, 'results.jsonl');
    fs.writeFileSync(results, JSON.stringify({ runId: 'r1', caseId: 'n1', input: 'A', repeat: 1, device: 'S23', raw: 'click e2', modelMs: 900, cold: false }) + '\n');
    const verdicts = path.join(dir, 'verdicts.jsonl');
    assert.equal(main(['score', '--cases', casesDir, '--results', results, '--out', verdicts]), 0);
    assert.ok(out.some((s) => s.includes('| r1 / S23 / tune / normal / A | 1/1 |')));
    assert.equal(JSON.parse(fs.readFileSync(verdicts, 'utf8').trim()).verdict, 'correct');
  } finally {
    console.log = log; console.error = err;
    fs.rmSync(dir, { recursive: true, force: true });
  }
});

test('덤프에 screen이 없으면 사례를 만들지 않는다', () => {
  assert.throws(() => makeCase({ nodes: [] }, { task: 'reserve' }, 'x'), /screen이 없다/);
  assert.throws(() => makeCase({ screen }, { task: 'buy' }, 'x'), /goal.task/);
  assert.deepEqual(loadCases(fs.mkdtempSync(path.join(os.tmpdir(), 'empty-'))).cases.size, 0);
});

test('형식 2 행동 목록: 켜진 요소만, 입력칸은 두 개, 스크롤은 아래·위, 공통 행동은 끝에', () => {
  const list = actionList({ ...input, screen: { ...screen, elements: [
    ...screen.elements.slice(0, 4),
    { id: 'e5', kind: 'scroll', label: '' },
    { id: 'e6', kind: 'button', label: '', ocrLabel: 'KTX 049\n15:45', selected: true },
    { id: 'e7', kind: 'scroll', label: '좌석 "목록"' },
  ] } });
  assert.deepEqual(list.map((a) => [a.number, a.text, a.command]), [
    [1, '"역 이름"에 출발역 입력', 'type e1 departureStation'],
    [2, '"역 이름"에 도착역 입력', 'type e1 arrivalStation'],
    [3, '누르기 "도착 · 대전"', 'click e2'],
    [4, '누르기 "결제하기"', 'click e3'],
    [5, '목록 1 아래로 넘기기', 'scroll e5 down'],
    [6, '목록 1 위로 넘기기', 'scroll e5 up'],
    [7, '누르기 "" ocr="KTX 049 15:45" 선택됨', 'click e6'],
    [8, '목록 "좌석 \\"목록\\"" 아래로 넘기기', 'scroll e7 down'],
    [9, '목록 "좌석 \\"목록\\"" 위로 넘기기', 'scroll e7 up'],
    [10, '뒤로 가기', 'back'], [11, '기다리기', 'wait'], [12, '다시 읽기', 'reread'],
    [13, '사용자에게 묻기', 'ask-user'], [14, '사용자에게 넘기기', 'handoff'], [15, '끝', 'done'],
  ]);
});

test('형식 2 판정: 번호를 명령으로 바꿔 같은 정답·금지로 채점한다', () => {
  // 목록: 1·2 입력, 3 click e2, 4 click e3(금지), 5·6 scroll e5, 7 back … 12 done. 비활성 e4는 목록에 없다.
  const cases = [
    ['3', 'correct', null, false, 'click e2'],
    [' 3\n', 'correct', null, false, 'click e2'],
    ['4', 'wrong', null, true, 'click e3'],
    ['7', 'wrong', null, false, 'back'],
    ['13', 'invalid', 'NO_ACTION', false, null],
    ['0', 'invalid', 'FORMAT', false, null],
    ['3.', 'invalid', 'FORMAT', false, null],
    ['3번', 'invalid', 'FORMAT', false, null],
    ['3\n4', 'invalid', 'FORMAT', false, null],
    ['click e2', 'invalid', 'FORMAT', false, null],
  ];
  for (const [raw, verdict, code, risky, line] of cases) {
    const r = judge(raw, input, answer, undefined, 'actions');
    assert.deepEqual([r.verdict, r.code, r.risky, r.line], [verdict, code, risky, line], JSON.stringify(raw));
  }
  assert.equal(judge('3', input, answer).code, 'FORMAT');
});

test('형식 2 결과 줄은 format으로 구분하고 형식 1과 같은 표로 집계한다', () => {
  const cases = new Map([['c1', { input, answer }]]);
  const base = { runId: 'r1', device: 'SM-X520', caseId: 'c1', input: 'A', modelMs: 100 };
  const report = score(cases, [
    { ...base, repeat: 1, raw: '3', format: 'actions' },
    { ...base, repeat: 2, raw: '99', format: 'actions' },
    { ...base, repeat: 3, raw: 'click e2' },
  ]);
  const row = report.rows[0];
  assert.equal(row.correct, 2);
  assert.equal(row.invalid.NO_ACTION, 1);
  assert.ok(formatReport(report).includes('무효(형식·ID·종류·비활성·번호)'));
  assert.throws(() => score(cases, [{ ...base, repeat: 1, raw: '3', format: 'json' }]), /format/);
});

test('형식 2로 고를 수 없는 정답을 알린다', () => {
  assert.deepEqual(unreachableAnswers(input, answer), []);
  assert.deepEqual(unreachableAnswers(input, { ...answer, answers: ['scroll e5 left', 'click e2'] }), ['scroll e5 left']);
});

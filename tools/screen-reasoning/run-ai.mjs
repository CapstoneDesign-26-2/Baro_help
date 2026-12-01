// 화면 추론 실험 AI 실행 (PC 전용, 의존성 없음). 사례 폴더를 넣으면 결과 JSONL과 실행 정보 파일이 나온다.
// 형식 원본: docs/plan/screen-reasoning-io.md 5절. 사용법: docs/projects/baro-help/guide/screen-reasoning-eval-tools.md
//
//   node tools/screen-reasoning/run-ai.mjs --cases <사례 폴더> --out <결과 폴더>
//        [--run-id <id>] [--repeats 3] [--inputs A,B] [--backend gpu|cpu] [--serial <기기>]
//        [--model gemma-4-E2B-it.litertlm] [--prompt sr-v2] [--max-tokens 2048] [--thinking <생각 토큰 예산>] [--activation fp32|fp16|default] [--warm-timeout-ms 60000] [--cold-timeout-ms 120000]
//
// 기본값(GPU·2048·sr-v2·생각 끔·웜 60초/콜드 120초)이 팀 형식의 실행 방법이다. 나머지 값은 비교 실험용이며 run.json에 남는다.
//
// 미리 할 일: 기기에 debug 앱과 테스트 앱 설치(`gradlew :app:installDebug :app:installDebugAndroidTest`),
// 모델 파일을 앱 외부 저장소 files/에 push. 기기 실행기는 android/app/src/androidTest/.../ai/ScreenReasoningDeviceTest.kt.
//
// 사례 폴더에서 `<caseId>.input.json`만 기기로 보낸다(정답 파일은 보내지 않는다).
// 보내는 사본에는 형식 2 행동 목록의 글(`actions`)을 붙인다. 입력에서 기계적으로 만든 것이며 정답 정보는 없다.
// 기기(sr-v4 이상)와 채점기가 같은 함수(eval.mjs actionList)의 목록을 쓰게 하기 위해서다.
// 실행이 끝나면 기기에 보낸 사례와 결과를 지운다(봉인셋이 기기에 남지 않게).

import { execFileSync, spawnSync } from 'node:child_process';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';
import { actionList } from './eval.mjs';

export const APP_FILES = '/sdcard/Android/data/com.barohelp.app/files';
export const RUNNER = 'com.barohelp.app.test/androidx.test.runner.AndroidJUnitRunner';
export const TEST_CLASS = 'com.barohelp.app.ai.ScreenReasoningDeviceTest';
const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../..');

export function parseArgs(argv) {
  const opts = {};
  for (let i = 0; i < argv.length; i += 2) {
    if (!argv[i].startsWith('--') || argv[i + 1] === undefined) throw new Error(`인자 오류: ${argv[i]}`);
    opts[argv[i].slice(2)] = argv[i + 1];
  }
  for (const key of ['cases', 'out']) if (!opts[key]) throw new Error(`--${key}가 필요하다`);
  if (opts['run-id'] && !/^[A-Za-z0-9._-]+$/.test(opts['run-id'])) throw new Error('--run-id는 영문·숫자·._-만 쓴다');
  if (opts.repeats && !/^[1-9][0-9]*$/.test(opts.repeats)) throw new Error('--repeats는 1 이상의 정수');
  if (opts.inputs && !opts.inputs.split(',').every((v) => v === 'A' || v === 'B')) throw new Error('--inputs는 A·B 중에서 고른다');
  if (opts.backend && !['gpu', 'cpu'].includes(opts.backend)) throw new Error('--backend는 gpu·cpu 중 하나');
  if (opts.prompt && !/^sr-v[0-9]+$/.test(opts.prompt)) throw new Error('--prompt는 sr-v<번호>');
  if (opts.model && !/^[A-Za-z0-9._-]+\.litertlm$/.test(opts.model)) throw new Error('--model은 기기 files/ 안의 .litertlm 파일 이름');
  for (const key of ['max-tokens', 'warm-timeout-ms', 'cold-timeout-ms']) {
    if (opts[key] && !/^[1-9][0-9]*$/.test(opts[key])) throw new Error(`--${key}는 1 이상의 정수`);
  }
  if (opts.thinking && !/^[0-9]+$/.test(opts.thinking)) throw new Error('--thinking은 0 이상의 정수');
  if (opts.activation && !['fp32', 'fp16', 'default'].includes(opts.activation)) throw new Error('--activation은 fp32·fp16·default 중 하나');
  return opts;
}

export function defaultRunId(date = new Date()) {
  const p = (n) => String(n).padStart(2, '0');
  return `ai-${date.getFullYear()}${p(date.getMonth() + 1)}${p(date.getDate())}-${p(date.getHours())}${p(date.getMinutes())}${p(date.getSeconds())}`;
}

/** `adb shell` 뒤에 붙일 instrument 명령. 값은 작은따옴표로 감싸 기기 셸이 나누지 않게 한다. */
export function instrumentCommand({ deviceDir, runId, repeats, inputs, backend, model, prompt, maxTokens, thinking, activation, warmTimeoutMs, coldTimeoutMs, commit, runtime }) {
  const extras = { cases: `${deviceDir}/cases`, out: `${deviceDir}/out`, runId, repeats, inputs, backend, model, prompt, maxTokens, thinking, activation,
    warmTimeoutMs, coldTimeoutMs, commit, runtime };
  const parts = ['am', 'instrument', '-w', '-e', 'class', TEST_CLASS];
  for (const [key, value] of Object.entries(extras)) {
    if (value !== undefined && value !== null && value !== '') parts.push('-e', key, `'${String(value).replace(/'/g, '')}'`);
  }
  parts.push(RUNNER);
  return parts.join(' ');
}

/** instrument 출력이 테스트 1건 성공인지. 모델이 없어 건너뛴 경우도 OK로 나오므로 결과 파일 유무를 따로 본다. */
export function instrumentPassed(output) {
  return /^OK \(1 test\)/m.test(output) && !/FAILURES!!!|INSTRUMENTATION_FAILED|Process crashed/.test(output);
}

export function inputFiles(dir) {
  return fs.readdirSync(dir).filter((f) => f.endsWith('.input.json')).sort();
}

/** 기기로 보낼 사례 사본. 형식 2 행동 목록의 글을 `actions`로 붙인다. */
export function stagedInput(input) {
  return { ...input, actions: actionList(input).map((a) => a.text) };
}

export function litertVersion(root = ROOT) {
  const toml = fs.readFileSync(path.join(root, 'android/gradle/libs.versions.toml'), 'utf8');
  return toml.match(/^litertlm\s*=\s*"([^"]+)"/m)?.[1] ?? null;
}

function gitCommit(root = ROOT) {
  try {
    const sha = execFileSync('git', ['rev-parse', '--short', 'HEAD'], { cwd: root, encoding: 'utf8' }).trim();
    const dirty = execFileSync('git', ['status', '--porcelain'], { cwd: root, encoding: 'utf8' }).trim() !== '';
    return dirty ? `${sha}-dirty` : sha;
  } catch {
    return null;
  }
}

function adb(serial, args, options = {}) {
  const full = serial ? ['-s', serial, ...args] : args;
  const result = spawnSync('adb', full, { encoding: 'utf8', maxBuffer: 64 * 1024 * 1024, ...options });
  if (result.error) throw new Error(`adb 실행 실패: ${result.error.message}`);
  return result;
}

function must(result, what) {
  if (result.status !== 0) throw new Error(`${what} 실패: ${(result.stderr || result.stdout || '').trim()}`);
  return result.stdout;
}

export function main(argv) {
  const opts = parseArgs(argv);
  const runId = opts['run-id'] ?? defaultRunId();
  const files = inputFiles(opts.cases);
  if (files.length === 0) throw new Error(`사례 입력(*.input.json)이 없다: ${opts.cases}`);
  const local = { jsonl: path.join(opts.out, `${runId}.jsonl`), run: path.join(opts.out, `${runId}.run.json`) };
  if (fs.existsSync(local.jsonl) || fs.existsSync(local.run)) throw new Error(`이미 있는 실행 ID: ${runId}`);

  const serial = opts.serial;
  if (must(adb(serial, ['get-state']), '기기 확인').trim() !== 'device') throw new Error('연결된 기기가 없다');
  const deviceDir = `${APP_FILES}/screen-reasoning/run/${runId}`;
  const staging = fs.mkdtempSync(path.join(os.tmpdir(), 'baro-sr-'));
  try {
    const stagedCases = path.join(staging, 'cases');
    fs.mkdirSync(stagedCases);
    for (const f of files) {
      const input = JSON.parse(fs.readFileSync(path.join(opts.cases, f), 'utf8').replace(/^\uFEFF/, ''));
      fs.writeFileSync(path.join(stagedCases, f), JSON.stringify(stagedInput(input)));
    }
    must(adb(serial, ['shell', `rm -rf '${deviceDir}' && mkdir -p '${deviceDir}'`]), '기기 폴더 준비');
    must(adb(serial, ['push', stagedCases, `${deviceDir}/cases`]), '사례 보내기');
    console.log(`사례 ${files.length}건을 보냈다. 실행 ID ${runId}`);

    const command = instrumentCommand({
      deviceDir, runId, repeats: opts.repeats, inputs: opts.inputs, backend: opts.backend, model: opts.model, prompt: opts.prompt,
      maxTokens: opts['max-tokens'], thinking: opts.thinking, activation: opts.activation,
      warmTimeoutMs: opts['warm-timeout-ms'], coldTimeoutMs: opts['cold-timeout-ms'],
      commit: gitCommit(), runtime: litertVersion(),
    });
    const run = adb(serial, ['shell', command], { stdio: ['ignore', 'pipe', 'inherit'] });
    process.stdout.write(run.stdout ?? '');

    fs.mkdirSync(opts.out, { recursive: true });
    const pulled = [];
    for (const name of [`${runId}.jsonl`, `${runId}.run.json`]) {
      const result = adb(serial, ['pull', `${deviceDir}/out/${name}`, path.join(opts.out, name)]);
      if (result.status === 0) pulled.push(name);
    }
    if (!instrumentPassed(run.stdout ?? '') || pulled.length < 2) {
      console.error(`실행 실패 또는 결과 없음(받은 파일: ${pulled.join(', ') || '없음'}). 기기 로그: adb logcat -d -s BaroScreenEval:I`);
      return 1;
    }
    console.log(`결과: ${local.jsonl}\n실행 정보: ${local.run}`);
    console.log(`채점: node tools/screen-reasoning/eval.mjs score --cases ${opts.cases} --results ${local.jsonl}`);
    return 0;
  } finally {
    fs.rmSync(staging, { recursive: true, force: true });
    adb(serial, ['shell', `rm -rf '${deviceDir}'`]);
  }
}

if (process.argv[1] && import.meta.url === pathToFileURL(path.resolve(process.argv[1])).href) {
  try { process.exitCode = main(process.argv.slice(2)); } catch (e) { console.error(e.message); process.exitCode = 1; }
}

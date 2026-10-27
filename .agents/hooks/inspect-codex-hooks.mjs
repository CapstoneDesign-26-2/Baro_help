// 설치된 Codex의 공개 JSON-RPC hooks/list를 읽는다. 승인·설정 변경·모델 호출 없음.
import { spawn } from 'node:child_process';
import { createInterface } from 'node:readline';
import { resolve } from 'node:path';
const cwd = resolve(process.argv[2] || process.cwd());
const child = spawn('codex', ['app-server', '--listen', 'stdio://'], { cwd, stdio: ['pipe', 'pipe', 'pipe'] });
let finished = false;
const timer = setTimeout(() => finish(1, { error: 'hooks/list timeout' }), 20000);
function finish(code, value) {
  if (finished) return;
  finished = true;
  clearTimeout(timer);
  console.log(JSON.stringify(value, null, 2));
  child.kill();
  process.exitCode = code;
}
child.on('error', (e) => finish(1, { error: e.message }));
child.stderr.on('data', () => {}); // 무관한 전역 설정과 인증 정보를 출력하지 않는다.
child.on('exit', (code) => { if (!finished) finish(1, { error: `app-server exited ${code}` }); });
const send = (value) => child.stdin.write(JSON.stringify(value) + '\n');
createInterface({ input: child.stdout }).on('line', (line) => {
  let message;
  try { message = JSON.parse(line); } catch { return; }
  if (message.id === 1) {
    if (message.error) return finish(1, message.error);
    send({ method: 'initialized', params: {} });
    send({ id: 2, method: 'hooks/list', params: { cwds: [cwd] } });
  }
  if (message.id === 2) {
    if (message.error) return finish(1, message.error);
    finish(0, { inspectedAt: new Date().toISOString(), entries: message.result.data.map((entry) => ({
      cwd: entry.cwd, errors: entry.errors, warnings: entry.warnings,
      hooks: entry.hooks.filter((h) => h.sourcePath === resolve(cwd, '.codex/hooks.json')).map((h) => ({
        sourcePath: h.sourcePath, event: h.eventName, enabled: h.enabled,
        trustStatus: h.trustStatus, currentHash: h.currentHash,
      })),
    })) });
  }
});
send({ id: 1, method: 'initialize', params: {
  clientInfo: { name: 'baro_hook_inspection', version: '1.0.0' },
  capabilities: { experimentalApi: true },
} });

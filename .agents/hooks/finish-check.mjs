#!/usr/bin/env node
// finish-check — 작업 종료 전 "문서 동기화 검토 → 커밋 메시지 제안"을 순서대로 리마인드한다.
//
// 이 파일이 Stop hook의 유일한 원본이다. Claude Code와 Codex가 같은 스크립트를 호출한다.
// - 셸 비종속: sh/PowerShell을 쓰지 않으므로 Windows/macOS/Linux에서 같은 명령으로 동작한다.
// - 출력 규약: 두 하네스 모두 `exit 0 + stdout JSON`을 파싱하고, 세션에 텍스트를 되돌리는
//   필드는 `decision: "block"` + `reason`이다. stderr + exit 2 방식은 하네스마다 처리가 달라 쓰지 않는다.
// - 의미 판단(문서가 정말 필요한가, 커밋을 어떻게 쪼갤 것인가)은 update-docs / prepare-commit 절차가 한다.
// - 일반 리마인더만 변경 집합별 캐시한다. 제안 형식 오류는 매번 검사한다.
//
// 요구 사항: Node 18+ (외부 의존성 없음), git.

import { execFileSync } from "node:child_process";
import { createHash } from "node:crypto";
import { appendFileSync, mkdirSync, readFileSync, writeFileSync } from "node:fs";
import { join } from "node:path";
import { inspectCommitProposals } from "./commit-message.mjs";

// ── 프로젝트별 조정 지점 ──────────────────────────────────────────────
// 확장자로 "언어"를 나열하지 않는다(프레임워크·언어 종속을 만들지 않기 위해).
// 대신 문서·자산·잠금 파일만 제외하고, 나머지 변경을 코드로 본다.
// 프로젝트에서 생성물·자동 생성 경로가 있으면 여기에 한 줄씩 추가한다.
const NON_CODE = [
  /(^|\/)docs\//,
  /\.(md|markdown|txt|rst|adoc)$/i,
  /\.(png|jpe?g|gif|svg|webp|ico|pdf|woff2?|ttf)$/i,
  /(^|\/)(LICENSE|NOTICE|CHANGELOG)([^/]*)$/i,
  /(^|\/)\.gitignore$/,
  /(package-lock\.json|yarn\.lock|pnpm-lock\.yaml|poetry\.lock|Cargo\.lock|go\.sum)$/,
];

// 문서로 볼 경로. 이 중 하나라도 바뀌었으면 "문서 미갱신" 신호를 보내지 않는다.
const IS_DOC = [/(^|\/)docs\//, /\.md$/i];
// ────────────────────────────────────────────────────────────────────

const matchesAny = (patterns, value) => patterns.some((re) => re.test(value));

function git(args, options = {}) {
  return execFileSync("git", args, {
    encoding: "utf8",
    stdio: ["ignore", "pipe", "ignore"],
    ...options,
  });
}

function readStdin() {
  try {
    return readFileSync(0, "utf8");
  } catch {
    return "";
  }
}

// 형식 검사는 리마인더 캐시와 stop_hook_active보다 먼저 판단한다.
let input = {};
try {
  const parsed = JSON.parse(readStdin() || "{}");
  if (parsed && typeof parsed === "object" && !Array.isArray(parsed)) input = parsed;
} catch { /* 이전 호스트의 비JSON 입력 호환 */ }

let root;
try {
  root = git(["rev-parse", "--show-toplevel"]).trim();
} catch {
  process.exit(0); // git 저장소가 아니면 조용히 잠잔다.
}
if (!root) process.exit(0);

// `-z`는 NUL 구분이라 공백·유니코드 경로를 따옴표로 감싸지 않는다(파싱 안정).
let records;
try {
  // `--untracked-files=all`이 없으면 신규 디렉터리가 한 줄로 접혀 파일별 판정이 안 된다.
  records = git(["status", "--porcelain", "-z", "--untracked-files=all"], { cwd: root })
    .split("\0")
    .filter(Boolean);
} catch {
  process.exit(0);
}

const entries = [];
for (let i = 0; i < records.length; i += 1) {
  const record = records[i];
  const status = record.slice(0, 2);
  const path = record.slice(3);
  if (!path) continue;
  // R/C 상태는 다음 레코드가 원본 경로다. 소비만 하고 버린다.
  if (status[0] === "R" || status[0] === "C") i += 1;
  entries.push({ status, path });
}
const result = inspectCommitProposals(typeof input.last_assistant_message === "string" ? input.last_assistant_message : "", entries);

// 내용/경로/대화 원문 없이 실행 여부와 판단만 기록한다.
function recordEvent(decision, check) {
  try {
    const dir = join(root, ".agents", ".cache");
    mkdirSync(dir, { recursive: true });
    appendFileSync(join(dir, "finish-check.events.jsonl"), JSON.stringify({
      time: new Date().toISOString(), sessionId: input.session_id ?? null,
      turnId: input.turn_id ?? null, event: input.hook_event_name ?? "direct",
      decision, check, errorCount: result.errors.length,
    }) + "\n");
  } catch { /* 진단 기록 실패가 본래의 검사를 막지 않게 한다. */ }
}

if (result.errors.length) {
  recordEvent("block", "commit-format");
  process.stdout.write(JSON.stringify({ decision: "block", reason:
    "[finish-check] 커밋 제안 형식을 수정하세요." + "\n" + result.errors.join("\n") +
    "\nprepare-commit 절차에 따라 파일별 본문을 제시하고, 승인 전에는 커밋하지 마세요." }));
  process.exit(0);
}
if (input.stop_hook_active === true || entries.length === 0) {
  recordEvent("pass", result.found ? "commit-format" : input.stop_hook_active === true ? "recursion-guard" : "clean");
  process.exit(0);
}

const codeChanged = entries.filter((e) => !matchesAny(NON_CODE, e.path));
const docsChanged = entries.filter((e) => matchesAny(IS_DOC, e.path));

function signatureOf(list) {
  const hash = createHash("sha256");
  for (const { status, path } of list) {
    let content = "missing";
    try {
      content = createHash("sha256").update(readFileSync(join(root, path))).digest("hex");
    } catch {
      // 삭제된 파일은 "missing"으로 서명에 남는다.
    }
    hash.update(`${status} | ${path} | ${content}\n`);
  }
  return hash.digest("hex");
}

const cacheDir = join(root, ".agents", ".cache");
try {
  mkdirSync(cacheDir, { recursive: true });
} catch {
  // 캐시를 못 만들면 매번 알리게 된다. 기능은 유지된다.
}

function isNewSignature(stampName, signature) {
  const stamp = join(cacheDir, stampName);
  try {
    if (readFileSync(stamp, "utf8") === signature) return false;
  } catch {
    // 스탬프가 없으면 새 변경으로 본다.
  }
  try {
    writeFileSync(stamp, signature);
  } catch {
    // 쓰기 실패는 무시한다(중복 알림만 발생).
  }
  return true;
}

const needDocs =
  codeChanged.length > 0 &&
  docsChanged.length === 0 &&
  isNewSignature("finish-docs.stamp", signatureOf(codeChanged));

const needCommit = !result.found && isNewSignature("finish-commit.stamp", signatureOf(entries));

if (!needDocs && !needCommit) {
  recordEvent("pass", result.found ? "commit-format" : "reminder-cached");
  process.exit(0);
}
recordEvent("block", "reminder");

const lines = ["[finish-check] 작업 종료 전 완료 절차를 확인하세요."];
if (needDocs) {
  lines.push(
    "",
    "1) 코드가 변경됐으나 문서 변경이 없습니다. update-docs 절차로 문서 갱신 필요 여부를 판단하세요.",
    "   변경된 코드 파일:",
    ...codeChanged.map((e) => `   - ${e.path}`),
    "   갱신이 불필요하면 사유를 한 줄로 보고하세요.",
  );
}
if (needCommit) {
  lines.push(
    "",
    "2) 작업이 일단락됐다면 prepare-commit 절차로 이번 작업분의 커밋 대상과 메시지를 제안하세요.",
    "   사용자가 해당 제안을 명시적으로 승인한 뒤에만 커밋하고, push는 별도 요청이 있을 때만 하세요.",
  );
}
lines.push("", "위 순서대로 처리한 뒤 종료하세요. 같은 변경 집합에는 각 신호가 한 번만 표시됩니다.");

process.stdout.write(
  JSON.stringify({
    decision: "block",
    reason: lines.join("\n"),
    systemMessage: "finish-check: 종료 전 문서·커밋 절차를 확인하세요.",
  }),
);
process.exit(0);

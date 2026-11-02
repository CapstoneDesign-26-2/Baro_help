// 커밋 제안만 검사한다. 일반 응답은 통과하며, 변경 소유권은 에이전트가 판단한다.
const CATEGORIES = ['Add', 'Update', 'Remove', 'Docs', 'Test', 'Config', 'Improve', 'Refactor', 'Fix'];
const TITLE_START = new RegExp(`^\\[(?:${CATEGORIES.join('|')})\\]`);
const ANY_TITLE = /^\[[^\]\r\n]+\]/;
const SECTION_LINE = /^(?:파일 수정|추가|제거)[ \t]*\r?$/m;

export function inspectCommitProposals(message, entries = []) {
  const blocks = [...message.matchAll(/^```[^\n]*\n([\s\S]*?)^```\s*$/gm)]
    .map((m) => m[1].trim())
    // 분류가 틀려도 본문 절이 있으면 커밋 제안으로 보고 검사한다.
    .filter((s) => TITLE_START.test(s) || (ANY_TITLE.test(s) && SECTION_LINE.test(s)));
  const errors = [];
  const files = [];
  if (!blocks.length) {
    if (message.split(/\r?\n/).some((line) => TITLE_START.test(line))) {
      errors.push('커밋 제안은 파일별 본문이 포함된 코드블록으로 제시하세요.');
    }
    return { found: errors.length > 0, errors, files };
  }
  const changed = new Map(entries.map((e) => [e.path, e.status]));
  for (const [index, block] of blocks.entries()) {
    const lines = block.split(/\r?\n/);
    if (!TITLE_START.test(lines[0])) errors.push(`제안 ${index + 1}: 분류는 ${CATEGORIES.join('/')} 중 하나로 작성하세요.`);
    if (!/^\[[^\]\r\n]+\][ \t]+\S/.test(lines[0])) errors.push(`제안 ${index + 1}: 분류 뒤에 짧은 제목을 작성하세요.`);
    if (/\.$/.test(lines[0])) errors.push(`제안 ${index + 1}: 제목 끝 마침표를 제거하세요.`);
    let section = null;
    let count = 0;
    let total = 0;
    const seenSections = new Set();
    const seenFiles = new Set();
    function closeSection() {
      if (section && count === 0) errors.push(`제안 ${index + 1}: 빈 '${section}' 절을 채우거나 제거하세요.`);
    }
    for (const line of lines.slice(1)) {
      if (!line.trim()) continue;
      if (['파일 수정', '추가', '제거'].includes(line.trim())) {
        closeSection();
        section = line.trim(); count = 0;
        if (seenSections.has(section)) errors.push(`제안 ${index + 1}: '${section}' 절이 중복됐습니다.`);
        seenSections.add(section);
        continue;
      }
      const row = line.match(/^-\s+`?([^`\n]+?)`?:\s+(.+\S|\S)\s*$/);
      if (!section || !row) {
        errors.push(`제안 ${index + 1}: '${line}'을 '절 제목'과 '- 경로: 변경 설명' 형식으로 작성하세요.`);
        continue;
      }
      const path = row[1].trim();
      count += 1; total += 1; files.push(path);
      if (seenFiles.has(path)) errors.push(`제안 ${index + 1}: '${path}'가 중복됐습니다.`);
      seenFiles.add(path);
      if (entries.length) {
        const status = changed.get(path);
        if (!status) errors.push(`제안 ${index + 1}: '${path}'는 현재 변경 파일이 아닙니다. 경로를 확인하세요.`);
        else {
          const expected = status === '??' || status[0] === 'A' ? '추가'
            : status.includes('D') ? '제거' : '파일 수정';
          if (section !== expected) errors.push(`제안 ${index + 1}: '${path}'는 '${expected}' 절에 적어야 합니다.`);
        }
      }
    }
    closeSection();
    if (total === 0) errors.push(`제안 ${index + 1}: 파일별 본문이 없습니다. 해당하는 '파일 수정/추가/제거' 절을 작성하세요.`);
  }
  return { found: true, errors, files };
}

#!/usr/bin/env node
// 공공데이터포털 CSV 두 개로 AI 역 이름 확인(checkStations)에 쓰는 역 이름 목록 파일을 만든다.
//
// 사용법:
//   node tools/korail-stations.mjs <역 위치 정보 CSV> <역키로정내역 CSV> [출력 경로]
//
// 입력(공공데이터포털에서 내려받는다, 이용허락범위 제한 없음):
//   - 한국철도공사_역 위치 정보(15127532): https://www.data.go.kr/data/15127532/fileData.do
//   - 한국철도공사_철도운영정보_역키로정내역(15153841): https://www.data.go.kr/data/15153841/fileData.do
// 두 파일 모두 '역명' 열을 쓴다. 인코딩은 UTF-8(BOM 포함 가능)과 CP949를 받는다.
//
// 이 목록은 발화에서 역 이름을 찾는 데만 쓴다. 실제 역 여부는 앱이 코레일톡 검색 결과와 대조한다.

import { readFileSync, writeFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const DEFAULT_OUT = join(
  dirname(fileURLToPath(import.meta.url)),
  '..', 'android', 'app', 'src', 'main', 'resources', 'com', 'barohelp', 'app', 'ai', 'korail-stations.txt',
);

/** 분기·조차장·화물·기지·신호처럼 승객이 타지 않는 운영 표기. */
const OPERATION_ONLY = /(분기|경부분|경원분|경인분|신호|조차장|송장|기지|화물)$/;

/** 화물 전용 항만 이름. '포항'·'장항'·'석항'처럼 '항'으로 끝나는 여객역은 남긴다. */
const PORTS = new Set(['광양항', '군산항', '묵호항', '부산신항', '신광양항', '울산신항', '울산항', '영일만항', '신포항']);

/** 역 이름이지만 일상 낱말과 같아 발화에서 역으로 잘못 잡히는 이름. */
const COMMON_WORDS = new Set(['다시', '대신', '동안', '통해', '금지', '평화', '청소', '장사', '효자', '중앙', '일로', '도심', '미로', '음성']);

function decode(path) {
  const bytes = readFileSync(path);
  try {
    return new TextDecoder('utf-8', { fatal: true }).decode(bytes).replace(/^﻿/, '');
  } catch {
    return new TextDecoder('euc-kr').decode(bytes);
  }
}

/** 따옴표 없는 단순 CSV에서 '역명' 열을 읽는다. 따옴표가 있으면 형식이 바뀐 것이므로 멈춘다. */
function stationColumn(path) {
  const text = decode(path);
  if (text.includes('"')) throw new Error(`${path}: 따옴표가 있는 CSV는 지원하지 않는다(원본 형식 확인 필요)`);
  const [header, ...rows] = text.split(/\r?\n/).filter((line) => line.trim() !== '');
  const index = header.split(',').indexOf('역명');
  if (index < 0) throw new Error(`${path}: '역명' 열이 없다`);
  return rows.map((row) => row.split(',')[index].trim());
}

export function stationNames(...columns) {
  const names = new Set();
  for (const raw of columns.flat()) {
    const name = raw.endsWith('역') && raw.length > 2 ? raw.slice(0, -1) : raw;
    if (name && !OPERATION_ONLY.test(name) && !PORTS.has(name) && !COMMON_WORDS.has(name)) names.add(name);
  }
  return [...names].sort();
}

function main([locationCsv, distanceCsv, out = DEFAULT_OUT]) {
  if (!locationCsv || !distanceCsv) {
    console.error('사용법: node tools/korail-stations.mjs <역 위치 정보 CSV> <역키로정내역 CSV> [출력 경로]');
    process.exit(2);
  }
  const names = stationNames(stationColumn(locationCsv), stationColumn(distanceCsv));
  const header = [
    '# 코레일 역 이름 목록. tools/korail-stations.mjs로 만든 파일이므로 직접 고치지 않는다.',
    '# 출처: 공공데이터포털 한국철도공사_역 위치 정보(15127532), 한국철도공사_철도운영정보_역키로정내역(15153841). 이용허락범위 제한 없음.',
    `# 역 ${names.length}개. 발화에서 역 이름을 찾는 데만 쓰며 실제 역 대조를 대신하지 않는다.`,
  ];
  writeFileSync(out, [...header, ...names, ''].join('\n'), 'utf8');
  console.log(`${out}: 역 ${names.length}개`);
}

if (process.argv[1] && fileURLToPath(import.meta.url) === process.argv[1]) main(process.argv.slice(2));

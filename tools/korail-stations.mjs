#!/usr/bin/env node
// 국토교통부 TAGO 열차정보 API로 AI 역 이름 확인(checkStations)에 쓰는 역 이름 목록 파일을 만든다.
//
// 사용법:
//   node tools/korail-stations.mjs [출력 경로]
//
// 인증키: 공공데이터포털에서 '국토교통부_(TAGO)_열차정보'(15098552)를 활용신청해 받은 일반 인증키.
//   환경 변수 TAGO_SERVICE_KEY, 없으면 TAGO_SERVICE_KEY_FILE(기본 ~/.config/baro-help/tago-key.txt)에서 읽는다.
//   키는 목록을 만들 때만 쓰며 저장소·앱·출력에 넣지 않는다.
// 데이터: 시·도별 기차역 목록(KTX·일반열차 정차역). 이용허락범위 제한 없음.
//
// 이 목록은 발화에서 역 이름을 찾는 데만 쓴다. 실제 역 여부는 앱이 코레일톡 검색 결과와 대조한다.

import { readFileSync, writeFileSync } from 'node:fs';
import { homedir } from 'node:os';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const DEFAULT_OUT = join(
  dirname(fileURLToPath(import.meta.url)),
  '..', 'android', 'app', 'src', 'main', 'resources', 'com', 'barohelp', 'app', 'ai', 'korail-stations.txt',
);
const BASE = 'https://apis.data.go.kr/1613000/TrainInfo';

/** 역 이름이지만 일상 낱말과 같아 발화에서 역으로 잘못 잡히는 이름. */
const COMMON_WORDS = new Set(['다시', '대신', '동안', '통해', '금지', '평화', '청소', '장사', '효자', '중앙', '일로', '도심', '미로', '음성']);

/** 영문 표기를 사람이 말하는 한글로 바꾼다('여수EXPO' → '여수엑스포'). */
const SPOKEN = [[/EXPO/g, '엑스포']];

function serviceKey() {
  const fromEnv = process.env.TAGO_SERVICE_KEY?.trim();
  if (fromEnv) return fromEnv;
  const path = process.env.TAGO_SERVICE_KEY_FILE ?? join(homedir(), '.config', 'baro-help', 'tago-key.txt');
  return readFileSync(path, 'utf8').trim();
}

async function items(key, operation, query = '') {
  const url = `${BASE}/${operation}?serviceKey=${encodeURIComponent(key)}&_type=json&numOfRows=1000&pageNo=1${query}`;
  const res = await fetch(url);
  let body;
  try {
    body = JSON.parse(await res.text());
  } catch {
    throw new Error(`${operation}: HTTP ${res.status}, JSON이 아닌 응답`);
  }
  const header = body.response?.header;
  if (header?.resultCode !== '00') {
    const reason = header?.resultMsg ?? body.OpenAPI_ServiceResponse?.cmmMsgHeader?.errMsg ?? '알 수 없음';
    throw new Error(`${operation}: HTTP ${res.status}, ${reason}`);
  }
  const raw = body.response.body.items?.item ?? [];
  const list = Array.isArray(raw) ? raw : [raw];
  const total = Number(body.response.body.totalCount);
  if (Number.isFinite(total) && list.length !== total) throw new Error(`${operation}${query}: 한 쪽에 다 받지 못했다`);
  return list;
}

export function stationNames(rawNames) {
  const names = new Set();
  for (const raw of rawNames) {
    const name = SPOKEN.reduce((n, [from, to]) => n.replace(from, to), raw.trim());
    if (name && !COMMON_WORDS.has(name)) names.add(name);
  }
  return [...names].sort();
}

async function main([out = DEFAULT_OUT]) {
  const key = serviceKey();
  const cities = await items(key, 'GetCtyCodeList');
  const raw = [];
  for (const city of cities) {
    for (const station of await items(key, 'GetCtyAcctoTrainSttnList', `&cityCode=${city.citycode}`)) raw.push(station.nodename);
  }
  const names = stationNames(raw);
  const header = [
    '# 코레일 역 이름 목록. tools/korail-stations.mjs로 만든 파일이므로 직접 고치지 않는다.',
    '# 출처: 공공데이터포털 국토교통부_(TAGO)_열차정보(15098552) 시·도별 기차역 목록. 이용허락범위 제한 없음.',
    `# 역 ${names.length}개. 발화에서 역 이름을 찾는 데만 쓰며 실제 역 대조를 대신하지 않는다.`,
  ];
  writeFileSync(out, [...header, ...names, ''].join('\n'), 'utf8');
  console.log(`${out}: 시·도 ${cities.length}곳, 역 ${names.length}개`);
}

if (process.argv[1] && fileURLToPath(import.meta.url) === process.argv[1]) {
  main(process.argv.slice(2)).catch((e) => {
    console.error(e.message);
    process.exitCode = 1;
  });
}

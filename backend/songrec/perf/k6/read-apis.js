// noraemoa 조회 API 부하 테스트 (측정 조건은 docs/perf/results.md)
//
// 대상(API 환경변수로 선택)
//   yesterday : GET /daily-tracks/yesterday   (개선 ① N+1 + 인덱스)
//   popular   : GET /playlists/popular        (개선 ② Redis 캐시)
//
// 실행 (backend/songrec 에서, cmd)
//   set K6_PASSWORD=로그인할계정의비밀번호
//   k6 run -e API=yesterday -e OUT=..\..\docs\perf\raw\결과파일.json perf\k6\read-apis.js
//
// 결정 사항 (docs/interview/design-decisions.md 2026-11-28)
//   T1 계정 하나의 토큰을 모든 VU가 공유 (두 API 결과는 요청한 사용자와 무관)
//   P2 인기 목록은 80% 0페이지, 20% 1~9페이지
//   S0 요청 사이 쉬지 않음 (최대 처리량 측정)
//   단계: 워밍업 1분 → VU 50 / 100 / 200 각 3분 (워밍업은 결과에서 제외)

import http from 'k6/http';
import { check } from 'k6';

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080';
const API = __ENV.API;
const EMAIL = __ENV.K6_EMAIL || 'qqq@qqq.com';
const PASSWORD = __ENV.K6_PASSWORD;            // 스크립트·저장소에 비밀번호를 적지 않는다
const OUT = __ENV.OUT;                          // 요약 JSON 저장 경로 (docs/perf/raw/)

const WARMUP = __ENV.WARMUP || '1m';
const WARMUP_VUS = Number(__ENV.WARMUP_VUS || 10);
const STAGE = __ENV.STAGE || '3m';              // 시험 실행 때는 -e STAGE=30s 처럼 줄일 수 있다
const EXPECTED_YESTERDAY_ROWS = 3000;           // 더미 데이터 기준일 건수 (shift-dates.sql 로 어제에 맞춘다)

if (API !== 'yesterday' && API !== 'popular') {
  throw new Error('API 환경변수는 yesterday 또는 popular 이어야 합니다. 예) -e API=yesterday');
}
if (!PASSWORD) {
  throw new Error('K6_PASSWORD 환경변수가 없습니다. cmd: set K6_PASSWORD=비밀번호');
}

// 단계마다 별도 시나리오로 나눠서, 결과를 단계별로 따로 집계한다.
// 다음 단계는 앞 단계가 끝나고(gracefulStop 포함) 시작하도록 같은 길이의 간격을 둔다.
function toSeconds(d) {
  const m = /^(\d+)(s|m)$/.exec(d);
  if (!m) throw new Error(`기간 형식 오류: ${d} (예: 30s, 3m)`);
  return Number(m[1]) * (m[2] === 'm' ? 60 : 1);
}
// G1(2026-11-29): 10초였을 때 단계 끝에 진행 중이던 느린 요청이 끊겨 통계에서 빠졌다(생존자 편향).
// k6 요청 기본 타임아웃(60초)만큼 기다려, 모든 요청이 "응답 시간 기록" 또는 "에러" 중 하나로 집계되게 한다.
const GAP = 60;
const stages = [
  { name: 'warmup', vus: WARMUP_VUS, duration: WARMUP },
  { name: 'vu50', vus: 50, duration: STAGE },
  { name: 'vu100', vus: 100, duration: STAGE },
  { name: 'vu200', vus: 200, duration: STAGE },
];
const scenarios = {};
let start = 0;
for (const s of stages) {
  scenarios[s.name] = {
    executor: 'constant-vus',
    vus: s.vus,
    duration: s.duration,
    startTime: `${start}s`,
    gracefulStop: `${GAP}s`,
  };
  start += toSeconds(s.duration) + GAP;
}

// 단계별 지표를 요약에 나오게 하려면 태그별 threshold 가 필요하다 (항상 통과하는 조건을 건다)
const thresholds = {};
for (const s of stages.slice(1)) {
  thresholds[`http_req_duration{scenario:${s.name}}`] = ['max>=0'];
  thresholds[`http_req_failed{scenario:${s.name}}`] = ['rate>=0'];
  thresholds[`http_reqs{scenario:${s.name}}`] = ['count>=0'];
}

export const options = {
  scenarios,
  thresholds,
  // 어제의 한 곡은 응답이 수백 KB라, 본문을 저장하면 k6 자체가 CPU를 많이 써서 측정이 흔들린다
  discardResponseBodies: true,
  summaryTrendStats: ['avg', 'min', 'med', 'p(95)', 'p(99)', 'max'],
};

export function setup() {
  const login = http.post(
    `${BASE_URL}/auth/login`,
    JSON.stringify({ email: EMAIL, password: PASSWORD }),
    { headers: { 'Content-Type': 'application/json' }, responseType: 'text' },
  );
  if (login.status !== 200 && login.status !== 201) {
    throw new Error(`로그인 실패: status=${login.status}`);
  }
  const token = login.json('accessToken');
  if (!token) throw new Error('응답에 accessToken 이 없습니다');
  const headers = { Authorization: `Bearer ${token}` };

  // 측정 조건 확인: 시작 전에 한 번만 본문을 받아 본다
  if (API === 'yesterday') {
    const res = http.get(`${BASE_URL}/daily-tracks/yesterday`, { headers, responseType: 'text' });
    const rows = res.status === 200 ? res.json().length : -1;
    if (rows !== EXPECTED_YESTERDAY_ROWS) {
      throw new Error(`어제 건수가 ${rows}건입니다(기대 ${EXPECTED_YESTERDAY_ROWS}). shift-dates.sql 을 실행했는지 확인하세요`);
    }
    console.log(`조건 확인: 어제 ${rows}건, 응답 크기 ${res.body.length} bytes`);
  } else {
    const res = http.get(`${BASE_URL}/playlists/popular?page=0&size=10`, { headers, responseType: 'text' });
    const rows = res.status === 200 ? res.json().length : -1;
    if (rows !== 10) throw new Error(`인기 목록 0페이지가 ${rows}건입니다(기대 10)`);
    console.log(`조건 확인: 인기 목록 0페이지 ${rows}건`);
  }
  return { headers };
}

export default function (data) {
  let res;
  if (API === 'yesterday') {
    res = http.get(`${BASE_URL}/daily-tracks/yesterday`, { headers: data.headers, tags: { name: 'yesterday' } });
  } else {
    // P2: 80% 0페이지, 20% 1~9페이지
    const page = Math.random() < 0.8 ? 0 : 1 + Math.floor(Math.random() * 9);
    res = http.get(`${BASE_URL}/playlists/popular?page=${page}&size=10`, {
      headers: data.headers,
      tags: { name: 'popular' }, // 페이지마다 URL이 달라도 지표를 하나로 묶는다
    });
  }
  check(res, { 'status 200': (r) => r.status === 200 });
}

// 단계별 p50/p95/p99, 처리량, 에러율을 표로 출력하고, 원본 요약은 JSON 으로 저장한다
export function handleSummary(data) {
  const m = data.metrics;
  const fmt = (v) => (v === undefined ? '-' : v.toFixed(1));
  const lines = [
    `API=${API}  BASE_URL=${BASE_URL}  STAGE=${STAGE}  WARMUP=${WARMUP}(${WARMUP_VUS} VUs)`,
    'stage   reqs     req/s    p50(ms)  p95(ms)  p99(ms)  max(ms)  error%',
  ];
  for (const s of stages.slice(1)) {
    const d = m[`http_req_duration{scenario:${s.name}}`]?.values || {};
    const r = m[`http_reqs{scenario:${s.name}}`]?.values || {};
    const f = m[`http_req_failed{scenario:${s.name}}`]?.values || {};
    const secs = toSeconds(s.duration);
    lines.push(
      [s.name.padEnd(7), String(r.count ?? '-').padEnd(8), fmt(r.count / secs).padEnd(8),
        fmt(d.med).padEnd(8), fmt(d['p(95)']).padEnd(8), fmt(d['p(99)']).padEnd(8), fmt(d.max).padEnd(8),
        fmt(f.rate === undefined ? undefined : f.rate * 100)].join(' '),
    );
  }
  const text = lines.join('\n') + '\n';
  const out = { stdout: text };
  if (OUT) out[OUT] = JSON.stringify(data, null, 2);
  return out;
}

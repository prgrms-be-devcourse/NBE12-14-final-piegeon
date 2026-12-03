import http from 'k6/http';
import sse from 'k6/x/sse';
import exec from 'k6/execution';
import { check, sleep } from 'k6';
import { SharedArray } from 'k6/data';
import { Trend, Rate, Counter } from 'k6/metrics';
import { setTimeout } from 'k6/timers';
import papaparse from 'https://jslib.k6.io/papaparse/5.1.1/index.js';

const BASE = __ENV.BASE_URL || 'http://localhost:8080';
const JSON_HEADERS = { 'Content-Type': 'application/json' };

// ── 부하 모양: PROFILE=smoke|average|peak|stress|spike|soak ──────────────
// 사용자 수만 적으면 방 멤버(90%, 4명 단위)와 잠깐 들르는 사용자(10%)로 나뉜다.
// 내려갔다가 다시 올라가는 모양은 넣지 않는다. 다시 올라갈 때 새 VU가 이미 찬 자리를 받을 수 있다
const PROFILES = {
  smoke: [{ duration: '10s', users: 5 }, { duration: '2m', users: 5 }, { duration: '10s', users: 0 }],
  average: [{ duration: '1m', users: 100 }, { duration: '10m', users: 100 }, { duration: '1m', users: 0 }],
  peak: [{ duration: '3m', users: 300 }, { duration: '10m', users: 300 }, { duration: '1m', users: 0 }],
  stress: [150, 300, 450, 600, 750, 900]
    .flatMap((n) => [{ duration: '30s', users: n }, { duration: '3m', users: n }])
    .concat([{ duration: '1m', users: 0 }]),
  spike: [
    { duration: '1m', users: 100 }, { duration: '1m', users: 100 },
    { duration: '10s', users: 450 }, { duration: '2m', users: 450 },
    { duration: '10s', users: 100 }, { duration: '1m', users: 100 }, { duration: '30s', users: 0 },
  ],
  soak: [{ duration: '1m', users: 100 }, { duration: '2h', users: 100 }, { duration: '1m', users: 0 }],
};
const PROFILE = PROFILES[__ENV.PROFILE || 'peak'];

const memberCount = (n) => Math.floor((n * 0.9) / 4) * 4;
const editorCount = (n) => memberCount(n) / 2;
const visitorCount = (n) => Math.round(n * 0.1);
const EDIT_INTERVAL_S = 3;   // 편집자 1명이 평균 3초에 1건 = 접속자 300명당 약 45 RPS

const PEAK = Math.max(...PROFILE.map((p) => p.users));
const MEMBERS = memberCount(PEAK);
function stages(count) {
  return PROFILE.map((p) => ({ duration: p.duration, target: count(p.users) }));
}

// ── 투표 마감 몰림(7번) ─────────────────────────────────
const VOTE_ROUNDS = Number(__ENV.VOTE_ROUNDS || 0);
const VOTE_FIRST_AT_S = Number(__ENV.VOTE_FIRST_AT_S || 300);   // 첫 마감: 시작 5분 뒤
const VOTE_GAP_S = 180;                                         // 3분 간격 (5·8·11분)
const VOTE_WINDOW_S = 10;                                       // 마감 직전 10초 안에 몰아서 투표

// ── 데이터 ───────────────────────────────────────────────
// members.csv: email,password,roomId,seat,dayIndex,agenda0,agenda1,agenda2 — 방 순서대로 4줄씩
//   seat 0·1 관람자, 2·3 편집자. dayIndex는 편집자가 맡은 날(1부터 시작)
// visitors.csv: email,password,roomId
function readCsv(path) {
  return papaparse.parse(open(path), { header: true, skipEmptyLines: true }).data;
}
const MEMBER_ROWS = new SharedArray('members', () => readCsv('./members.csv').slice(0, MEMBERS));
const EDITOR_ROWS = new SharedArray('editors', () =>
  readCsv('./members.csv').slice(0, MEMBERS).filter((u) => Number(u.seat) >= 2));
const VISITOR_ROWS = new SharedArray('visitors', () => readCsv('./visitors.csv'));

// ── 메트릭 ─────────────────────────────────────────────
const propagation = new Trend('sse_propagation_ms', true);
const connectTime = new Trend('sse_connect_time', true);
const connectOk = new Rate('sse_connect_success');
const conflicts = new Counter('schedule_conflicts');
const resyncs = new Counter('sse_resync_required');
const loopErrors = new Counter('loop_errors');

const voteScenario = VOTE_ROUNDS > 0 ? {
  voters: {
    executor: 'per-vu-iterations', exec: 'voter',
    vus: MEMBERS, iterations: VOTE_ROUNDS,
    maxDuration: `${VOTE_FIRST_AT_S + VOTE_ROUNDS * VOTE_GAP_S + 60}s`,
  },
} : {};

export const options = {
  // 세션 쿠키를 반복마다 비우지 않는다. 비우면 두 번째 반복부터 401
  noCookiesReset: true,
  scenarios: {
    members: { executor: 'ramping-vus', exec: 'member', startVUs: 0, stages: stages(memberCount) },
    editors: { executor: 'ramping-vus', exec: 'editor', startVUs: 0, stages: stages(editorCount) },
    visitors: { executor: 'ramping-vus', exec: 'visitor', startVUs: 0, stages: stages(visitorCount) },
    ...voteScenario,
  },
  thresholds: {
    'http_req_duration{name:GET /api/rooms/{id}/schedule}': ['p(95)<300'],
    'http_req_duration{type:write}': ['p(95)<500', 'p(99)<1000'],
    'http_req_duration{type:vote}': ['p(95)<500'],
    'http_req_duration{type:refetch}': ['p(95)<500'],
    http_req_failed: ['rate<0.01'],
    sse_connect_success: ['rate>0.99'],
    sse_connect_time: ['p(95)<1000'],
    'sse_propagation_ms{entity:SCHEDULE_ITEM}': ['p(95)<1000'],
    // 투표 전파 지연은 재지 않는다. vote.updated에는 createdAt이 없다
  },
};

// 409(다른 멤버가 먼저 고침)는 예상된 충돌이라 실패로 세지 않는다
const WRITE_OK = http.expectedStatuses({ min: 200, max: 299 }, 409);

function login(u) {
  const res = http.post(`${BASE}/api/auth/login`,
    JSON.stringify({ email: u.email, password: u.password }),
    { headers: JSON_HEADERS, tags: { name: 'POST /api/auth/login' } });
  check(res, { 'login 200': (r) => r.status === 200 });
}

// ── 자리 배정 ──────────────────────────────────────────
// VU 번호는 여러 시나리오에 섞여 배정되므로 쓰지 않는다. 시나리오 안의 반복 번호는 겹치지 않는다.
// VU는 첫 반복에서 받은 번호를 자리로 쓰고, forever()로 그 반복 안에서 끝까지 돈다.
// members.csv가 방 순서이므로 자리 0~3은 첫 방, 4~7은 둘째 방이 된다
let me = null;
function seat(rows) {
  if (!me) {
    me = rows[exec.scenario.iterationInTest % rows.length];
    login(me);   // VU마다 한 번만 로그인한다 (BCrypt가 CPU를 많이 쓴다)
  }
  return me;
}
function forever(fn) {
  for (;;) {
    try { fn(); } catch (err) { loopErrors.add(1); sleep(1); }   // 예외로 반복이 끝나면 자리가 바뀜다
  }
}

// ── 조회·재조회 ──────────────────────────────────────
// 일정 화면이 띄워 둔 데이터. 경로는 frontend/src/lib/api.ts 기준. topic은 frontend/src/lib/hooks.ts의 topics
const API = {
  room: ['GET /api/rooms/{id}', (r) => `/api/rooms/${r}`],
  agendas: ['GET /api/rooms/{id}/agendas', (r) => `/api/rooms/${r}/agendas`],
  schedule: ['GET /api/rooms/{id}/schedule', (r) => `/api/rooms/${r}/schedule`],
  places: ['GET /api/rooms/{id}/place-candidates', (r) => `/api/rooms/${r}/place-candidates`],
};
const ALL = ['room', 'agendas', 'schedule', 'places'];

// REFETCH_MODE=legacy|optimized. 프론트의 재조회 방식을 고치기 전과 후를 같은 조건으로 비교한다
//   legacy: 어떤 소식이 와도 5건을 다시 부른다. 방 틀과 일정 화면이 안건 목록을 따로 불러 2번이다
//   optimized: 소식 종류별로 바뀐 데이터만 부르고, 같은 순간의 같은 요청은 하나로 합치고, 0.5초 안에 몰린 소식은 묶는다
const REFETCH_MODE = __ENV.REFETCH_MODE || 'optimized';
const REFRESH_WINDOW_MS = 500;

// 소식 → 다시 부를 데이터 (optimized). 일정 화면에 없는 활동 기록은 뺐다
function topicsFor(eventName, entityType) {
  if (eventName === 'vote.updated') return ['agendas'];
  if (eventName === 'resync.required') return ALL;
  if (entityType === 'SCHEDULE_ITEM') return ['schedule'];
  if (entityType === 'PLACE_CANDIDATE') return ['places', 'schedule'];
  if (entityType === 'AGENDA') return ALL;
  return [];
}

function fetchTopics(roomId, names, legacy) {
  const list = names.map((n) => API[n]);
  if (legacy) list.splice(1, 0, ['GET /api/rooms/{id}/agendas#2', API.agendas[1]]);
  // 브라우저처럼 동시에 보낸다
  http.batch(list.map(([name, path]) => ({
    method: 'GET', url: BASE + path(roomId),
    params: { tags: { name, type: 'refetch' } },
  })));
}

// 프론트의 requestRefresh처럼 첫 소식은 바로 부르고, 0.5초 안에 온 소식은 모아 둔다.
// sse.open 안에서는 타이머가 안 불릴 수 있어서(Smoke) 모아 둔 것은 간격이 지난 뒤 오는 다음 소식 때 같이 부른다.
// 그래서 몰림이 끝날 때 남은 한 번은 빠질 수 있다 (브라우저보다 멤버당 몰림 1번에 최대 1번 적다)
let lastRefetchAt = 0;
let pendingTopics = null;
function refetch(roomId, eventName, entityType) {
  if (REFETCH_MODE === 'legacy') return fetchTopics(roomId, ALL, true);
  const wanted = eventName ? topicsFor(eventName, entityType) : ALL;
  if (wanted.length === 0) return;
  pendingTopics = new Set([...(pendingTopics || []), ...wanted]);
  if (Date.now() - lastRefetchAt < REFRESH_WINDOW_MS) return;
  const names = ALL.filter((n) => pendingTopics.has(n));
  pendingTopics = null;
  lastRefetchAt = Date.now();
  fetchTopics(roomId, names, false);
}
// legacy에서 다시 부르는 activity 종류. 투표는 activity가 아니라 vote.updated로 온다
const REFETCH_ON = ['SCHEDULE_ITEM', 'AGENDA'];

function getSchedule(roomId) {
  const res = http.get(`${BASE}/api/rooms/${roomId}/schedule`,
    { tags: { name: 'GET /api/rooms/{id}/schedule' } });
  check(res, { 'schedule 200': (r) => r.status === 200 });
  return res.json('data.days');
}

// k6와 서버가 같은 PC라 시계가 같다. createdAt은 오프셋 없는 한국 시각이다
function kstMillis(localDateTime) {
  return Date.parse(`${localDateTime.slice(0, 23)}+09:00`);
}

// ── SSE ────────────────────────────────────────────────
let lastEventId = null;
function watch(u) {
  const started = Date.now();
  let connected = false;
  const headers = lastEventId ? { 'Last-Event-ID': lastEventId } : {};
  const res = sse.open(`${BASE}/api/rooms/${u.roomId}/events`,
    { headers, tags: { name: 'GET /api/rooms/{id}/events' } },
    (client) => {
      // Smoke에서 확인: sse.open이 VU를 붙잡아 이 타이머가 안 불릴 수 있다.
      // 안 불리면 연결은 서버의 30분 타임아웃까지 유지되고, 재연결은 6번 Soak에서만 본다
      setTimeout(() => client.close(), 60 * 1000);
      client.on('event', (e) => {
        if (e.id) lastEventId = e.id;
        if (e.name === 'connected' && !connected) {
          connected = true;
          connectOk.add(true);   // 연결이 안 닫혀도 성공이 남게 여기서 기록한다
          connectTime.add(Date.now() - started);
        }
        if (e.name === 'resync.required') {
          resyncs.add(1);
          refetch(u.roomId, e.name);
        }
        if (e.name === 'vote.updated') refetch(u.roomId, e.name);
        if (e.name === 'activity') {
          const log = JSON.parse(e.data);
          propagation.add(Date.now() - kstMillis(log.createdAt), { entity: log.entityType });
          // Smoke에서 확인: 핸들러 안에서 http 호출이 되는지
          if (REFETCH_MODE !== 'legacy' || REFETCH_ON.includes(log.entityType)) refetch(u.roomId, e.name, log.entityType);
        }
      });
    });
  // 성공은 핸들러에서 기록했다. connected를 못 받고 끝난 연결만 실패로 기록한다
  if (!connected) {
    connectOk.add(false);
    sleep(1);   // 바로 다시 붙으면 서버가 아플 때 k6가 쉬지 않고 두드린다
  }
  check(res, { 'events 200': (r) => r && r.status === 200 });
}

// ── 시나리오 함수 ───────────────────────────────────────
// 방 멤버(관람자·편집자 화면): 화면을 열고 구독을 유지한다. 다시 연결할 때는 놓친 이벤트부터 받는다
export function member() {
  const u = seat(MEMBER_ROWS);
  refetch(u.roomId);   // 화면을 처음 열 때도 같은 API를 부른다
  forever(() => watch(u));
}

function randomTime() {
  const h = String(9 + Math.floor(Math.random() * 12)).padStart(2, '0');
  return `${h}:${Math.random() < 0.5 ? '00' : '30'}`;
}

function editOnce(u) {
  for (let attempt = 0; attempt < 2; attempt++) {
    const day = getSchedule(u.roomId).find((d) => d.dayIndex === Number(u.dayIndex));
    if (!day || day.items.length === 0) return;
    const item = day.items[Math.floor(Math.random() * day.items.length)];
    const res = http.patch(`${BASE}/api/rooms/${u.roomId}/schedule-items/${item.itemId}`,
      JSON.stringify({ startTime: randomTime(), memo: `load-${__VU}-${__ITER}`, dayVersion: day.version }),
      { headers: JSON_HEADERS, responseCallback: WRITE_OK,
        tags: { name: 'PATCH /api/rooms/{id}/schedule-items/{id}', type: 'write' } });
    if (res.status !== 409) {
      check(res, { 'update 200': (r) => r.status === 200 });
      return;
    }
    conflicts.add(1);   // 다른 멤버가 먼저 고쳤다. 보드를 다시 읽고 한 번만 다시 보낸다
  }
}

// 편집자의 수정 요청. 구독은 member 시나리오의 같은 계정(seat 2·3)이 따로 연다.
// EDITOR_ROWS도 방 순서라, 수정은 구독자가 있는 방에만 들어간다
export function editor() {
  const u = seat(EDITOR_ROWS);
  forever(() => {
    const started = Date.now();
    editOnce(u);
    const waitS = EDIT_INTERVAL_S * (0.5 + Math.random()) - (Date.now() - started) / 1000;
    sleep(Math.max(0, waitS));
  });
}

// 잠깐 들르는 사용자: 세션을 유지한 채 방과 일정을 보고 나간다. SSE는 열지 않는다
export function visitor() {
  const u = seat(VISITOR_ROWS);
  forever(() => {
    http.get(`${BASE}/api/rooms/${u.roomId}`, { tags: { name: 'GET /api/rooms/{id}' } });
    getSchedule(u.roomId);
    sleep(1 + Math.random() * 2);
  });
}

// 경로와 필드는 AgendaController·VoteRequest 기준
function vote(u, agendaId) {
  const detail = http.get(`${BASE}/api/rooms/${u.roomId}/agendas/${agendaId}`,
    { tags: { name: 'GET /api/rooms/{id}/agendas/{id}' } });
  const choices = detail.json('data.options') || [];
  if (choices.length === 0) return;
  const pick = choices[Math.floor(Math.random() * choices.length)];
  const res = http.put(`${BASE}/api/rooms/${u.roomId}/agendas/${agendaId}/vote`,
    JSON.stringify({ optionId: pick.optionId }),
    { headers: JSON_HEADERS, tags: { name: 'PUT /api/rooms/{id}/agendas/{id}/vote', type: 'vote' } });
  check(res, { 'vote 2xx': (r) => r.status >= 200 && r.status < 300 });
}

// 투표 마감 몰림(7번): 회마다 방 멤버 전원이 마감 직전 10초 안에 투표한다.
// 모든 VU가 0초에 첫 반복을 시작하므로 자리 번호가 0부터 차례로 나뉜다
export function voter() {
  if (!me) sleep(Math.random() * Math.min(60, VOTE_FIRST_AT_S / 2));   // 로그인을 흩뿌려 BCrypt 몰림을 피한다
  const u = seat(MEMBER_ROWS);
  const round = exec.vu.iterationInScenario;
  const burstAt = VOTE_FIRST_AT_S + round * VOTE_GAP_S;
  const elapsedS = (Date.now() - exec.scenario.startTime) / 1000;
  sleep(Math.max(0, burstAt - elapsedS) + Math.random() * VOTE_WINDOW_S);
  vote(u, u[`agenda${round}`]);
}

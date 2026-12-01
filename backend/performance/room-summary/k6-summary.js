import http from 'k6/http';
import { check, fail } from 'k6';
import execution from 'k6/execution';
import { Counter, Trend } from 'k6/metrics';

const summaryDuration = new Trend('summary_duration_ms');
const summaryRequests = new Counter('summary_requests');
const summaryFailures = new Counter('summary_failures');

const base = __ENV.BASE_URL || 'http://localhost:8081';
const roomId = __ENV.ROOM_ID;
const expected = Number(__ENV.EXPECTED_CHANGES);
const password = __ENV.BENCH_PASSWORD || 'RoomSummaryBench-Only-2026!';
if (!roomId || !Number.isFinite(expected)) fail('ROOM_ID and EXPECTED_CHANGES are required');

const rounds = [
  { name: 'warmup', startTime: '0s', duration: '30s' },
  { name: 'run1', startTime: '30s', duration: '2m' },
  { name: 'run2', startTime: '150s', duration: '2m' },
  { name: 'run3', startTime: '270s', duration: '2m' },
];
export const options = {
  scenarios: __ENV.DIAGNOSTIC === '1'
    ? { diagnostic: { executor: 'shared-iterations', vus: 1, iterations: 1 } }
    : __ENV.DIAGNOSTIC === '3'
      ? Object.fromEntries(['run1', 'run2', 'run3'].map((name, index) => [name, {
        executor: 'shared-iterations', vus: 1, iterations: 1, startTime: `${index}s`,
      }]))
      : __ENV.MODE === 'warmup'
        ? { warmup: { executor: 'constant-vus', vus: 30, duration: '30s', gracefulStop: '0s' } }
        : __ENV.MODE === 'measurement'
          ? { measurement: { executor: 'constant-vus', vus: 30, duration: '2m', gracefulStop: '0s' } }
          : Object.fromEntries(rounds.map(({ name, startTime, duration }) => [name, {
            executor: 'constant-vus', vus: 30, startTime, duration, gracefulStop: '0s',
          }])),
};

export function setup() {
  if (__ENV.SESSION_IDS) {
    const sessions = __ENV.SESSION_IDS.split(',');
    if (sessions.length !== 30 || new Set(sessions).size !== 30) {
      fail('SESSION_IDS must contain 30 distinct session IDs');
    }
    return { sessions };
  }

  const sessions = [];
  const sessionIds = new Set();
  const jar = http.cookieJar();
  for (let index = 1; index <= 30; index++) {
    const email = `bench-vu-${String(index).padStart(2, '0')}@local.test`;
    // setup() shares one cookie jar. Clear it so each login creates an independent
    // session instead of rotating the previous account's session ID.
    jar.clear(base);
    const response = http.post(`${base}/api/auth/login`, JSON.stringify({ email, password }), {
      headers: { 'Content-Type': 'application/json' },
    });
    const cookies = response.cookies.SESSION || response.cookies.JSESSIONID;
    if (response.status !== 200 || !cookies?.length) {
      fail(`Could not establish session for ${email}: status=${response.status}`);
    }
    const sessionId = cookies[0].value;
    if (sessionIds.has(sessionId)) fail(`Login reused a session for ${email}`);
    sessionIds.add(sessionId);
    sessions.push(sessionId);
  }
  return { sessions };
}

export default function ({ sessions }) {
  const session = sessions[(__VU - 1) % sessions.length];
  const response = http.get(`${base}/api/rooms/${roomId}/summary`, {
    headers: { Cookie: `SESSION=${session}` },
    tags: { endpoint: 'room_summary' },
  });
  let totalChanges = null;
  try { totalChanges = response.json('data.totalChanges'); } catch (_) { /* failed response */ }
  const successful = check(response, {
    'HTTP 200': (r) => r.status === 200,
    'totalChanges matches fixture': () => totalChanges === expected,
  });
  const round = execution.scenario.name;
  summaryDuration.add(response.timings.duration, { round });
  summaryRequests.add(1, { round });
  if (!successful) summaryFailures.add(1, { round });
}

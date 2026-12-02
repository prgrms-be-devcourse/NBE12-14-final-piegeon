// 여행방 화면을 여러 사람이 둘러보는 부하. 실행 방법은 loadtest/README.md.
//
// setup(): 테스트용 방과 멤버를 API로 만든다. 방마다 MEMBERS명이고, 방장이 만들고 나머지는 초대 코드로 들어온다.
//          모두 서로 다른 설문을 내서 방은 안건 투표 중(SURVEYING, 설문 마감) 상태가 된다.
// 가상 사용자(VU): 멤버 한 명으로 처음 한 번 로그인하고, 방 화면을 열 때 부르는 API를 차례로 부른다.
//
// 장소 검색·장소 등록은 Google Places를 불러 요금이 나가므로 부르지 않는다.
//
// 환경변수 (k6 run -e 이름=값)
//   BASE_URL   기본 http://localhost:8080
//   ROOMS      만들 방 수, 기본 10
//   MEMBERS    방마다 멤버 수, 기본 4
//   VUS        유지할 가상 사용자 수, 기본 30
//   HOLD       유지 시간, 기본 5m
//   RESULTS_DIR 결과 요약을 저장할 폴더, 기본 loadtest/results (Docker로 돌릴 때는 마운트한 /results)
import http from "k6/http";
import { check, fail, sleep } from "k6";

const BASE = __ENV.BASE_URL || "http://localhost:8080";
const ROOMS = Number(__ENV.ROOMS || 10);
const MEMBERS = Number(__ENV.MEMBERS || 4);
const VUS = Number(__ENV.VUS || 30);
const HOLD = __ENV.HOLD || "5m";
const PASSWORD = "Loadtest1!";
const JSON_HEADERS = { "Content-Type": "application/json" };
const RESULTS_DIR = __ENV.RESULTS_DIR || "loadtest/results";

// 결과 요약에 API별로 따로 보여 줄 요청. 아래 name 태그와 같아야 한다
const ENDPOINTS = [
  "GET /api/rooms",
  "GET /api/rooms/{id}",
  "GET /api/rooms/{id}/agendas",
  "GET /api/rooms/{id}/survey/me",
  "GET /api/rooms/{id}/change-logs",
  "GET /api/rooms/{id}/schedule",
  "GET /api/rooms/{id}/place-candidates",
  "POST /api/rooms/{id}/seen",
];

export const options = {
  setupTimeout: "5m",
  // k6는 반복마다 쿠키를 비운다. 그러면 첫 반복에서 받은 세션이 사라져 다음 반복부터 401이 난다
  noCookiesReset: true,
  scenarios: {
    browse: {
      executor: "ramping-vus",
      startVUs: 0,
      stages: [
        { duration: "1m", target: VUS }, // 천천히 늘리고
        { duration: HOLD, target: VUS }, // 유지하고
        { duration: "30s", target: 0 }, // 줄인다
      ],
      gracefulRampDown: "10s",
    },
  },
  thresholds: {
    http_req_failed: ["rate<0.01"],
    // application.yml의 SLO 기준선(0.5초)과 맞춘다. setup 요청은 빼고 본다
    "http_req_duration{scenario:browse}": ["p(95)<500"],
    // 기준 없이 이름만 걸어 두면 k6가 API별 응답 시간을 따로 모은다 (결과 요약에 쓴다)
    ...Object.fromEntries(ENDPOINTS.map((n) => [`http_req_duration{name:${n}}`, []])),
  },
  summaryTrendStats: ["avg", "med", "p(90)", "p(95)", "p(99)", "max"],
};

function post(path, body, name) {
  return http.post(`${BASE}${path}`, body === undefined ? null : JSON.stringify(body), {
    headers: JSON_HEADERS,
    tags: { name },
  });
}

function get(path, name) {
  return http.get(`${BASE}${path}`, { tags: { name } });
}

function login(email) {
  const res = post("/api/auth/login", { email, password: PASSWORD }, "POST /api/auth/login");
  check(res, { "로그인 200": (r) => r.status === 200 });
  return res;
}

// 다른 사람으로 바꾸기 전에 쿠키를 비운다. setup은 쿠키 보관함 하나로 여러 사람을 차례로 쓴다
function switchUser() {
  http.cookieJar().clear(BASE);
}

function must(res, what) {
  if (res.status !== 200 && res.status !== 201) {
    fail(`${what} 실패: ${res.status} ${res.body}`);
  }
  return res.json("data");
}

// 서버는 한국 시각을 오프셋 없이 받는다 (예: 2026-11-27T10:00:00)
function kstNow() {
  return new Date(Date.now() + 9 * 60 * 60 * 1000).toISOString().slice(0, 19);
}

function dateAfter(days) {
  return new Date(Date.now() + 9 * 60 * 60 * 1000 + days * 24 * 60 * 60 * 1000).toISOString().slice(0, 10);
}

// 멤버마다 답을 다르게 낸다. 마지막 멤버가 내면 설문이 마감되고 예산·숙소·이동 강도 안건이 투표 중으로 열린다
const STAYS = ["HOTEL", "PERSONAL", "SOCIAL"];
const PACES = ["RELAXED", "NORMAL", "HURRY"];
function survey(m) {
  return {
    budget: (50 + m * 10) * 10_000,
    stayType: STAYS[m % STAYS.length],
    pace: PACES[m % PACES.length],
    actPrefs: ["FOOD"],
    avoidNote: "없어요",
  };
}

export function setup() {
  // 실행마다 새 계정을 만든다. 이전 실행의 데이터와 섞이지 않게 이메일에 실행 번호를 넣는다
  const run = Date.now().toString(36);
  const users = [];
  for (let r = 0; r < ROOMS; r++) {
    const emails = [];
    for (let m = 0; m < MEMBERS; m++) {
      const email = `lt-${run}-${r}-${m}@loadtest.local`;
      switchUser();
      must(post("/api/auth/signup", { email, name: `부하${r}-${m}`, password: PASSWORD }, "setup"), "가입");
      emails.push(email);
    }

    switchUser();
    must(login(emails[0]), "방장 로그인");
    const room = must(
      post(
        "/api/rooms",
        { name: `부하 테스트 ${r}`, destination: "부산", startDate: dateAfter(30), endDate: dateAfter(32) },
        "setup",
      ),
      "방 만들기",
    );

    // 모두 들어온 뒤에 설문을 낸다. 방장이 혼자일 때 먼저 내면 "전원 제출"이 되어 설문이 바로 마감된다
    for (let m = 1; m < MEMBERS; m++) {
      switchUser();
      must(login(emails[m]), "멤버 로그인");
      must(post(`/api/rooms/invites/${room.inviteCode}/join`, undefined, "setup"), "초대 코드로 들어가기");
    }
    for (let m = 0; m < MEMBERS; m++) {
      switchUser();
      must(login(emails[m]), "설문 낼 멤버 로그인");
      must(post(`/api/rooms/${room.roomId}/survey`, survey(m), "setup"), "설문 내기");
    }
    emails.forEach((email) => users.push({ email, roomId: room.roomId }));
  }
  switchUser();
  return { users };
}

export default function (data) {
  const me = data.users[(__VU - 1) % data.users.length];

  // VU마다 쿠키 보관함이 따로라 처음 한 번만 로그인한다. 로그인 자체의 부하를 재려면 시나리오를 따로 만든다
  if (__ITER === 0) {
    login(me.email);
  }

  const id = me.roomId;
  const rooms = get("/api/rooms", "GET /api/rooms");
  check(rooms, { "방 목록 200": (r) => r.status === 200 });

  // 방 화면을 열 때 프론트가 동시에 부르는 API
  const screen = [
    [`/api/rooms/${id}`, "GET /api/rooms/{id}"],
    [`/api/rooms/${id}/agendas`, "GET /api/rooms/{id}/agendas"],
    [`/api/rooms/${id}/survey/me`, "GET /api/rooms/{id}/survey/me"],
    [`/api/rooms/${id}/change-logs?size=20`, "GET /api/rooms/{id}/change-logs"],
  ];
  const responses = http.batch(screen.map(([path, name]) => ["GET", `${BASE}${path}`, null, { tags: { name } }]));
  responses.forEach((r, i) => check(r, { [`${screen[i][1]} 200`]: (x) => x.status === 200 }));
  sleep(1);

  // 일정·장소 탭으로 넘어간다
  check(get(`/api/rooms/${id}/schedule`, "GET /api/rooms/{id}/schedule"), { "일정 200": (r) => r.status === 200 });
  check(get(`/api/rooms/${id}/place-candidates`, "GET /api/rooms/{id}/place-candidates"), {
    "장소 목록 200": (r) => r.status === 200,
  });

  // 활동 기록을 어디까지 봤는지 남긴다 (쓰기 요청)
  const seen = post(`/api/rooms/${id}/seen`, { seenUntil: kstNow() }, "POST /api/rooms/{id}/seen");
  check(seen, { "seen 2xx": (r) => r.status >= 200 && r.status < 300 });

  // 사람이 화면을 보는 시간
  sleep(2 + Math.random() * 3);
}

// 테스트가 끝나면 결과를 화면에 보여 주고, 같은 내용을 RESULTS_DIR에 텍스트와 JSON으로 남긴다.
// 파일 이름은 한국 시각(예: 20261127-1430)이라 고치기 전후 결과를 나란히 두고 비교할 수 있다
export function handleSummary(data) {
  const stamp = kstNow().replace(/[-:]/g, "").replace("T", "-").slice(0, 13);
  const text = summaryText(data);
  return {
    stdout: text,
    [`${RESULTS_DIR}/${stamp}-browse.txt`]: text,
    [`${RESULTS_DIR}/${stamp}-browse.json`]: JSON.stringify(data, null, 2),
  };
}

function ms(v) {
  return v === undefined ? "-" : `${v.toFixed(1)}ms`;
}

// 한글은 터미널에서 두 칸을 차지해서 padEnd만 쓰면 열이 어긋난다
function padCols(text, width) {
  const used = [...text].reduce((w, c) => w + (/[ᄀ-ᇿ㄰-㆏가-힣]/.test(c) ? 2 : 1), 0);
  return text + " ".repeat(Math.max(0, width - used));
}

function row(label, values) {
  const cols = ["avg", "med", "p(95)", "p(99)", "max"].map((k) => ms(values[k]).padStart(10));
  return `  ${padCols(label, 40)}${cols.join("")}`;
}

function summaryText(data) {
  const m = data.metrics;
  const browse = m["http_req_duration{scenario:browse}"];
  const failed = m.http_req_failed?.values;
  const reqs = m.http_reqs?.values;
  const checks = m.checks?.values;
  const lines = [];

  lines.push(`착착 부하 테스트 (browse) ${kstNow().replace("T", " ")} KST`);
  lines.push(`  설정: 방 ${ROOMS}개 x ${MEMBERS}명, 가상 사용자 ${VUS}명, 유지 ${HOLD}, 대상 ${BASE}`);
  lines.push("");
  lines.push("통과 기준");
  for (const [name, metric] of Object.entries(m)) {
    for (const [expr, result] of Object.entries(metric.thresholds || {})) {
      lines.push(`  ${result.ok ? "통과" : "실패"}  ${name} ${expr}`);
    }
  }
  lines.push("");
  lines.push("전체");
  lines.push(`  요청 ${reqs?.count ?? 0}개, 초당 ${(reqs?.rate ?? 0).toFixed(1)}개 (setup 포함)`);
  lines.push(`  실패율 ${((failed?.rate ?? 0) * 100).toFixed(2)}%, 체크 통과 ${((checks?.rate ?? 0) * 100).toFixed(2)}%`);
  lines.push("");
  lines.push(`${padCols("응답 시간", 42)}${["avg", "med", "p95", "p99", "max"].map((k) => k.padStart(10)).join("")}`);
  if (browse) lines.push(row("시나리오 전체 (setup 제외)", browse.values));
  for (const n of ENDPOINTS) {
    const sub = m[`http_req_duration{name:${n}}`];
    if (sub) lines.push(row(n, sub.values));
  }
  return lines.join("\n") + "\n";
}

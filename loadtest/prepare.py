#!/usr/bin/env python3
"""일정 편집·투표 부하 테스트의 준비 데이터를 만들고 k6가 읽을 CSV를 저장한다. 실행 방법은 loadtest/README.md.

방마다 멤버 4명(seat 0·1 관람자, 2·3 편집자), PLANNING 상태, 확정 장소 7곳, 3일치 일정 21칸, 자유 안건 3개를 만든다.
장소만 SQL로 넣는다. 장소 등록 API는 유료인 Google Places를 부르기 때문이다. 나머지는 모두 API로 만든다.

loadtest/compose.yml 환경 전용이다. 파이썬 표준 라이브러리만 쓴다.
"""

import argparse
import csv
import datetime
import http.cookiejar
import json
import subprocess
import sys
import time
import urllib.error
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

HERE = Path(__file__).resolve().parent
OUT_DIR = HERE / "k6"
PASSWORD = "Loadtest1!"
MEMBERS = 4
DAYS = 3
ITEMS_PER_DAY = 7
AGENDAS = 3
MAX_VISITORS = 100
KST = datetime.timezone(datetime.timedelta(hours=9))


class Client:
    """한 사람의 세션. 쿠키를 따로 들고 다닌다."""

    def __init__(self, base):
        self.base = base
        self.opener = urllib.request.build_opener(
            urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar())
        )

    def call(self, method, path, body=None):
        request = urllib.request.Request(
            self.base + path,
            data=None if body is None else json.dumps(body).encode(),
            headers={"Content-Type": "application/json"},
            method=method,
        )
        try:
            with self.opener.open(request, timeout=30) as response:
                return json.load(response).get("data")
        except urllib.error.HTTPError as e:
            detail = e.read().decode(errors="replace")
            raise RuntimeError(f"{method} {path} 실패: {e.code} {detail}") from None


def signup(base, email, name):
    client = Client(base)
    client.call("POST", "/api/auth/signup", {"email": email, "name": name, "password": PASSWORD})
    client.call("POST", "/api/auth/login", {"email": email, "password": PASSWORD})
    return client


def mysql(sql):
    result = subprocess.run(
        ["docker", "compose", "-f", str(HERE / "compose.yml"), "exec", "-T", "-e", "MYSQL_PWD=chakchak",
         "mysql", "mysql", "-uchakchak", "--default-character-set=utf8mb4", "-N", "-B", "chakchak"],
        input=sql, capture_output=True, text=True, encoding="utf-8",
    )
    if result.returncode != 0:
        raise RuntimeError(f"SQL 실패: {result.stderr.strip()}")
    return [line.split("\t") for line in result.stdout.splitlines()]


def create_room(base, run, r):
    """멤버 4명이 모두 같은 설문 답을 낸다. 선지가 하나씩이라 투표 없이 바로 PLANNING이 된다."""
    emails = [f"lt-{run}-{r}-{seat}@loadtest.local" for seat in range(MEMBERS)]
    clients = [signup(base, email, f"부하{r}-{seat}") for seat, email in enumerate(emails)]

    start = datetime.datetime.now(KST).date() + datetime.timedelta(days=30)
    room = clients[0].call("POST", "/api/rooms", {
        "name": f"편집 부하 {r}",
        "destination": "부산",
        "startDate": start.isoformat(),
        "endDate": (start + datetime.timedelta(days=DAYS - 1)).isoformat(),
    })
    # 모두 들어온 뒤에 설문을 낸다. 방장 혼자일 때 내면 "전원 제출"이 되어 바로 마감된다
    for client in clients[1:]:
        client.call("POST", f"/api/rooms/invites/{room['inviteCode']}/join")
    for client in clients:
        client.call("POST", f"/api/rooms/{room['roomId']}/survey",
                    {"budget": 500_000, "stayType": "HOTEL", "pace": "NORMAL",
                     "actPrefs": ["FOOD"], "avoidNote": "없어요"})
    return {"id": room["roomId"], "invite": room["inviteCode"], "emails": emails, "owner": clients[0]}


def insert_places(rooms):
    """방마다 확정된 장소를 넣고 {roomId: [placeId]}를 돌려준다."""
    now = "DATE_ADD(UTC_TIMESTAMP(6), INTERVAL 9 HOUR)"  # 서버는 한국 시각을 저장한다
    statements = []
    for room in rooms:
        for n in range(ITEMS_PER_DAY):
            statements.append(
                "INSERT INTO place_candidate (plan_room_id, google_place_id, name, place_type, address,"
                " suggested_by, confirmed_at, created_at, modified_at) "
                f"SELECT {room['id']}, 'loadtest-{n}', '부하 장소 {n}', 'restaurant', '부산', MIN(id),"
                f" {now}, {now}, {now} FROM plan_room_member WHERE plan_room_id = {room['id']};"
            )
    mysql("\n".join(statements))

    ids = ",".join(str(room["id"]) for room in rooms)
    places = {}
    for room_id, place_id in mysql(
            f"SELECT plan_room_id, id FROM place_candidate WHERE plan_room_id IN ({ids}) ORDER BY id;"):
        places.setdefault(int(room_id), []).append(int(place_id))
    return places


def fill_room(room, place_ids):
    """일정 블록과 투표용 자유 안건을 만든다. PLANNING에서는 자유 안건만 투표할 수 있다."""
    owner, room_id = room["owner"], room["id"]
    board = owner.call("GET", f"/api/rooms/{room_id}/schedule")
    if board["roomStatus"] != "PLANNING":
        raise RuntimeError(f"방 {room_id}이 PLANNING이 아닙니다: {board['roomStatus']}")

    for day in board["days"]:
        version, after = day["version"], None
        for n, place_id in enumerate(place_ids):
            added = owner.call("POST", f"/api/rooms/{room_id}/schedule-days/{day['scheduleDayId']}/items",
                               {"placeId": place_id, "afterItemId": after, "startTime": f"{9 + n:02d}:00",
                                "memo": "부하 테스트", "dayVersion": version})
            version, after = added["day"]["version"], added["itemId"]

    room["agendas"] = [
        owner.call("POST", f"/api/rooms/{room_id}/agendas",
                   {"title": f"부하 투표 {n + 1}", "options": ["가", "나", "다"]})["agendaId"]
        for n in range(AGENDAS)
    ]


def create_visitor(base, run, n, room):
    """안건을 연 뒤에 들어오므로 투표 자격자 수(4명)에 영향을 주지 않는다."""
    email = f"lt-{run}-v{n}@loadtest.local"
    signup(base, email, f"방문{n}").call("POST", f"/api/rooms/invites/{room['invite']}/join")
    return [email, PASSWORD, room["id"]]


def write_csv(path, header, rows):
    with open(path, "w", newline="", encoding="utf-8") as f:
        writer = csv.writer(f)
        writer.writerow(header)
        writer.writerows(rows)


def prepare(base, room_count, workers):
    started = time.time()
    # 실행마다 새 계정을 만들어 이전 데이터와 섞이지 않게 한다
    run = format(int(time.time()), "x")

    with ThreadPoolExecutor(workers) as pool:
        print(f"방 {room_count}개와 멤버를 만듭니다")
        rooms = list(pool.map(lambda r: create_room(base, run, r), range(room_count)))

        print("확정 장소를 SQL로 넣습니다")
        places = insert_places(rooms)

        print("일정 블록과 안건을 만듭니다")
        list(pool.map(lambda room: fill_room(room, places[room["id"]]), rooms))

        visitor_count = min(room_count, MAX_VISITORS)
        print(f"잠깐 들르는 사용자 {visitor_count}명을 만듭니다")
        visitors = list(pool.map(lambda n: create_visitor(base, run, n, rooms[n]), range(visitor_count)))

    OUT_DIR.mkdir(exist_ok=True)
    write_csv(
        OUT_DIR / "members.csv",
        ["email", "password", "roomId", "seat", "dayIndex"] + [f"agenda{n}" for n in range(AGENDAS)],
        # 방 순서대로 4줄씩. 편집자(seat 2·3)는 1일차·2일차를 나눠 맡아 서로 충돌하지 않는다
        [[email, PASSWORD, room["id"], seat, seat - 1 if seat >= 2 else "", *room["agendas"]]
         for room in rooms for seat, email in enumerate(room["emails"])],
    )
    write_csv(OUT_DIR / "visitors.csv", ["email", "password", "roomId"], visitors)
    print(f"완료 ({time.time() - started:.0f}초): {OUT_DIR / 'members.csv'}, {OUT_DIR / 'visitors.csv'}")


def reset_votes():
    """투표 몰림을 다시 돌리기 전에 표를 지우고, 결정된 안건을 투표 중으로 되돌린다."""
    with open(OUT_DIR / "members.csv", newline="", encoding="utf-8") as f:
        ids = sorted({int(row[f"agenda{n}"]) for row in csv.DictReader(f) for n in range(AGENDAS)})
    joined = ",".join(map(str, ids))
    mysql(
        f"DELETE FROM vote WHERE agenda_id IN ({joined});\n"
        "UPDATE agenda_item SET status = 'VOTING', resolved_option_id = NULL, resolved_at = NULL,"
        " deadline_at = DATE_ADD(UTC_TIMESTAMP(6), INTERVAL 177 HOUR)"  # 한국 시각(UTC+9) 기준 7일 뒤
        f" WHERE id IN ({joined});"
    )
    print(f"안건 {len(ids)}개의 투표를 초기화했습니다")


def main():
    parser = argparse.ArgumentParser(description="일정 편집·투표 부하 테스트 데이터 준비")
    parser.add_argument("--rooms", type=int, default=1, help="방 수. Smoke 1, 피크 67, Stress 225 (기본 1)")
    parser.add_argument("--workers", type=int, default=4, help="동시에 만드는 방 수 (기본 4)")
    parser.add_argument("--base-url", default="http://localhost:8080")
    parser.add_argument("--reset-votes", action="store_true", help="데이터는 두고 투표만 초기화")
    args = parser.parse_args()
    if args.rooms < 1 or args.workers < 1:
        parser.error("--rooms와 --workers는 1 이상이어야 합니다")

    try:
        if args.reset_votes:
            reset_votes()
        else:
            prepare(args.base_url, args.rooms, args.workers)
    except (RuntimeError, OSError) as e:
        sys.exit(str(e))


if __name__ == "__main__":
    main()

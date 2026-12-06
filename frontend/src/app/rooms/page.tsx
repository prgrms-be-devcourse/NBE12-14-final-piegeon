"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import { useState, type CSSProperties } from "react";
import { TopBar } from "@/components/TopBar";
import { ROOM_TYPE_LABEL, isCoordinated } from "@/components/room";
import { Loading, Notice, PlaneIcon } from "@/components/ui";
import { api } from "@/lib/api";
import { dDay, dotDate, todayKst, tripLength } from "@/lib/format";
import { useApi, useMe } from "@/lib/hooks";
import type { RoomStatus, RoomSummaryResponse } from "@/lib/types";

const STATUS_TEXT: Record<RoomStatus, string> = {
  SURVEYING: "설문과 같이 정하기 중",
  PLANNING: "가고 싶은 곳과 일정을 짜는 중",
  REVIEWING: "최종 확정 투표 중",
  FINALIZED: "확정됐어요",
  // 목록에는 닫힌 까닭이 없다. 아무도 설문을 안 냈을 때와 출발일까지 못 정했을 때 모두 맞는 말로 쓴다
  EXPIRED: "정하지 못하고 닫혔어요",
};

// 자유 방은 설문·투표 없이 PLANNING에 머문다
const FREE_PLANNING_TEXT = "장소와 일정을 짜는 중";

// 상태만 보면 확정됐지만 아직 안 떠난 여행이 지난 여행에, 끝난 자유 방이 준비 중에 들어간다. 그래서 끝난 날(한국 날짜)로 나누고, 닫힌 방만 날짜와 상관없이 지난 쪽에 둔다
function isPast(room: RoomSummaryResponse, today: string): boolean {
  return room.status === "EXPIRED" || room.endDate < today;
}

// 친구가 초대 링크를 통째로 붙여도 /invite/ 뒤나 ?code= 값을 코드로 쓴다
function inviteCodeOf(input: string): string {
  const raw = input.trim();
  const at = raw.indexOf("/invite/");
  if (at >= 0) {
    const tail = raw.slice(at + "/invite/".length).split(/[/?#]/)[0];
    try {
      return decodeURIComponent(tail).trim();
    } catch {
      return tail.trim();
    }
  }
  try {
    const url = new URL(raw);
    return url.searchParams.get("code")?.trim() ?? "";
  } catch {
    const queryMatch = raw.match(/[?&]code=([^&#]+)/);
    if (queryMatch) {
      try {
        return decodeURIComponent(queryMatch[1]).trim();
      } catch {
        return queryMatch[1].trim();
      }
    }
    return raw;
  }
}

function RoomCard({ room, past }: { room: RoomSummaryResponse; past: boolean }) {
  const href =
    room.status === "FINALIZED" ? `/rooms/${room.roomId}/plan` : `/rooms/${room.roomId}`;
  const coordinated = isCoordinated(room);
  const todo =
    past && !coordinated && room.status === "PLANNING"
      ? "다녀온 여행이에요"
      : room.status === "SURVEYING" && !room.mySurveySubmitted
        ? "내 설문이 남았어요"
        : !coordinated && room.status === "PLANNING"
          ? FREE_PLANNING_TEXT
          : STATUS_TEXT[room.status];
  // 혼자 쓰는 방은 사람 수 대신 혼자라고 적는다
  const who = room.memberCount === 1 ? "혼자" : `${room.memberCount}명`;
  // 비행기 표 모양 카드. 절취선 위는 여행지, 아래는 출발·일정·함께 칸
  return (
    <Link
      href={href}
      className={past ? "ticket past" : "ticket"}
      style={{ "--cut": "112px" } as CSSProperties}
      aria-label={`${room.name}, ${room.destination}, ${dDay(room.startDate, room.endDate)}, ${ROOM_TYPE_LABEL[room.type ?? "COORDINATED"]}`}
    >
      <span className="ticket-stub">
        <span className="tk-top">
          <span style={{ display: "flex", alignItems: "center", gap: 8 }}>
            <span className="dd">{dDay(room.startDate, room.endDate)}</span>
            <span
              style={{
                padding: "2px 8px",
                borderRadius: 999,
                background: coordinated ? "var(--accent-soft)" : "var(--line)",
                color: coordinated ? "var(--accent-strong)" : "var(--ink-2)",
                fontSize: 11,
                fontWeight: 600,
                lineHeight: 1.5,
                whiteSpace: "nowrap",
              }}
            >
              {coordinated ? "조율방" : "자유방"}
            </span>
          </span>
          <PlaneIcon size={28} />
        </span>
        <span className="dest">{room.destination}</span>
      </span>
      <span className="ticket-cut" aria-hidden="true" />
      <span className="ticket-body">
        <span className="nm">{room.name}</span>
        <dl className="ticket-fields">
          <div>
            <dt>출발</dt>
            <dd>{dotDate(room.startDate)}</dd>
          </div>
          <div>
            <dt>일정</dt>
            <dd>{tripLength(room.startDate, room.endDate)}</dd>
          </div>
          <div>
            <dt>함께</dt>
            <dd>{who}</dd>
          </div>
        </dl>
        <span className="ticket-state" style={past ? { color: "var(--ink-2)" } : undefined}>
          {todo}
        </span>
      </span>
    </Link>
  );
}

export default function RoomsPage() {
  const router = useRouter();
  const me = useMe();
  const rooms = useApi("rooms", api.rooms);
  const [code, setCode] = useState("");

  const list = rooms.data?.rooms ?? [];
  const today = todayKst();
  const now = list.filter((r) => !isPast(r, today));
  const past = list.filter((r) => isPast(r, today));

  return (
    <>
      <TopBar loggedIn />
      <main className="page">
        <div>
          <h1 style={{ margin: 0, fontSize: 34 }}>{me.data ? `${me.data.name}님의 여행` : "내 여행"}</h1>
          <p className="muted" style={{ marginTop: 6 }}>
            {rooms.data ? `진행 중인 여행이 ${now.length}개 있어요` : " "}
          </p>
        </div>

        <form
          className="card"
          style={{ flexDirection: "row", alignItems: "flex-end", flexWrap: "wrap" }}
          onSubmit={(e) => {
            e.preventDefault();
            const c = inviteCodeOf(code);
            if (c) router.push(`/invite/${encodeURIComponent(c)}`);
          }}
        >
          <div className="f grow" style={{ minWidth: 220 }}>
            <label htmlFor="code">초대 코드로 참여</label>
            <input id="code" className="in" placeholder="8자리 코드나 초대 링크" value={code} onChange={(e) => setCode(e.target.value)} />
          </div>
          <button type="submit" className="btn btn-line" disabled={!inviteCodeOf(code)}>
            참여하기
          </button>
        </form>

        {rooms.loading && <Loading />}
        {rooms.error && <Notice kind="err">{rooms.error.message}</Notice>}

        {rooms.data && (
          <section aria-labelledby="now-h">
            <div className="sec-h">
              <h2 id="now-h">진행 중인 여행</h2>
              <span className="muted">{now.length}</span>
            </div>
            <div style={{ display: "grid", gridTemplateColumns: "repeat(auto-fill, minmax(260px, 1fr))", gap: 16 }}>
              {now.map((r) => (
                <RoomCard key={r.roomId} room={r} past={false} />
              ))}
              <Link
                href="/rooms/new"
                className="card"
                style={{ textDecoration: "none", color: "var(--ink)", alignItems: "center", justifyContent: "center", minHeight: 240, boxShadow: "none", border: "1.5px dashed var(--line)", background: "transparent" }}
              >
                <span style={{ fontSize: 32, color: "var(--accent)" }}>+</span>
                <span style={{ fontWeight: 600 }}>새 여행방 만들기</span>
                <span className="small muted">날짜와 여행지만 정하면 돼요</span>
              </Link>
            </div>
          </section>
        )}

        {past.length > 0 && (
          <section aria-labelledby="past-h">
            <div className="sec-h">
              <h2 id="past-h">지난 여행</h2>
              <span className="muted">{past.length}</span>
            </div>
            <div style={{ display: "grid", gridTemplateColumns: "repeat(auto-fill, minmax(260px, 1fr))", gap: 16 }}>
              {past.map((r) => (
                <RoomCard key={r.roomId} room={r} past />
              ))}
            </div>
          </section>
        )}
      </main>
    </>
  );
}

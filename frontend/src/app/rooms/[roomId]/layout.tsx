"use client";

import Link from "next/link";
import { useParams, usePathname, useRouter } from "next/navigation";
import { useMemo, useState } from "react";
import { BrandMark } from "@/components/BrandMark";
import { ROOM_TYPE_LABEL, RoomProvider, findMyMember, isCoordinated, useRoomEvents } from "@/components/room";
import { CopyButton, Loading, Notice, PlaneIcon, ThemeToggle } from "@/components/ui";
import { api, errorMessage } from "@/lib/api";
import { dDay } from "@/lib/format";
import { topics, useApi, useMe } from "@/lib/hooks";

export default function RoomLayout({ children }: { children: React.ReactNode }) {
  const { roomId } = useParams<{ roomId: string }>();
  const pathname = usePathname();
  const router = useRouter();
  const me = useMe();
  const room = useApi(`room:${roomId}`, () => api.room(roomId), { live: true, topic: topics.room });
  // 같이 정하기는 조율 방에만 있다. 자유 방에서는 안건 목록을 부르지 않는다
  const coordinated = room.data ? isCoordinated(room.data) : false;
  const agendas = useApi(coordinated ? `agendas:${roomId}` : null, () => api.agendas(roomId), { live: true, topic: topics.agendas });
  const [leaveError, setLeaveError] = useState<string | null>(null);
  useRoomEvents(roomId, Boolean(room.data));

  const value = useMemo(() => {
    if (!room.data || !me.data) return null;
    return {
      roomId,
      room: room.data,
      me: me.data,
      myMember: findMyMember(room.data),
      reloadRoom: room.reload,
    };
  }, [roomId, room.data, room.reload, me.data]);

  if (room.error) {
    return (
      <main className="page" style={{ maxWidth: 560 }}>
        <Notice kind="err">
          {room.error.code === "FORBIDDEN" ? "이 방의 멤버가 아니에요. 초대 링크로 들어와 주세요." : room.error.message}
        </Notice>
        <Link href="/rooms" className="btn btn-line">
          내 여행방으로
        </Link>
      </main>
    );
  }
  if (!value) return <Loading />;

  const r = value.room;
  const base = `/rooms/${roomId}`;
  const myTurn = (agendas.data?.agendas ?? []).filter(
    (a) => a.status === "VOTING" && a.eligible && a.myOptionId === null && a.subject !== "FINAL_PLAN",
  ).length;
  // 자유 방에는 설문과 같이 정하기 대신 메모 보드가 있다
  const nav: { href: string; label: string; badge?: number }[] = coordinated
    ? [
        { href: base, label: "여행 홈" },
        { href: `${base}/survey`, label: "설문" },
        { href: `${base}/vote`, label: "같이 정하기", badge: myTurn },
        { href: `${base}/places`, label: "가고 싶은 곳" },
        { href: `${base}/schedule`, label: "일정" },
        { href: `${base}/news`, label: "새 소식" },
      ]
    : [
        { href: base, label: "여행 홈" },
        { href: `${base}/memo`, label: "메모 보드" },
        { href: `${base}/places`, label: "가고 싶은 곳" },
        { href: `${base}/schedule`, label: "일정" },
        { href: `${base}/news`, label: "새 소식" },
      ];
  if (r.status === "FINALIZED") nav.splice(5, 0, { href: `${base}/plan`, label: "확정된 계획" });
  const inviteUrl = typeof window === "undefined" ? "" : `${window.location.origin}/invite/${r.inviteCode}`;

  return (
    <RoomProvider value={value}>
      <div className="app">
        <aside className="rail" aria-label="여행방">
          <div className="brand-row">
            <Link className="brand" href="/rooms" aria-label="착착, 내 여행방으로">
              <BrandMark />
              착착
            </Link>
            <Link className="back" href="/rooms">
              내 여행방
            </Link>
          </div>
          <div className="trip">
            <PlaneIcon size={22} strokeWidth={1.6} />
            <span>
              <b>{r.name}</b>
              <em>{dDay(r.startDate, r.endDate)}</em>
            </span>
          </div>
          <nav aria-label="여행방 메뉴">
            {nav.map((n) => (
              <Link key={n.href} className="nav" href={n.href} aria-current={pathname === n.href ? "page" : undefined}>
                {n.label}
                {n.badge ? <span className="badge" aria-label={`${n.badge}개 남음`}>{n.badge}</span> : null}
              </Link>
            ))}
          </nav>
          <div className="foot">
            <CopyButton text={inviteUrl} label="초대 링크 복사" />
            <span className="small muted invite-code" style={{ padding: "0 4px" }}>
              초대 코드 <b style={{ color: "var(--ink)", letterSpacing: "0.06em" }}>{r.inviteCode}</b>
            </span>
            <div className="row foot-actions" style={{ justifyContent: "space-between" }}>
              <ThemeToggle />
              <button
                type="button"
                className="btn btn-ghost"
                onClick={async () => {
                  const question = coordinated
                    ? "이 방에서 나갈까요? 다시 들어올 수 없으며, 내 투표가 지워져 결과가 바로 확정될 수 있어요."
                    : "이 방에서 나갈까요? 다시 들어올 수 없어요.";
                  if (!window.confirm(question)) return;
                  try {
                    await api.leave(roomId);
                    router.replace("/rooms");
                  } catch (e) {
                    setLeaveError(errorMessage(e));
                  }
                }}
              >
                방 나가기
              </button>
            </div>
            {leaveError && <Notice kind="err">{leaveError}</Notice>}
          </div>
        </aside>
        <main className="main">
          {/* 자유 방에서 설문·같이 정하기 주소로 바로 들어오면, 막힌 API를 부르지 않게 화면 대신 안내만 보여 준다 */}
          {!coordinated && (pathname === `${base}/survey` || pathname === `${base}/vote`) ? (
            <CoordinatedOnly roomType={ROOM_TYPE_LABEL[r.type]} base={base} />
          ) : (
            children
          )}
        </main>
      </div>
    </RoomProvider>
  );
}

function CoordinatedOnly({ roomType, base }: { roomType: string; base: string }) {
  return (
    <div className="stack" style={{ maxWidth: 560 }}>
      <Notice>{roomType}에는 설문과 같이 정하기가 없어요. 메모 보드에 준비할 것을 적고, 가고 싶은 곳을 올려 바로 일정을 짜요.</Notice>
      <div className="row">
        <Link href={`${base}/memo`} className="btn btn-accent">
          메모 보드로
        </Link>
        <Link href={base} className="btn btn-line">
          여행 홈으로
        </Link>
      </div>
    </div>
  );
}

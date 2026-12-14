"use client";

import Link from "next/link";
import { useParams, usePathname, useRouter } from "next/navigation";
import { useMemo, useState } from "react";
import { BrandMark } from "@/components/BrandMark";
import { useConfirm } from "@/components/ConfirmDialog";
import { ROOM_TYPE_LABEL, RoomProvider, findMyMember, isCoordinated, useRoomEvents, useUnreadNews } from "@/components/room";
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
  const [leaving, setLeaving] = useState(false);
  const { confirm, dialog } = useConfirm();
  const unreadNews = useUnreadNews(roomId, room.data?.myMemberId ?? null, pathname === `/rooms/${roomId}/news`);
  useRoomEvents(roomId, Boolean(room.data), unreadNews.handlers);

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
          {/* 나간 사람과 처음 온 사람 모두 같은 응답이라 둘 다 맞는 말로 쓴다 */}
          {room.error.code === "FORBIDDEN"
            ? "이 방의 멤버가 아니에요. 초대받았다면 초대 링크로 들어와 주세요. 한 번 나간 방에는 다시 들어올 수 없어요."
            : room.error.message}
        </Notice>
        <Link href="/rooms" className="btn btn-line">
          내 여행방으로
        </Link>
      </main>
    );
  }
  // 내 정보를 못 불러오면 방 화면을 그릴 수 없다. 401은 로그인으로 보내고, 그 밖의 오류는 여기서 알려 다시 시도하게 한다
  if (me.error && !me.data) {
    return (
      <main className="page" style={{ maxWidth: 560 }}>
        <Notice kind="err">{me.error.message}</Notice>
        <button type="button" className="btn btn-line" onClick={() => void me.reload()}>
          다시 시도
        </button>
      </main>
    );
  }
  // 방 정보가 오기 전에는 메뉴를 그릴 수 없어서, 본문 자리(.app .main)만 잡고 제목까지 빈 틀로 그린다
  if (!value)
    return (
      <div className="app">
        <main className="main">
          <Loading withTitle />
        </main>
      </div>
    );

  const r = value.room;
  const base = `/rooms/${roomId}`;
  const myTurn = (agendas.data?.agendas ?? []).filter(
    (a) => a.status === "VOTING" && a.eligible && a.myOptionId === null && a.subject !== "FINAL_PLAN",
  ).length;
  const votePending = myTurn > 0 ? { text: String(myTurn), label: `${myTurn}개 남음` } : undefined;
  const newsBadgeText = `${unreadNews.count}${unreadNews.capped ? "+" : ""}`;
  const newsUnread = unreadNews.count > 0 ? { text: newsBadgeText, label: `새 소식 ${newsBadgeText}개` } : undefined;
  // 자유 방에는 설문과 같이 정하기 대신 메모 보드가 있다
  const nav: { href: string; label: string; badge?: { text: string; label: string } }[] = coordinated
    ? [
        { href: base, label: "여행 홈" },
        { href: `${base}/survey`, label: "설문" },
        { href: `${base}/vote`, label: "같이 정하기", badge: votePending },
        { href: `${base}/places`, label: "가고 싶은 곳" },
        { href: `${base}/schedule`, label: "일정" },
        { href: `${base}/news`, label: "새 소식", badge: newsUnread },
      ]
    : [
        { href: base, label: "여행 홈" },
        { href: `${base}/memo`, label: "메모 보드" },
        { href: `${base}/places`, label: "가고 싶은 곳" },
        { href: `${base}/schedule`, label: "일정" },
        { href: `${base}/news`, label: "새 소식", badge: newsUnread },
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
                {n.badge ? <span className="badge" aria-label={n.badge.label}>{n.badge.text}</span> : null}
              </Link>
            ))}
          </nav>
          <div className="foot">
            {/* 닫힌 방에는 더 들어올 수 없어서 초대를 숨긴다 */}
            {r.status !== "EXPIRED" && (
              <>
                <CopyButton text={inviteUrl} label="초대 링크 복사" />
                <span className="small muted invite-code" style={{ padding: "0 4px" }}>
                  초대 코드 <b style={{ color: "var(--ink)", letterSpacing: "0.06em" }}>{r.inviteCode}</b>
                </span>
              </>
            )}
            <div className="row foot-actions" style={{ justifyContent: "space-between" }}>
              <ThemeToggle />
              <button
                type="button"
                className="btn btn-ghost"
                disabled={leaving}
                onClick={async () => {
                  const activeCoordinated = coordinated && r.status !== "FINALIZED" && r.status !== "EXPIRED";
                  // 조율 중인 방에서 나가면 서버가 내 설문 답, 진행 중인 투표의 내 표, 장소 반응을 지운다(RoomLeaveService)
                  const ok = await confirm({
                    title: "이 방에서 나갈까요?",
                    body: "한 번 나가면 다시 들어올 수 없어요.",
                    notes: activeCoordinated
                      ? ["내 설문 답, 진행 중인 투표의 내 표, 가고 싶은 곳에 남긴 반응이 지워져요", "남은 친구들의 표만으로 결과가 바로 정해질 수 있어요"]
                      : undefined,
                    confirmLabel: "나가기",
                  });
                  if (!ok) return;
                  setLeaving(true);
                  setLeaveError(null);
                  try {
                    await api.leave(roomId);
                    router.replace("/rooms");
                  } catch (e) {
                    setLeaveError(errorMessage(e));
                    setLeaving(false);
                  }
                }}
              >
                방 나가기
              </button>
            </div>
            {leaveError && <Notice kind="err">{leaveError}</Notice>}
            {dialog}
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

"use client";

import Link from "next/link";
import { ROOM_TYPE_LABEL, isCoordinated, useRoom } from "@/components/room";
import { Faces, Loading, Notice } from "@/components/ui";
import { api } from "@/lib/api";
import { dateTimeLabel, shortDate, tripLength } from "@/lib/format";
import { topics, useApi } from "@/lib/hooks";
import type { AgendaSubject } from "@/lib/types";

export default function PlanPage() {
  const { roomId, room } = useRoom();
  const board = useApi(`schedule:${roomId}`, () => api.schedule(roomId), { live: true, topic: topics.schedule });
  // 자유 방에는 안건(예산, 숙소, 속도)과 최종 확정이 없다. 지금까지 짠 일정을 계획표로만 보여 준다
  const coordinated = isCoordinated(room);
  const agendas = useApi(coordinated ? `agendas:${roomId}` : null, () => api.agendas(roomId), { live: true, topic: topics.agendas });
  const places = useApi(coordinated ? null : `board:${roomId}`, () => api.placeBoard(roomId), { live: true, topic: topics.places });

  // 같은 주제는 가장 최근 회차가 앞에 온다
  const decided = (subject: AgendaSubject) =>
    agendas.data?.agendas.find((a) => a.subject === subject && a.status === "RESOLVED")?.resolvedOption?.label ?? "미정";
  const finalized = room.status === "FINALIZED";
  const expired = room.status === "EXPIRED";
  const solo = room.members.length === 1;
  const itemCount = (board.data?.days ?? []).reduce((n, d) => n + d.items.length, 0);

  const heading = !coordinated
    ? solo
      ? "내 여행 계획"
      : "우리 여행 계획"
    : finalized
      ? solo
        ? "여행이 정해졌어요"
        : "우리 여행이 정해졌어요"
      : expired
        ? "닫힌 여행이에요"
        : "확정되면 이렇게 보여요";

  const subtitle = !coordinated
    ? "지금까지 짠 일정이에요. 일정에서 언제든 고칠 수 있어요"
    : finalized
      ? room.finalizedAt
        ? solo
          ? `${dateTimeLabel(room.finalizedAt)}에 확정됐어요`
          : `${dateTimeLabel(room.finalizedAt)}, 모두 동의했어요`
        : solo
          ? "일정이 확정됐어요"
          : "모두 동의해서 일정이 확정됐어요"
      : expired
        ? "방이 닫혀 일정을 확정하지 못했어요. 닫히기 전까지 짠 일정을 볼 수 있어요"
        : room.status === "REVIEWING"
          ? "지금 최종 확정 투표 중이에요. 모두 동의하면 이 일정으로 확정돼요"
          : room.status === "SURVEYING"
            ? "같이 정하기가 끝나면 일정을 짤 수 있어요. 확정되면 이 모습으로 정리돼요"
            : "아직 확정 전이에요. 지금까지 짠 일정을 미리 보여 줘요";

  const badge = !coordinated
    ? ROOM_TYPE_LABEL[room.type]
    : finalized
      ? "확정"
      : expired
        ? "닫힘"
        : room.status === "REVIEWING"
          ? "최종 투표 중"
          : "확정 전";

  const groupTripPhrase = !coordinated ? "함께 짠 여행" : finalized ? "함께 정한 여행" : expired ? "함께 준비했던 여행" : "함께 준비하는 여행";

  return (
    <>
      <div className="head">
        <div>
          <h1>{heading}</h1>
          <p>{subtitle}</p>
        </div>
        {!finalized && !expired && (
          <Link href={`/rooms/${roomId}/schedule`} className="btn btn-line">
            일정으로 돌아가기
          </Link>
        )}
      </div>
      {(board.loading || agendas.loading) && <Loading />}
      {board.error && <Notice kind="err">{board.error.message}</Notice>}
      {board.data && (
        <article className="pass" aria-label={coordinated && finalized ? "확정된 여행 계획" : "여행 계획"}>
          <div className="pass-top">
            <div className="row" style={{ justifyContent: "space-between" }}>
              <b style={{ fontSize: 20 }}>착착 BOARDING PASS</b>
              <span className="tag" style={{ background: "var(--surface)", color: "var(--ink)" }}>
                {badge}
              </span>
            </div>
            <h2 style={{ margin: 0, fontSize: 32 }}>{room.name}</h2>
            <div className="route">
              <span className="stack" style={{ gap: 2 }}>
                <b>{room.destination}</b>
                <span>
                  {shortDate(room.startDate)} 출발, {shortDate(room.endDate)} 귀가
                </span>
              </span>
            </div>
          </div>
          <div className="pass-facts">
            <span>
              PASSENGERS<b>{room.members.length}명</b>
            </span>
            <span>
              DURATION<b>{tripLength(room.startDate, room.endDate)}</b>
            </span>
            {coordinated ? (
              <>
                <span>
                  STAY<b>{decided("STAY")}</b>
                </span>
                <span>
                  PACE<b>{decided("PACE")}</b>
                </span>
              </>
            ) : (
              <>
                <span>
                  PLACES<b>{places.data ? `${places.data.candidates.length}곳` : "-"}</b>
                </span>
                <span>
                  STOPS<b>{itemCount}곳</b>
                </span>
              </>
            )}
          </div>
          <div className="pass-days">
            {board.data.days.map((d) => (
              <div key={d.scheduleDayId}>
                <h3>
                  DAY {d.dayIndex} <span className="muted" style={{ fontWeight: 400 }}>{shortDate(d.date)}</span>
                </h3>
                {d.items.length === 0 ? (
                  <p className="small muted">자유 일정</p>
                ) : (
                  <ul>
                    {d.items.map((it) => (
                      <li key={it.itemId}>
                        <span className="t">{it.startTime ?? "-"}</span>
                        <span>
                          {it.name}
                          {it.memo && <span className="small muted">, {it.memo}</span>}
                        </span>
                      </li>
                    ))}
                  </ul>
                )}
              </div>
            ))}
          </div>
          <div className="row" style={{ padding: "16px 30px 24px", borderTop: "1px dashed var(--line)", justifyContent: "space-between" }}>
            <span className="row">
              <Faces names={room.members.map((m) => m.name)} />
              <span className="small muted">
                {solo ? `${room.members[0]?.name ?? ""}의 혼자 여행` : `${room.members.map((m) => m.name).join(", ")} ${room.members.length}명이 ${groupTripPhrase}`}
              </span>
            </span>
            <span className="small muted">{coordinated ? `일정 ${itemCount}개, 1인 예산 ${decided("BUDGET")}` : `일정 ${itemCount}개`}</span>
          </div>
        </article>
      )}
    </>
  );
}

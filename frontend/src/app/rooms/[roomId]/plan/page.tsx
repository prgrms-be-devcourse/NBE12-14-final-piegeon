"use client";

import Link from "next/link";
import { useRef } from "react";
import { ROOM_TYPE_LABEL, isCoordinated, useRoom } from "@/components/room";
import { TicketShare } from "@/components/TicketShare";
import { Avatar, Faces, Loading, Notice } from "@/components/ui";
import { api } from "@/lib/api";
import { addDays, dateLabel, dateTimeLabel, shortDate, tripLength, weekday } from "@/lib/format";
import { topics, useApi } from "@/lib/hooks";
import { PHOTOS, type Photo } from "@/lib/photos";
import type { AgendaSubject } from "@/lib/types";

// 여행지 이름에 맞는 사진이 있으면 포스터 위쪽에 깐다. 없으면 사진 없이 여행지 이름을 크게 그린다
const HERO_PHOTOS: { match: RegExp; photo: Photo }[] = [{ match: /오사카|osaka/i, photo: PHOTOS.dotonbori }];

/** "1.15" 처럼 월.일만. 티켓의 출발·귀가 칸에 크게 쓴다 */
function monthDay(date: string): string {
  return `${Number(date.slice(5, 7))}.${Number(date.slice(8, 10))}`;
}

function PlaneIcon() {
  return (
    <svg aria-hidden="true" width="22" height="22" viewBox="0 0 24 24" fill="currentColor">
      <path d="M21 15.5v-2l-8-5V3.5a1.5 1.5 0 0 0-3 0V8.5l-8 5v2l8-2.5V18l-2 1.5V21l3.5-1 3.5 1v-1.5L13 18v-5z" transform="rotate(90 12 12)" />
    </svg>
  );
}

export default function PlanPage() {
  const { roomId, room } = useRoom();
  const board = useApi(`schedule:${roomId}`, () => api.schedule(roomId), { live: true, topic: topics.schedule });
  // 자유 방에는 안건(예산, 숙소, 속도)과 최종 확정이 없다. 지금까지 짠 일정을 계획표로만 보여 준다
  const coordinated = isCoordinated(room);
  const agendas = useApi(coordinated ? `agendas:${roomId}` : null, () => api.agendas(roomId), { live: true, topic: topics.agendas });
  // 조율 방은 확정 뒤 옆 칸의 "여기까지 오는 동안"에, 자유 방은 티켓의 PLACES 칸에 후보 수를 쓴다
  const places = useApi(`board:${roomId}`, () => api.placeBoard(roomId), { live: true, topic: topics.places });
  const posterRef = useRef<HTMLElement>(null);

  // 같은 주제는 가장 최근 회차가 앞에 온다
  const decided = (subject: AgendaSubject) =>
    agendas.data?.agendas.find((a) => a.subject === subject && a.status === "RESOLVED")?.resolvedOption?.label ?? "미정";
  // 티켓 칸은 좁아서 "적당히(하루 4~7개)"의 괄호 설명을 떼고 앞말만 쓴다
  const short = (label: string) => label.replace(/\s*\(.*\)\s*$/, "");
  const finalized = room.status === "FINALIZED";
  const expired = room.status === "EXPIRED";
  const solo = room.members.length === 1;
  const itemCount = (board.data?.days ?? []).reduce((n, d) => n + d.items.length, 0);
  const names = room.members.map((m) => m.name);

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

  // 도장. 확정된 방만 날짜를 찍고, 나머지는 지금 상태를 흐린 도장으로 보여 준다
  const stamp = !coordinated
    ? ROOM_TYPE_LABEL[room.type]
    : finalized
      ? "확정"
      : expired
        ? "닫힘"
        : room.status === "REVIEWING"
          ? "투표 중"
          : "확정 전";

  const groupTripPhrase = !coordinated ? "함께 짠 여행" : finalized ? "함께 정한 여행" : expired ? "함께 준비했던 여행" : "함께 준비하는 여행";
  const hero = HERO_PHOTOS.find((h) => h.match.test(room.destination))?.photo ?? null;
  // 파일 이름에 못 쓰는 글자는 뺀다
  const shareName = `착착 ${room.name}`.replace(/[\\/:*?"<>|]/g, "").trim();
  const ticketNo = `CHAKCHAK ${room.startDate.slice(5, 7)}${room.startDate.slice(8, 10)} ${String(room.roomId).padStart(4, "0")}`;

  // 포스터 옆 칸. 확정된 조율 방은 지나온 이야기, 확정 전 조율 방은 확정까지 남은 단계, 자유 방은 지금까지 짠 것을 보여 준다
  const candidateCount = places.data?.candidates.length ?? 0;
  const confirmedCount = places.data?.candidates.filter((c) => c.stage === "CONFIRMED").length ?? 0;
  // 표를 받아 정해진 안건(설문에서 의견이 같아 바로 정해진 것과 최종 확정 투표는 뺀다)
  const votedCount =
    agendas.data?.agendas.filter((a) => a.status === "RESOLVED" && a.subject !== "FINAL_PLAN" && a.votedCount > 0).length ?? 0;
  // 확정된 방은 여행이 끝나고 14일 뒤 새벽 정리 때 지워진다(RoomRepository.findRoomIdsExpiredForCleanup).
  // 다만 설문 응답이 0건인 만료 방은 의견 마감 7일 뒤 정리 대상이라 여행 종료 기준 날짜를 보여 주지 않는다
  const removeOn = addDays(room.endDate, 15);
  const noSurveyExpired = expired && room.opinionDeadlineAt !== null && room.members.every((m) => !m.surveySubmitted);

  // 조율 방이 지나는 단계. 끝난 단계는 날짜를, 지금 단계는 분홍 점으로 보여 준다.
  // 만료된 방은 status가 EXPIRED로 바뀌므로, 안건 해결 여부와 일정 항목 수로 지나온 단계를 판별한다
  const status = room.status;
  const surveyAgendasResolved = (["BUDGET", "STAY", "PACE"] as const).every(
    (s) => agendas.data?.agendas.some((a) => a.subject === s && a.status === "RESOLVED") ?? false,
  );
  const pastAgenda = status === "PLANNING" || status === "REVIEWING" || status === "FINALIZED" || (expired && surveyAgendasResolved);
  const scheduleDone = status === "REVIEWING" || finalized || (expired && pastAgenda && itemCount > 0);
  const day = (v: string | null) => (v ? dateLabel(v.slice(0, 10)) : "");
  const steps: { label: string; when: string; state: "done" | "on" | "" }[] = [
    // 방 생성일은 방장이 나가면 남은 멤버 joinedAt으로 추정할 수 없어 날짜를 숨긴다
    { label: "여행방을 만들었어요", when: "", state: "done" },
    { label: room.surveyClosedAt ? "설문을 모두 모았어요" : "설문 모으기", when: day(room.surveyClosedAt), state: room.surveyClosedAt ? "done" : status === "SURVEYING" ? "on" : "" },
    { label: pastAgenda ? "갈린 것을 같이 정했어요" : "갈린 것 같이 정하기", when: "", state: pastAgenda ? "done" : room.surveyClosedAt && status === "SURVEYING" ? "on" : "" },
    { label: scheduleDone ? "일정을 짰어요" : "일정 짜기", when: "", state: scheduleDone ? "done" : status === "PLANNING" ? "on" : "" },
    {
      label: finalized ? (solo ? "일정을 확정했어요" : `${room.members.length}명이 모두 동의해서 확정됐어요`) : "최종 확정 투표",
      when: day(room.finalizedAt),
      state: finalized || status === "REVIEWING" ? "on" : "",
    },
  ];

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
        <div className="keep">
          <article ref={posterRef} className="poster" aria-label={coordinated && finalized ? "확정된 여행 계획" : "여행 계획"}>
            <div className={hero ? "pt-hero" : "pt-hero plain"}>
              {hero ? <img src={hero.src} alt={hero.alt} width={880} height={540} /> : <span className="pt-dest" aria-hidden="true">{room.destination}</span>}
              <span className="pt-bp">
                <b>착착</b>
                <span>BOARDING PASS</span>
              </span>
              <span className={finalized ? "pt-stamp" : "pt-stamp soft"}>
                <b>{stamp}</b>
                {finalized && room.finalizedAt && <span>{monthDay(room.finalizedAt)}</span>}
              </span>
              {hero && (
                <Link href="/credits" className="pt-credit">
                  사진: {hero.title}, {hero.author}
                </Link>
              )}
            </div>
            <div className="pt-ttl">
              <div className="pt-ttl-row">
                <h2>{room.name}</h2>
                {/* 공유는 확정된 조율 방과, 확정 단계가 없는 자유 방에서만 한다. 확정 전 미리보기나 닫힌 방의 티켓은 나눌 일이 없다 */}
                {(finalized || (!coordinated && !expired)) && <TicketShare target={posterRef} filename={shareName} />}
              </div>
              <p>
                {room.destination}, <em>{tripLength(room.startDate, room.endDate)}</em>
              </p>
            </div>
            <div className="pt-route">
              <span className="ap">
                <b>{monthDay(room.startDate)}</b>
                <span>{weekday(room.startDate)}요일 출발</span>
              </span>
              <span className="fly">
                <PlaneIcon />
              </span>
              <span className="ap r">
                <b>{monthDay(room.endDate)}</b>
                <span>{weekday(room.endDate)}요일 귀가</span>
              </span>
            </div>
            <div className="pt-facts">
              <span>
                <small>PASSENGERS</small>
                <b>{room.members.length}명</b>
              </span>
              <span>
                <small>DURATION</small>
                <b>{tripLength(room.startDate, room.endDate)}</b>
              </span>
              {coordinated ? (
                <>
                  <span>
                    <small>STAY</small>
                    <b>{short(decided("STAY"))}</b>
                  </span>
                  <span>
                    <small>PACE</small>
                    <b>{short(decided("PACE"))}</b>
                  </span>
                </>
              ) : (
                <>
                  <span>
                    <small>PLACES</small>
                    <b>{places.data ? `${candidateCount}곳` : "-"}</b>
                  </span>
                  <span>
                    <small>STOPS</small>
                    <b>{itemCount}곳</b>
                  </span>
                </>
              )}
            </div>
            <div className="pt-perf" aria-hidden="true" />
            {board.data.days.map((d) => (
              <div key={d.scheduleDayId} className="pt-day">
                <h3>
                  DAY {d.dayIndex} <span>{shortDate(d.date)}</span>
                </h3>
                {d.items.length === 0 ? (
                  <p className="free">자유 일정</p>
                ) : (
                  d.items.map((it) => (
                    <p key={it.itemId}>
                      <span>{it.startTime ?? "-"}</span>
                      <b>
                        {it.name}
                        {it.memo && <small>, {it.memo}</small>}
                      </b>
                    </p>
                  ))
                )}
              </div>
            ))}
            <div className="pt-perf" aria-hidden="true" />
            <div className="pt-stub">
              <span className="code">
                <span className="bar" aria-hidden="true" />
                <span className="no">{ticketNo}</span>
              </span>
              <span className="pax">
                <Faces names={names} />
                <small>
                  {solo ? (
                    `${names[0] ?? ""}의 혼자 여행`
                  ) : (
                    <>
                      {names.join(", ")}
                      <br />
                      {room.members.length}명이 {groupTripPhrase}
                    </>
                  )}
                </small>
              </span>
            </div>
          </article>

          <div className="keep-side">
            <section className="keep-panel" aria-labelledby="pt-people">
              <h2 id="pt-people">{coordinated && finalized && !solo ? `${room.members.length}명이 모두 동의했어요` : solo ? "혼자 떠나는 여행" : "함께하는 사람"}</h2>
              <ul className="people">
                {room.members.map((m) => (
                  <li key={m.memberId} className={m.memberId === room.myMemberId ? "me" : undefined}>
                    <Avatar name={m.name} size="l" />
                    <b>
                      {m.name}
                      {m.memberId === room.myMemberId && <span className="small muted"> (나)</span>}
                    </b>
                    <small>{monthDay(m.joinedAt)} 참여</small>
                  </li>
                ))}
              </ul>
            </section>
            <section className="keep-panel" aria-labelledby="pt-side">
              <h2 id="pt-side">{!coordinated ? "지금까지 짠 것" : finalized ? "여기까지 오는 동안" : expired ? "닫히기 전까지" : "확정까지"}</h2>
              {(!coordinated || places.data || votedCount > 0) && (
                <p className="story-l">
                  {coordinated ? (
                    <>
                      {places.data &&
                        (candidateCount === 0 ? (
                          "아직 올라온 가고 싶은 곳 후보가 없어요."
                        ) : confirmedCount === 0 ? (
                          <>
                            가고 싶은 곳 후보가 <b>{candidateCount}곳</b> 올라와 있어요.
                          </>
                        ) : (
                          <>
                            가고 싶은 곳 후보 <b>{candidateCount}곳</b> 중에 <b>{confirmedCount}곳</b>을 {finalized ? "골랐어요" : "확정했어요"}.
                          </>
                        ))}
                      {votedCount > 0 && (
                        <>
                          {places.data ? " " : ""}
                          갈렸던 건 <b>{votedCount}번</b> 투표로 맞췄어요.
                        </>
                      )}
                    </>
                  ) : (
                    <>
                      {places.data ? (
                        <>
                          가고 싶은 곳 <b>{candidateCount}곳</b>을 올렸고, 일정에 <b>{itemCount}곳</b>을 넣었어요. 자유 방은 투표 없이 언제든 고칠 수 있어요.
                        </>
                      ) : (
                        <>
                          일정에 <b>{itemCount}곳</b>을 넣었어요. 자유 방은 투표 없이 언제든 고칠 수 있어요.
                        </>
                      )}
                    </>
                  )}
                </p>
              )}
              {!coordinated && (
                // 자유 방은 거칠 단계가 없어서, 날마다 몇 곳을 넣었는지 보여 준다
                <ol className="day-fill">
                  {board.data.days.map((d) => (
                    <li key={d.scheduleDayId}>
                      <span>
                        DAY {d.dayIndex} <small>{shortDate(d.date)}</small>
                      </span>
                      <span className="bar" aria-hidden="true">
                        <i style={{ width: `${Math.min(100, d.items.length * 20)}%` }} />
                      </span>
                      <b>{d.items.length === 0 ? "비어 있어요" : `${d.items.length}곳`}</b>
                    </li>
                  ))}
                </ol>
              )}
              {coordinated && (
                <ol className="story-tl">
                  {steps.map((st) => (
                    <li key={st.label} className={st.state}>
                      <small>{st.when || (st.state === "done" ? "마침" : st.state === "on" ? "지금" : expired ? "못 함" : "남음")}</small>
                      <span>{st.label}</span>
                    </li>
                  ))}
                </ol>
              )}
              <div className="story-facts">
                {coordinated ? (
                  <>
                    <span>
                      <small>1인 예산</small>
                      <b>{decided("BUDGET")}</b>
                    </span>
                    <span>
                      <small>숙소</small>
                      <b>{short(decided("STAY"))}</b>
                    </span>
                    <span>
                      <small>하루 속도</small>
                      <b>{short(decided("PACE"))}</b>
                    </span>
                  </>
                ) : (
                  <>
                    <span>
                      <small>기간</small>
                      <b>{tripLength(room.startDate, room.endDate)}</b>
                    </span>
                    <span>
                      <small>올린 곳</small>
                      <b>{places.data ? `${candidateCount}곳` : "-"}</b>
                    </span>
                    <span>
                      <small>일정</small>
                      <b>{itemCount}개</b>
                    </span>
                  </>
                )}
              </div>
              <p className="story-end small muted">
                {noSurveyExpired
                  ? "응답이 남지 않아 닫힌 방은 의견 마감 7일 뒤 자동으로 사라져요"
                  : coordinated && (finalized || expired)
                    ? `이 방은 여행이 끝나고 2주 뒤인 ${dateLabel(removeOn)}에 사라져요`
                    : "일정이 바뀌면 이 포스터도 바로 바뀌어요"}
              </p>
            </section>
          </div>
        </div>
      )}
    </>
  );
}

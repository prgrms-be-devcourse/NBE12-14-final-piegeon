"use client";

import Link from "next/link";
import type { CSSProperties } from "react";
import { isCoordinated, useRoom } from "@/components/room";
import { CategoryIcon } from "@/components/CategoryIcon";
import { PlaceDeadlineNotice } from "@/components/PlaceDeadlineNotice";
import { Avatar, CheckIcon, CopyButton, Faces, PlaneIcon } from "@/components/ui";
import { api } from "@/lib/api";
import { dDay, dateLabel, dateTimeLabel, feedTime, tripLength } from "@/lib/format";
import { topics, useApi } from "@/lib/hooks";
import type { AgendaListItem, MemoBoardResponse, PlaceBoardResponse, PlaceCandidateItem, RoomDetailResponse, ScheduleBoardResponse } from "@/lib/types";

interface NextStep {
  title: string;
  desc: string;
  href?: string;
  cta?: string;
}

function nextStep(room: RoomDetailResponse, mySubmitted: boolean, myTurn: AgendaListItem[], base: string): NextStep {
  const submitted = room.members.filter((m) => m.surveySubmitted).length;
  switch (room.status) {
    case "SURVEYING":
      if (!mySubmitted)
        return { title: "설문부터 해 주세요", desc: "1분이면 돼요. 모두 내면 답이 갈린 것만 같이 정해요", href: `${base}/survey`, cta: "설문하러 가기" };
      if (!room.surveyClosedAt)
        return {
          title: `설문을 기다리는 중이에요 (${submitted} / ${room.members.length}명)`,
          desc: room.opinionDeadlineAt ? `${dateTimeLabel(room.opinionDeadlineAt)}까지 모아요` : "모두 내면 같이 정하기가 열려요",
          href: `${base}/survey`,
          cta: "설문 보기",
        };
      return myTurn.length > 0
        ? { title: `내 선택이 필요한 게 ${myTurn.length}개 있어요`, desc: "모두 같은 걸 골라야 정해져요", href: `${base}/vote`, cta: "정하러 가기" }
        : { title: "친구들이 고르는 중이에요", desc: "갈린 것만 남았어요. 의견을 남겨 보세요", href: `${base}/vote`, cta: "같이 정하기 보기" };
    case "PLANNING":
      // 일정을 짜는 중에도 직접 연 안건에 투표할 수 있다
      if (myTurn.length > 0)
        return { title: `내 선택이 필요한 게 ${myTurn.length}개 있어요`, desc: "모두 같은 걸 골라야 정해져요", href: `${base}/vote`, cta: "정하러 가기" };
      return {
        title: "가고 싶은 곳을 모아 일정을 짜요",
        desc: "기한 안에 모두 원하거나, 기한이 지나 2명 이상 응답하고 과반수가 원하는 곳을 확정해서 일정에 넣어요",
        href: `${base}/places`,
        cta: "가고 싶은 곳 보기",
      };
    case "REVIEWING":
      return { title: "최종 일정에 동의해 주세요", desc: "모두 동의하면 일정이 잠기고 확정돼요", href: `${base}/schedule`, cta: "일정에서 보기" };
    case "FINALIZED":
      return { title: "우리 여행이 정해졌어요", desc: room.finalizedAt ? `${dateTimeLabel(room.finalizedAt)}에 확정됐어요` : "", href: `${base}/plan`, cta: "확정된 계획 보기" };
    case "EXPIRED":
      // 설문이 마감됐으면 안건까지 열렸다는 뜻이라, 출발일 0시 최종 집계에서 동점이거나 표가 없는 항목이 있었다
      return {
        title: "이 방은 닫혔어요",
        desc: room.surveyClosedAt
          ? "출발일 0시까지 정하지 못한 항목이 있었어요. 표가 동점이었거나 아무도 고르지 않았어요"
          : "설문 마감까지 모두가 답을 내지 않았어요",
      };
  }
}

/**
 * 자유 방의 다음 할 일. 설문과 안건이 없어서 장소를 올리고 일정에 넣는 것만 남는다.
 * 아직 불러오지 못했으면 null
 */
function freeNextStep(
  places: PlaceBoardResponse | undefined,
  schedule: ScheduleBoardResponse | undefined,
  base: string,
): NextStep | null {
  if (!places || !schedule) return null;
  const placeCount = places.candidates.length;
  const filled = schedule.days.filter((d) => d.items.length > 0);
  const itemCount = schedule.days.reduce((n, d) => n + d.items.length, 0);
  if (placeCount === 0)
    return { title: "가고 싶은 곳부터 올려요", desc: "올린 곳은 바로 일정에 넣을 수 있어요", href: `${base}/places`, cta: "장소 올리러 가기" };
  if (itemCount === 0)
    return { title: `올린 ${placeCount}곳을 일정에 넣어요`, desc: "날짜를 골라 끌어 넣으면 돼요", href: `${base}/schedule`, cta: "일정 짜러 가기" };
  return {
    title: `${schedule.days.length}일 중 ${filled.length}일을 채웠어요`,
    desc: `일정에 ${itemCount}곳을 넣었어요. 따로 확정하는 단계 없이 언제든 고칠 수 있어요`,
    href: `${base}/schedule`,
    cta: "일정 보기",
  };
}

export default function RoomHome() {
  const { room } = useRoom();
  return isCoordinated(room) ? <CoordinatedHome /> : <FreeHome />;
}

const CLOCK_ICON = (
  <svg viewBox="0 0 16 16" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" aria-hidden="true">
    <circle cx="8" cy="8" r="6.2" />
    <path d="M8 4.8V8l2.2 1.4" />
  </svg>
);

function CoordinatedHome() {
  const { roomId, room, myMember } = useRoom();
  const base = `/rooms/${roomId}`;
  const agendas = useApi(`agendas:${roomId}`, () => api.agendas(roomId), { live: true, topic: topics.agendas });
  const board = useApi(`board:${roomId}`, () => api.placeBoard(roomId), { live: true, topic: topics.places });

  const myTurn = (agendas.data?.agendas ?? []).filter((a) => a.status === "VOTING" && a.eligible && a.myOptionId === null);
  const step = nextStep(room, Boolean(myMember?.surveySubmitted), myTurn, base);
  const confirmed = (board.data?.candidates ?? []).filter((c) => c.stage === "CONFIRMED");
  const inviteUrl = typeof window === "undefined" ? "" : `${window.location.origin}/invite/${room.inviteCode}`;

  return (
    <div className="home">
      <div className="home-main">
        <h1 className="home-title">{room.name}</h1>

        <StepLine step={step} />

        {/* 나중에 들어온 멤버도 홈에서 바로 응답 기한과 미응답 처리를 본다. 장소를 고르는 단계 전후에만 보인다 */}
        {(room.status === "SURVEYING" || room.status === "PLANNING") && (
          <PlaceDeadlineNotice startDate={room.startDate} variant="compact" href={`${base}/places`} />
        )}

        {room.members.length <= 1 && room.status === "SURVEYING" && (
          <section className="card" aria-labelledby="invite-h">
            <h2 className="h3" id="invite-h">
              친구를 불러요
            </h2>
            <p className="small muted">링크를 보내면 친구가 들어와서 설문부터 시작해요. 초대 코드는 {room.inviteCode}예요</p>
            <CopyButton text={inviteUrl} label="초대 링크 복사" />
          </section>
        )}

        {confirmed.length > 0 && (
          <PlaceLines title="이미 정한 곳" places={confirmed} base={base} moreLabel={`가고 싶은 곳 ${board.data?.candidates.length ?? 0}곳 보기`} />
        )}

        <section aria-labelledby="ppl-h">
          <div className="sec-h">
            <h2 id="ppl-h">{room.members.length}명은 지금</h2>
            <span className="small muted">
              설문 {room.members.filter((m) => m.surveySubmitted).length} / {room.members.length}명 냈어요
            </span>
          </div>
          <div style={{ display: "grid", gridTemplateColumns: "repeat(auto-fill, minmax(200px, 1fr))", gap: 12 }}>
            {room.members.map((m) => (
              <div
                key={m.memberId}
                className="card"
                style={{
                  flexDirection: "row",
                  alignItems: "center",
                  padding: "14px 16px",
                  gap: 12,
                  boxShadow: myMember?.memberId === m.memberId ? "inset 0 0 0 1.5px var(--accent)" : undefined,
                }}
              >
                {/* 설문 화면과 같은 체크·점 표시를 아바타에 붙인다 */}
                <span className="st-av" aria-hidden="true">
                  <Avatar name={m.name} size="l" />
                  {m.surveySubmitted ? <span className="st-bd"><CheckIcon /></span> : <span className="st-bd w" />}
                </span>
                <span className="stack" style={{ gap: 0, minWidth: 0 }}>
                  <span style={{ fontWeight: 600, overflow: "hidden", textOverflow: "ellipsis", whiteSpace: "nowrap" }}>
                    {m.name}
                    {myMember?.memberId === m.memberId && " (나)"}
                  </span>
                  {m.surveySubmitted ? (
                    <span className="st-line ok">
                      <CheckIcon />
                      설문을 냈어요
                    </span>
                  ) : (
                    <span className="st-line w">
                      {CLOCK_ICON}
                      설문 전이에요
                    </span>
                  )}
                </span>
              </div>
            ))}
          </div>
        </section>
      </div>

      <aside className="home-side" aria-label="여행 정보와 소식">
        <TripPass />
        <RecentNews />
      </aside>
    </div>
  );
}

/** 자유 방의 홈. 설문과 안건 대신 메모 보드, 올린 곳, 일정을 한눈에 보여 준다 */
function FreeHome() {
  const { roomId, room } = useRoom();
  const base = `/rooms/${roomId}`;
  const memo = useApi(`memo:${roomId}`, () => api.memoBoard(roomId), { live: true, topic: topics.memo });
  const board = useApi(`board:${roomId}`, () => api.placeBoard(roomId), { live: true, topic: topics.places });
  const schedule = useApi(`schedule:${roomId}`, () => api.schedule(roomId), { live: true, topic: topics.schedule });

  const step = freeNextStep(board.data, schedule.data, base);
  const places = board.data?.candidates ?? [];
  const inviteUrl = typeof window === "undefined" ? "" : `${window.location.origin}/invite/${room.inviteCode}`;

  return (
    <div className="home">
      <div className="home-main">
        <h1 className="home-title">{room.name}</h1>

        <StepLine step={step} />

        {room.members.length <= 1 && (
          <section className="card" aria-labelledby="invite-h">
            <h2 className="h3" id="invite-h">
              친구를 불러요
            </h2>
            <p className="small muted">링크를 보내면 친구가 들어와서 바로 같이 써요. 설문은 없어요. 혼자 갈 거라면 보내지 않아도 돼요. 초대 코드는 {room.inviteCode}예요</p>
            <CopyButton text={inviteUrl} label="초대 링크 복사" />
          </section>
        )}

        <MemoPreview board={memo.data} base={base} />

        {places.length > 0 && <PlaceLines title="올린 곳" places={places.slice(0, 6)} base={base} moreLabel={`${places.length}곳 보기`} />}
      </div>

      {/* 함께하는 사람은 탑승권 안에 얼굴로 보여 준다 */}
      <aside className="home-side" aria-label="여행 정보와 소식">
        <TripPass />
        <RecentNews />
      </aside>
    </div>
  );
}

/** 장소 한 줄씩. 종류 아이콘, 이름, 종류와 주소 */
function PlaceLines({ title, places, base, moreLabel }: { title: string; places: PlaceCandidateItem[]; base: string; moreLabel: string }) {
  return (
    <section aria-labelledby="pick-h">
      <div className="sec-h">
        <h2 id="pick-h">{title}</h2>
        <Link href={`${base}/places`} style={{ fontSize: 14, textDecoration: "none" }}>
          {moreLabel}
        </Link>
      </div>
      <div className="placelines">
        {places.map((c) => (
          <Link key={c.placeId} href={`${base}/schedule`}>
            <CategoryIcon category={c.category?.value} />
            <span className="stack" style={{ gap: 0, minWidth: 0 }}>
              <span className="nm">{c.name}</span>
              <span className="sub">
                {c.category ? `${c.category.label} · ` : ""}
                {c.address}
              </span>
            </span>
          </Link>
        ))}
      </div>
    </section>
  );
}

/** 메모 보드 미리보기. 메모 보드와 같은 메모지에 카테고리마다 앞의 메모 두 개만 보여 준다 */
function MemoPreview({ board, base }: { board: MemoBoardResponse | undefined; base: string }) {
  if (!board) return null;
  const memoCount = board.categories.reduce((n, c) => n + c.memos.length, 0);
  return (
    <section aria-labelledby="memo-h">
      <div className="sec-h">
        <h2 id="memo-h">메모 보드</h2>
        <Link href={`${base}/memo`} style={{ fontSize: 14, textDecoration: "none" }}>
          {board.categories.length > 0 ? `메모 ${memoCount}개 모두 보기` : "메모 보드 열기"}
        </Link>
      </div>
      {board.categories.length === 0 ? (
        <p className="muted">준비물, 맛집, 예약할 것처럼 카테고리를 나눠 같이 적어 둬요</p>
      ) : (
        <div className="memo-notes">
          {board.categories.slice(0, 4).map((c, i) => (
            <Link key={c.categoryId} href={`${base}/memo`} className="memo-note" style={{ "--tilt": NOTE_TILTS[i % NOTE_TILTS.length] } as CSSProperties}>
              <span className="memo-pin" aria-hidden="true" />
              <span className="row" style={{ alignItems: "baseline", gap: 6 }}>
                <span className="t">{c.name}</span>
                <span className="n">{c.memos.length}장</span>
              </span>
              {c.memos.length === 0 ? (
                <span className="l">아직 메모가 없어요</span>
              ) : (
                c.memos.slice(0, 2).map((m) => (
                  <span key={m.memoId} className="l memo-line">
                    {m.content}
                  </span>
                ))
              )}
            </Link>
          ))}
        </div>
      )}
    </section>
  );
}

const NOTE_TILTS = ["-1deg", "0.8deg", "-0.4deg", "1deg"];

/** 여행 홈 오른쪽 세로 탑승권. 위 칸은 D-day, 절취선 아래는 여행지·출발·일정·함께 */
function TripPass() {
  const { room } = useRoom();
  const dd = dDay(room.startDate, room.endDate);
  const before = dd.startsWith("D-") && dd !== "D-DAY";
  return (
    <section className="ticket trip-pass" style={{ "--cut": "150px" } as CSSProperties} aria-label="여행 정보">
      <div className="ticket-stub">
        <span className="tk-top">
          <span className="lb">{before ? "출발까지" : "여행"}</span>
          <PlaneIcon size={26} />
        </span>
        <span className="big">{dd}</span>
      </div>
      <span className="ticket-cut" aria-hidden="true" />
      <dl className="pass-info">
        <div>
          <dt>여행지</dt>
          <dd>{room.destination}</dd>
        </div>
        <div>
          <dt>출발</dt>
          <dd>{dateLabel(room.startDate)}</dd>
        </div>
        <div>
          <dt>일정</dt>
          <dd>{tripLength(room.startDate, room.endDate)}</dd>
        </div>
        <div>
          <dt>함께</dt>
          <dd>{room.members.length === 1 ? "혼자" : <Faces names={room.members.map((m) => m.name)} />}</dd>
        </div>
      </dl>
    </section>
  );
}

/** 다음 할 일 한 줄과 바로 가는 버튼. 아직 모르면 자리만 잡아 둔다 */
function StepLine({ step }: { step: NextStep | null }) {
  if (!step) return <div style={{ minHeight: 76 }} />;
  return (
    <section aria-labelledby="next-h" className="row" style={{ justifyContent: "space-between", gap: 16, flexWrap: "wrap" }}>
      <div className="stack" style={{ gap: 2 }}>
        {step.href && <span className="step-kicker">다음 할 일</span>}
        <h2 id="next-h" style={{ margin: 0, fontSize: 24, fontWeight: 600 }}>
          {step.title}
        </h2>
        {step.desc && <p className="muted" style={{ margin: 0 }}>{step.desc}</p>}
      </div>
      {step.href && (
        <Link className="btn btn-accent" href={step.href}>
          {step.cta}
        </Link>
      )}
    </section>
  );
}

/** 최근 소식 다섯 개 */
function RecentNews() {
  const { roomId } = useRoom();
  const base = `/rooms/${roomId}`;
  const logs = useApi(`logs-home:${roomId}`, () => api.changeLogs(roomId, null, 5), { live: true, topic: topics.logs });
  return (
    <section aria-labelledby="news-h">
      <div className="sec-h">
        <h2 id="news-h">최근 소식</h2>
        <Link href={`${base}/news`} style={{ fontSize: 14, textDecoration: "none" }}>
          모두 보기
        </Link>
      </div>
      <div className="feed">
        {(logs.data?.items ?? []).map((it) => (
          <div key={it.logId}>
            {it.actor ? <Avatar name={it.actor.name} /> : <span className="av">착</span>}
            <span>{it.summary}</span>
            <span className="tm">{feedTime(it.createdAt)}</span>
          </div>
        ))}
        {logs.data && logs.data.items.length === 0 && <p className="muted">아직 소식이 없어요</p>}
      </div>
    </section>
  );
}

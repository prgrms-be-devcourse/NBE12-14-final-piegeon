"use client";

import Link from "next/link";
import { useEffect, useMemo, useState } from "react";
import { CategoryIcon } from "@/components/CategoryIcon";
import { NEWS_PAGE_SIZE, isCoordinated, useRoom } from "@/components/room";
import { Avatar, Faces, Loading, Notice } from "@/components/ui";
import { api, errorMessage } from "@/lib/api";
import { addDays, clockLabel, dateLabel, nowKst, remaining, todayKst } from "@/lib/format";
import { topics, useApi } from "@/lib/hooks";
import type { AgendaListItem, ChangeLogItemResponse, PlaceCandidateItem } from "@/lib/types";

// 소식 한 줄을 어떤 일로 읽었는지. 같은 사람이 같은 일을 잇달아 하면 한 줄로 묶는다
type Kind = "sched-add" | "sched-del" | "place-add" | "place-confirm" | "place-del" | "memo-add" | "memo-edit" | "memo-del" | "other";

interface Line {
  it: ChangeLogItemResponse;
  kind: Kind;
  text: React.ReactNode;
  /** 장소에 대한 소식이면 그 장소 이름, 메모 소식이면 카테고리 이름. 묶은 줄의 "구로몬 시장, 오사카성 외 2곳"에 쓴다 */
  place: string | null;
}

type Row = { type: "one"; line: Line } | { type: "group"; kind: Kind; lines: Line[] };

/** 이 시간 안에 이어진 같은 일만 한 줄로 묶는다 */
const GROUP_GAP_MINUTES = 10;

const GROUP_TEXT: Partial<Record<Kind, (count: number) => React.ReactNode>> = {
  "sched-add": (n) => (
    <>
      일정에 <b>{n}곳</b>을 넣었어요
    </>
  ),
  "sched-del": (n) => (
    <>
      일정에서 <b>{n}곳</b>을 뺐어요
    </>
  ),
  "place-add": (n) => (
    <>
      가고 싶은 곳에 <b>{n}곳</b>을 올렸어요
    </>
  ),
  "place-confirm": (n) => (
    <>
      <b>{n}곳</b>을 가기로 확정했어요
    </>
  ),
  "place-del": (n) => (
    <>
      가고 싶은 곳에서 <b>{n}곳</b>을 뺐어요
    </>
  ),
  "memo-add": (n) => (
    <>
      메모 보드에 <b>메모 {n}개</b>를 남겼어요
    </>
  ),
  "memo-edit": (n) => (
    <>
      메모 보드에서 <b>메모 {n}개</b>를 고쳤어요
    </>
  ),
  "memo-del": (n) => (
    <>
      메모 보드에서 <b>메모 {n}개</b>를 지웠어요
    </>
  ),
};

/**
 * 마지막 한글 글자의 받침 번호. 받침이 없으면 0, 한글이 하나도 없으면 null.
 * "전문 숙박시설(호텔·리조트)"처럼 괄호나 기호로 끝나는 말은 그 앞의 한글로 본다
 */
function finalOf(word: string): number | null {
  for (let i = word.length - 1; i >= 0; i--) {
    const code = word.charCodeAt(i) - 0xac00;
    if (code >= 0 && code <= 11171) return code % 28;
  }
  return null;
}

/** 받침에 따라 붙는 말을 고른다. 한글이 없으면 둘 다 적는다. 예: 은/는, 이/가, 을/를 */
function particle(word: string, withFinal: string, withoutFinal: string): string {
  const final = finalOf(word);
  if (final === null) return `${withFinal}(${withoutFinal})`;
  return final === 0 ? withoutFinal : withFinal;
}

/** "(으)로". 받침이 없거나 ㄹ 받침이면 "로" */
function direction(word: string): string {
  const final = finalOf(word);
  if (final === null) return "(으)로";
  return final === 0 || final === 8 ? "로" : "으로";
}

const objectOf = (word: string) => particle(word, "을", "를");

function dayTitle(day: string): string {
  const today = todayKst();
  if (day === today) return "오늘";
  if (day === addDays(today, -1)) return "어제";
  return dateLabel(day);
}

function minutesBetween(a: string, b: string): number {
  return Math.abs(Date.parse(`${a.slice(0, 19)}Z`) - Date.parse(`${b.slice(0, 19)}Z`)) / 60_000;
}

/**
 * 서버의 요약 문장("1일차 구로몬 시장: 추가됐어요")을 사람이 한 일로 풀어 쓴다.
 * 누가 했는지는 줄 머리에 이름으로 따로 보여서 문장에는 넣지 않는다. 모르는 모양이면 서버 문장을 그대로 쓴다.
 */
function describe(it: ChangeLogItemResponse): Line {
  const line = (kind: Kind, text: React.ReactNode, place: string | null = null): Line => ({ it, kind, text, place });
  const s = it.summary;

  if (it.entityType === "SCHEDULE_ITEM") {
    const m = /^(\d+)일차 (.+): (.+)$/.exec(s);
    if (m) {
      const [, day, name, what] = m;
      const moved = /^(\d+)일차로 옮겼어요$/.exec(what);
      if (what === "추가됐어요")
        return line(
          "sched-add",
          <>
            {day}일차에 <b>{name}</b>
            {objectOf(name)} 넣었어요
          </>,
          name,
        );
      if (what === "삭제됐어요")
        return line(
          "sched-del",
          <>
            {day}일차에서 <b>{name}</b>
            {objectOf(name)} 뺐어요
          </>,
          name,
        );
      if (what === "순서가 바뀌었어요")
        return line(
          "other",
          <>
            {day}일차 <b>{name}</b>의 순서를 바꿨어요
          </>,
          name,
        );
      if (moved)
        return line(
          "other",
          <>
            <b>{name}</b>
            {objectOf(name)} {day}일차에서 {moved[1]}일차로 옮겼어요
          </>,
          name,
        );
      // 시간이나 메모를 고친 경우: "11:00 → 15:00", "메모가 바뀌었어요", 둘 다면 쉼표로 이어져 온다
      const time = what.split(", ").find((p) => p.includes(" → "));
      const memo = what.includes("메모가 바뀌었어요");
      if (time || memo)
        return line(
          "other",
          <>
            {day}일차 <b>{name}</b>의 {time && memo ? "시간과 메모를" : time ? "시간을" : "메모를"} 고쳤어요
            {time && <span className="muted"> ({time})</span>}
          </>,
          name,
        );
    }
  }

  if (it.entityType === "PLACE_CANDIDATE") {
    const m = /^(.+): (.+)$/.exec(s);
    if (m) {
      const [, name, what] = m;
      // 조율 방은 "후보로 올라왔어요", 올리는 순간 확정되는 자유 방은 "가고 싶은 곳에 추가됐어요"로 온다
      if (what === "후보로 올라왔어요" || what === "가고 싶은 곳에 추가됐어요")
        return line(
          "place-add",
          <>
            <b>{name}</b>
            {objectOf(name)} 가고 싶은 곳에 올렸어요
          </>,
          name,
        );
      if (what === "확정됐어요")
        return line(
          "place-confirm",
          <>
            <b>{name}</b>
            {objectOf(name)} 가기로 확정했어요
          </>,
          name,
        );
      if (what === "삭제됐어요")
        return line(
          "place-del",
          <>
            <b>{name}</b>
            {objectOf(name)} 가고 싶은 곳에서 뺐어요
          </>,
          name,
        );
      // 예전 기록은 "투표 기한"으로 남아 있어서 둘 다 받는다. 화면에서는 "응답 기한"으로 부른다
      if (what === "응답 기한이 지나 미응답 처리됐어요" || what === "투표 기한이 지나 미응답 처리됐어요")
        return line(
          "other",
          <>
            <b>{name}</b>
            {particle(name, "은", "는")} 응답 기한이 지나 미응답 처리됐어요
          </>,
          name,
        );
      // 가고 싶다는 사람 수가 바뀌어 칸이 옮겨졌다: "몇 명이 좋아해요 → 다 같이 가고 싶어요"
      const stage = what.split(" → ")[1];
      if (stage)
        return line(
          "other",
          <>
            <b>{name}</b>
            {particle(name, "이", "가")} ‘{stage}’ 칸으로 옮겨졌어요
          </>,
          name,
        );
    }
  }

  if (it.entityType === "AGENDA") {
    const resolved = /^(.+) 결정: (.+)$/.exec(s);
    if (resolved)
      return line(
        "other",
        <>
          <b>{resolved[1]}</b>
          {particle(resolved[1], "은", "는")} <b>{resolved[2]}</b>
          {direction(resolved[2])} 정해졌어요
        </>,
      );
    const expired = /^(.+): 정하지 못하고 마감됐어요$/.exec(s);
    if (expired)
      return line(
        "other",
        <>
          <b>{expired[1]}</b>
          {particle(expired[1], "은", "는")} 정하지 못하고 마감됐어요
        </>,
      );
    const opened = /^(.+) 투표가 열렸어요$/.exec(s);
    if (opened && it.actor)
      return line(
        "other",
        <>
          <b>{opened[1]}</b> 투표를 열었어요
        </>,
      );
  }

  // 메모 보드: "준비물: 메모가 추가됐어요", "교통 → 교통편: 메모 카테고리 이름이 바뀌었어요"
  if (it.entityType === "MEMO") {
    const m = /^(.+): 메모가 (추가|수정|삭제)됐어요$/.exec(s);
    if (m) {
      const [, cat, what] = m;
      if (what === "추가")
        return line(
          "memo-add",
          <>
            <b>{cat}</b>에 메모를 남겼어요
          </>,
          cat,
        );
      if (what === "수정")
        return line(
          "memo-edit",
          <>
            <b>{cat}</b>의 메모를 고쳤어요
          </>,
          cat,
        );
      return line(
        "memo-del",
        <>
          <b>{cat}</b>의 메모를 지웠어요
        </>,
        cat,
      );
    }
  }
  if (it.entityType === "MEMO_CATEGORY") {
    const renamed = /^(.+) → (.+): 메모 카테고리 이름이 바뀌었어요$/.exec(s);
    if (renamed)
      return line(
        "other",
        <>
          메모 카테고리 <b>{renamed[1]}</b>의 이름을 <b>{renamed[2]}</b>
          {direction(renamed[2])} 바꿨어요
        </>,
      );
    const m = /^(.+): 메모 카테고리가 (추가|삭제)됐어요$/.exec(s);
    if (m)
      return line(
        "other",
        m[2] === "추가" ? (
          <>
            메모 보드에 <b>{m[1]}</b> 카테고리를 만들었어요
          </>
        ) : (
          <>
            메모 보드에서 <b>{m[1]}</b> 카테고리를 지웠어요
          </>
        ),
      );
  }

  if (it.entityType === "MEMBER" && it.actor) {
    if (s.endsWith("합류했어요")) return line("other", "여행방에 들어왔어요");
    if (s.endsWith("나갔어요")) return line("other", "여행방에서 나갔어요");
  }

  return line("other", s);
}

/** 같은 사람이 같은 날 잇달아 한 같은 일을 한 줄로 묶는다. lines는 새것부터 온다 */
function toRows(lines: Line[]): Row[] {
  const rows: Row[] = [];
  for (const line of lines) {
    const last = rows[rows.length - 1];
    const prev = last ? (last.type === "group" ? last.lines[last.lines.length - 1] : last.line) : null;
    const joins =
      prev !== null &&
      GROUP_TEXT[line.kind] !== undefined &&
      prev.kind === line.kind &&
      line.it.actor !== null &&
      prev.it.actor?.memberId === line.it.actor.memberId &&
      prev.it.createdAt.slice(0, 10) === line.it.createdAt.slice(0, 10) &&
      minutesBetween(prev.it.createdAt, line.it.createdAt) <= GROUP_GAP_MINUTES;
    if (joins && last.type === "group") last.lines.push(line);
    else if (joins && last.type === "one") rows[rows.length - 1] = { type: "group", kind: line.kind, lines: [last.line, line] };
    else rows.push({ type: "one", line });
  }
  return rows;
}

/** "구로몬 시장, 오사카성, 도톤보리 외 5곳" */
function placeNames(lines: Line[]): string {
  const names = [...new Set(lines.map((l) => l.place).filter((n): n is string => n !== null))];
  const shown = names.slice(0, 3).join(", ");
  const unit = lines[0]?.kind.startsWith("memo") ? "개" : "곳";
  return names.length > 3 ? `${shown} 외 ${names.length - 3}${unit}` : shown;
}

/** 내가 아직 고르지 않은 투표 하나. 선택지마다 누가 골랐는지 보여 준다 */
function VoteTodo({ item, href }: { item: AgendaListItem; href: string }) {
  const { roomId } = useRoom();
  const detail = useApi(`agenda:${roomId}:${item.agendaId}`, () => api.agenda(roomId, item.agendaId), {
    live: true,
    topic: topics.agenda(item.agendaId),
  });
  return (
    <article className="nw-tc">
      <div className="lb">
        <h3>{item.title}</h3>
        <span className="nw-due">{remaining(item.deadlineAt)}</span>
      </div>
      {detail.data && (
        <div className="nw-split">
          {detail.data.options.map((o) => (
            <span key={o.optionId}>
              <b>{o.label}</b>
              {o.voters.length > 0 && <Faces names={o.voters.map((v) => v.name)} />}
              <small>{o.voteCount === 0 ? "아직 없어요" : `${o.voteCount}명`}</small>
            </span>
          ))}
        </div>
      )}
      <div className="ft">
        <span className="small muted">
          {item.totalVoter}명 중 {item.votedCount}명이 골랐어요. 내 선택이 남았어요
        </span>
        <Link className="btn btn-accent btn-sm" href={href}>
          정하러 가기
        </Link>
      </div>
    </article>
  );
}

export default function NewsPage() {
  const { roomId, room, myMember } = useRoom();
  const base = `/rooms/${roomId}`;
  const first = useApi(`logs:${roomId}`, () => api.changeLogs(roomId, null, NEWS_PAGE_SIZE), { live: true, topic: topics.logs });
  // 자유 방에는 같이 정하기가 없어서 서버가 안건 조회를 막는다. 조율 방에서만 부른다
  const agendas = useApi(isCoordinated(room) ? `agendas:${roomId}` : null, () => api.agendas(roomId), { live: true, topic: topics.agendas });
  const board = useApi(`board:${roomId}`, () => api.placeBoard(roomId), { live: true, topic: topics.places });
  const [older, setOlder] = useState<ChangeLogItemResponse[]>([]);
  const [cursor, setCursor] = useState<number | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [opened, setOpened] = useState<Set<number>>(new Set());

  // 이 화면을 열면 여기까지 봤다고 서버에 알린다
  useEffect(() => {
    void api.seen(roomId, nowKst()).catch(() => undefined);
  }, [roomId]);

  useEffect(() => {
    if (first.data && older.length === 0) setCursor(first.data.nextCursor);
  }, [first.data, older.length]);

  const lines = useMemo(() => {
    const latest = first.data?.items ?? [];
    return [...latest, ...older.filter((o) => !latest.some((f) => f.logId === o.logId))].map(describe);
  }, [first.data, older]);

  // 날짜별로 나누고, 그 안에서 잇달아 한 같은 일을 묶는다
  const days = useMemo(() => {
    const byDay: { day: string; rows: Row[] }[] = [];
    for (const row of toRows(lines)) {
      const day = (row.type === "group" ? row.lines[0] : row.line).it.createdAt.slice(0, 10);
      const last = byDay[byDay.length - 1];
      if (last?.day === day) last.rows.push(row);
      else byDay.push({ day, rows: [row] });
    }
    return byDay;
  }, [lines]);

  const myVotes = (agendas.data?.agendas ?? []).filter((a) => a.status === "VOTING" && a.eligible && a.myOptionId === null);
  const surveyLeft = room.status === "SURVEYING" && myMember !== null && !myMember.surveySubmitted;

  // 새로 올라오거나 확정된 곳. 그 뒤에 지워진 곳은 보드에 없으니 뺀다
  const placeNews = useMemo(() => {
    const onBoard = new Map<number, PlaceCandidateItem>((board.data?.candidates ?? []).map((c) => [c.placeId, c]));
    const seen = new Set<number>();
    const news: { line: Line; place: PlaceCandidateItem }[] = [];
    for (const line of lines) {
      if (line.kind !== "place-add" && line.kind !== "place-confirm") continue;
      const place = onBoard.get(line.it.entityId);
      if (!place || seen.has(place.placeId)) continue;
      seen.add(place.placeId);
      news.push({ line, place });
      if (news.length === 3) break;
    }
    return news;
  }, [lines, board.data]);

  const deadlineIsDeparture = Boolean(room.opinionDeadlineAt?.startsWith(`${room.startDate}T00:00`));
  const surveyTodo = (
    <article className="nw-tc">
      <div className="lb">
        <h3>{room.surveyClosedAt ? "설문을 아직 안 냈어요" : "설문이 남았어요"}</h3>
        {/* 마감 뒤에는 남은 시간이 의미가 없어서 보여 주지 않는다 */}
        {!room.surveyClosedAt && room.opinionDeadlineAt && <span className="nw-due">{remaining(room.opinionDeadlineAt)}</span>}
      </div>
      <p className="muted">
        {room.surveyClosedAt
          ? "설문은 마감됐지만 지금 내도 돼요. 예산, 숙소, 하루 속도는 다시 투표할 때부터 선지에 들어가요"
          : deadlineIsDeparture
            ? "예산, 숙소, 하루 속도를 골라 주세요. 출발일 0시까지 모두 내야 같이 정하기가 열리고, 못 모이면 방이 닫혀요"
            : "예산, 숙소, 하루 속도를 골라 주세요. 모두 내면 갈린 것만 같이 정해요"}
      </p>
      <div className="ft">
        <span className="small muted">
          {room.members.length}명 중 {room.members.filter((m) => m.surveySubmitted).length}명이 냈어요
        </span>
        <Link className="btn btn-accent btn-sm" href={`${base}/survey`}>
          설문하러 가기
        </Link>
      </div>
    </article>
  );

  const toggle = (id: number) =>
    setOpened((prev) => {
      const next = new Set(prev);
      if (!next.delete(id)) next.add(id);
      return next;
    });

  return (
    <>
      <div className="head">
        <div>
          <h1>새 소식</h1>
          <p>안 본 사이 방에서 바뀐 것을 모아서 보여 줘요</p>
        </div>
      </div>
      {first.loading && <Loading />}
      {first.error && <Notice kind="err">{first.error.message}</Notice>}

      {(surveyLeft || myVotes.length > 0) && (
        <>
          <div className="nw-sh">
            <h2>내가 해야 할 것</h2>
          </div>
          <section className="nw-todo" aria-label="내가 해야 할 것">
            {/* 설문이 마감됐으면 내도 되는 일일 뿐이라 투표 뒤에 둔다 */}
            {surveyLeft && !room.surveyClosedAt && surveyTodo}
            {myVotes.map((a) => (
              // 최종 확정 투표는 일정 화면에서 동의·반대한다
              <VoteTodo key={a.agendaId} item={a} href={a.subject === "FINAL_PLAN" ? `${base}/schedule` : `${base}/vote`} />
            ))}
            {surveyLeft && room.surveyClosedAt && surveyTodo}
          </section>
        </>
      )}

      {placeNews.length > 0 && (
        <>
          <div className="nw-sh">
            <h2>장소 소식</h2>
            <Link href={`${base}/places`}>가고 싶은 곳 보기</Link>
          </div>
          <section className="nw-places" aria-label="장소 소식">
            {placeNews.map(({ line, place }) => {
              const confirmed = line.kind === "place-confirm";
              return (
                <Link key={place.placeId} className="nw-pc" href={`${base}/places`}>
                  <span className="im">
                    <CategoryIcon category={place.category?.value} />
                    <span className={confirmed ? "pill done" : "pill"}>{confirmed ? "확정" : "새로 올라옴"}</span>
                  </span>
                  <b>{place.name}</b>
                  <span className="m">
                    {confirmed
                      ? "가기로 확정됐어요. 일정에 넣을 수 있어요"
                      : `${line.it.actor?.name ?? place.suggestedBy.name}님이 올렸어요`}
                  </span>
                </Link>
              );
            })}
          </section>
        </>
      )}

      {first.data && (
        <>
          <div className="nw-sh">
            <h2>방에서 있었던 일</h2>
          </div>
          <section className="nw-feed" aria-label="방에서 있었던 일">
            {lines.length === 0 && <div className="empty">아직 소식이 없어요</div>}
            {days.map(({ day, rows }) => (
              <div key={day}>
                <div className="nw-day">{dayTitle(day)}</div>
                {rows.map((row) => {
                  const head = row.type === "group" ? row.lines[0] : row.line;
                  const id = head.it.logId;
                  const actor = head.it.actor;
                  // 마감처럼 사람이 아니라 착착이 한 일은 점 하나로 가볍게 보여 준다
                  if (!actor)
                    return (
                      <div key={id} className="nw-sys">
                        <i aria-hidden="true" />
                        <span>{head.text}</span>
                        <span className="tm">{clockLabel(head.it.createdAt)}</span>
                      </div>
                    );
                  const isOpen = opened.has(id);
                  return (
                    <div key={id} className="nw-msg">
                      <Avatar name={actor.name} size="l" />
                      <div>
                        <div className="who">
                          <b>{actor.name}</b>
                          <span>{clockLabel(head.it.createdAt)}</span>
                        </div>
                        {row.type === "one" ? (
                          <p className="tx">{head.text}</p>
                        ) : (
                          <>
                            <p className="tx">{GROUP_TEXT[row.kind]?.(row.lines.length)}</p>
                            <p className="sub">
                              {placeNames(row.lines)}
                              <button type="button" className="linkbtn" aria-expanded={isOpen} onClick={() => toggle(id)}>
                                {isOpen ? "접기" : "하나씩 보기"}
                              </button>
                            </p>
                            {isOpen && (
                              <ul className="nw-lines">
                                {row.lines.map((l) => (
                                  <li key={l.it.logId}>
                                    <span>{l.text}</span>
                                    <span className="tm">{clockLabel(l.it.createdAt)}</span>
                                  </li>
                                ))}
                              </ul>
                            )}
                          </>
                        )}
                      </div>
                    </div>
                  );
                })}
              </div>
            ))}
            {cursor && (
              <button
                type="button"
                className="btn btn-line nw-older"
                disabled={busy}
                onClick={async () => {
                  setBusy(true);
                  try {
                    const page = await api.changeLogs(roomId, cursor, NEWS_PAGE_SIZE);
                    setOlder((prev) => [...prev, ...page.items]);
                    setCursor(page.nextCursor);
                  } catch (e) {
                    setError(errorMessage(e));
                  } finally {
                    setBusy(false);
                  }
                }}
              >
                지난 소식 더 보기
              </button>
            )}
            {error && <Notice kind="err">{error}</Notice>}
          </section>
        </>
      )}
    </>
  );
}

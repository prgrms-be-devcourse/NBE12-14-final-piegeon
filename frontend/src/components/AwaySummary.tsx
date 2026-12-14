"use client";

import Link from "next/link";
import { useState } from "react";
import { useRoom } from "@/components/room";
import { api } from "@/lib/api";
import { ago, dateTimeLabel, remaining } from "@/lib/format";
import { useApi } from "@/lib/hooks";
import type { SummaryKind } from "@/lib/types";

const KIND: Record<SummaryKind, { label: string; path: string }> = {
  MEMBER_JOINED: { label: "새로 들어온 친구", path: "" },
  MEMBER_LEFT: { label: "방을 나간 친구", path: "" },
  SURVEY_CLOSED: { label: "설문 마감", path: "/survey" },
  COORDINATION_COMPLETED: { label: "조율 완료", path: "/vote" },
  AGENDA_OPENED: { label: "새로 열린 투표", path: "/vote" },
  AGENDA_RESOLVED: { label: "결정된 안건", path: "/vote" },
  AGENDA_EXPIRED: { label: "마감된 안건", path: "/vote" },
  PLACE_REGISTERED: { label: "새로 올라온 곳", path: "/places" },
  PLACE_DELETED: { label: "지워진 곳", path: "/places" },
  PLACE_STAGE_CHANGED: { label: "반응이 바뀐 곳", path: "/places" },
  PLACE_CONFIRMED: { label: "확정된 곳", path: "/places" },
  PLACE_DEADLINE_PROCESSED: { label: "응답 기한이 지난 곳", path: "/places" },
  SCHEDULE_CHANGED: { label: "일정 변경", path: "/schedule" },
  PLAN_FINALIZED: { label: "여행 계획 확정", path: "/plan" },
  MEMO_BOARD_CHANGED: { label: "메모 보드", path: "/memo" },
};

/**
 * 안 본 사이 바뀐 것. 마지막으로 확인한 뒤 다른 친구와 시스템이 바꾼 것을 종류별로 묶어, 방에 들어올 때 한 번 보여 준다.
 * 보는 동안 들어오는 소식으로 카드가 바뀌지 않도록 실시간으로 다시 부르지 않는다.
 * "다 봤어요"를 누르면 요약을 만든 시각까지 확인한 것으로 서버에 남기고 닫는다. 새 소식 화면을 열어도 같은 확인 시각이 남는다
 */
export function AwaySummary() {
  const { roomId } = useRoom();
  const base = `/rooms/${roomId}`;
  const summary = useApi(`summary:${roomId}`, () => api.summary(roomId));
  const [closed, setClosed] = useState(false);
  const [busy, setBusy] = useState(false);

  const data = summary.data;
  if (closed || !data || data.totalChanges === 0) return null;
  const { surveyNotSubmitted, unvotedAgendas } = data.needsMyAction;
  const hasAction = surveyNotSubmitted || unvotedAgendas.length > 0;

  const markSeen = async () => {
    setBusy(true);
    try {
      await api.seen(roomId, data.until);
    } catch {
      // 확인 시각을 못 남겨도 카드는 닫는다. 다음에 들어오면 다시 보인다
    }
    setClosed(true);
  };

  return (
    <section className="card away" aria-labelledby="away-h">
      <div className="stack" style={{ gap: 2 }}>
        <span className="step-kicker">{ago(data.since)}부터</span>
        <h2 id="away-h" className="h3" style={{ margin: 0 }}>
          안 본 사이 {data.totalChanges}건이 바뀌었어요
        </h2>
        <p className="small muted" style={{ margin: 0 }}>
          마지막으로 본 때: {dateTimeLabel(data.since)}
        </p>
      </div>

      {hasAction && (
        <div className="away-todo">
          <b className="small">내가 할 일</b>
          {surveyNotSubmitted && (
            <Link href={`${base}/survey`} className="away-row">
              <span>설문을 아직 안 냈어요</span>
              <span className="muted small">설문하러 가기 →</span>
            </Link>
          )}
          {unvotedAgendas.map((a) => (
            <Link key={a.agendaId} href={`${base}/vote`} className="away-row">
              <span>{a.title}</span>
              <span className="muted small">{remaining(a.deadlineAt)}</span>
            </Link>
          ))}
        </div>
      )}

      <ul className="away-groups">
        {data.groups.map((g) => (
          <li key={g.kind}>
            <details>
              <summary>
                <span>{KIND[g.kind]?.label ?? g.kind}</span>
                <span className="tag n">{g.count}건</span>
              </summary>
              <ul className="away-lines">
                {g.lines.map((line, i) => (
                  <li key={i} className="small">
                    {line}
                  </li>
                ))}
                {/* 일정 변경은 한 줄이 하루치 묶음이라 줄 수와 건수를 비교하지 않는다 */}
                {g.kind !== "SCHEDULE_CHANGED" && g.count > g.lines.length && (
                  <li className="small muted">외 {g.count - g.lines.length}건</li>
                )}
              </ul>
              <Link href={`${base}${KIND[g.kind]?.path ?? ""}`} className="small">
                보러 가기 →
              </Link>
            </details>
          </li>
        ))}
      </ul>

      <div className="row" style={{ gap: 8, justifyContent: "flex-end" }}>
        <Link href={`${base}/news`} className="btn btn-line btn-sm">
          새 소식 전체 보기
        </Link>
        <button type="button" className="btn btn-accent btn-sm" disabled={busy} onClick={() => void markSeen()}>
          다 봤어요
        </button>
      </div>
    </section>
  );
}

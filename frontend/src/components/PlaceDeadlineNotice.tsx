"use client";

import Link from "next/link";
import { useEffect, useState } from "react";
import { dateLabel, dateTimeLabel, nowKst } from "@/lib/format";
import { durationLabel, placeDeadlinePhases, placeVotingDeadline, postDeadlineRuleSentence, type PlaceDeadlinePhaseRange } from "@/lib/place-deadline";

/** 지금 한국 시각. 안내의 남은 기간이 화면을 열어 둔 사이에도 맞도록 1분마다 다시 잰다 */
export function useNowKst(intervalMs = 60_000): string {
  const [now, setNow] = useState(nowKst);
  useEffect(() => {
    const id = setInterval(() => setNow(nowKst()), intervalMs);
    return () => clearInterval(id);
  }, [intervalMs]);
  return now;
}

/** 0시는 "오전 12:00" 대신 "0시"로 쓴다. 출발 시각이 늘 0시라 이쪽이 읽기 쉽다 */
function whenLabel(value: string): string {
  return value.slice(11, 16) === "00:00" ? `${dateLabel(value.slice(0, 10))} 0시` : dateTimeLabel(value);
}

const PHASE_COPY: Record<PlaceDeadlinePhaseRange["phase"], { when: string; len: string }> = {
  MAX: { when: "출발 21일 전보다 일찍", len: "7일" },
  SCALED: { when: "출발 21일 전 ~ 18시간 전", len: "남은 시간의 1/3" },
  MIN: { when: "출발 18시간 전 ~ 6시간 전", len: "6시간" },
  DEPARTURE: { when: "출발 6시간 전부터", len: "출발일 0시까지" },
};

function ClockIcon() {
  return (
    <svg aria-hidden="true" width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round">
      <circle cx="12" cy="12" r="9" />
      <path d="M12 7v5l3 2" />
    </svg>
  );
}

/** 출발일에 맞춘 네 구간. 지금 후보가 올라오면 들어가는 칸을 강조하고, 이미 지난 칸은 흐리게 한다 */
function PhaseStrip({ startDate, now }: { startDate: string; now: string }) {
  const ranges = placeDeadlinePhases(startDate);
  return (
    <ol className="dl-phases" aria-label={`출발일 ${dateLabel(startDate)}에 따른 응답 기한 구간`}>
      {ranges.map((r) => {
        const current = (r.from === null || r.from <= now) && now < r.until;
        const past = now >= r.until;
        const copy = PHASE_COPY[r.phase];
        return (
          <li key={r.phase} aria-current={current ? "step" : undefined} className={past ? "past" : undefined}>
            {current && <span className="dl-now">지금</span>}
            <span>{copy.when}</span>
            <b className="len">{copy.len}</b>
            <span>{r.phase === "DEPARTURE" ? `${whenLabel(r.from!)}부터` : `${whenLabel(r.until)} 전까지`}</span>
          </li>
        );
      })}
    </ol>
  );
}

/**
 * 조율 방 장소 후보의 응답 기한과 미응답 처리 안내. 자유 방에는 기한이 없어서 부르는 쪽에서 조율 방일 때만 그린다.
 * - create: 방 만들기 폼. 고른 출발일로 바로 다시 계산하고, 구간 표를 펼쳐 둔다
 * - room: 장소 탭. 규칙 세 줄을 보여 주고 구간 표는 접어 둔다
 * - compact: 방 홈·초대. 지금 기한과 한 줄 요약, 자세히 보기 링크
 * memberCount: 방 인원을 알면(장소 탭) 기한 뒤 확정 조건을 실제 최소 인원으로 적는다. 1~2명 방은 "최소 2명"이 틀린 안내가 된다
 */
export function PlaceDeadlineNotice({
  startDate,
  variant,
  href,
  memberCount,
}: {
  startDate: string;
  variant: "create" | "room" | "compact";
  href?: string;
  memberCount?: number;
}) {
  const now = useNowKst();
  const est = placeVotingDeadline(startDate, now);
  const lead = variant === "create" ? "이 날짜라면 " : "";
  const duration = durationLabel(est.durationMs);

  let title: React.ReactNode;
  let sub: string;
  if (est.phase === "DEPARTED") {
    title = (
      <>
        출발 시각이 지나 새로 올라오는 후보는 <b>바로 응답이 마감</b>돼요
      </>
    );
    sub = memberCount !== undefined ? postDeadlineRuleSentence(memberCount) : "최소 2명이 응답하고, 응답한 사람 과반수가 가고 싶어하면 확정돼요";
  } else if (variant === "compact") {
    title =
      est.phase === "DEPARTURE" ? (
        <>
          지금 올라오는 후보는 <b>출발일 0시</b>까지 응답해 주세요
        </>
      ) : (
        <>
          지금 올라오는 후보는 <b>{duration}</b> 안에 응답해 주세요
        </>
      );
    sub =
      memberCount !== undefined
        ? `기한까지 응답하지 않으면 미응답 처리돼요. ${postDeadlineRuleSentence(memberCount)}`
        : "기한까지 응답하지 않으면 미응답 처리되고, 그 뒤엔 최소 2명이 응답하고 응답자 과반수가 가고 싶어하면 확정돼요";
  } else {
    title =
      est.phase === "DEPARTURE" ? (
        <>
          {lead}지금 올라오는 후보는 <b>출발일 0시</b>까지, {duration} 동안 응답을 받아요
        </>
      ) : (
        <>
          {lead}지금 올라오는 후보는 <b>{duration}</b> 동안 응답을 받아요
        </>
      );
    sub =
      est.phase === "DEPARTURE"
        ? `출발까지 6시간이 안 남아 ${whenLabel(est.deadline)}에 마감돼요`
        : `${dateTimeLabel(est.deadline)}까지`;
  }

  return (
    <section className={`dl-rule ${variant}`} aria-label="가고 싶은 곳 응답 기한과 미응답 처리 안내">
      <span className="dl-kicker">
        <ClockIcon />
        응답 기한 · 미응답 처리
      </span>
      <p className="dl-title">{title}</p>
      <p className="dl-sub small muted">{sub}</p>

      {variant !== "compact" && (
        <ul className="dl-points">
          <li>
            기한까지 <b>가고 싶어요</b>·<b>별로예요</b>를 누르지 않은 멤버는 자동으로 <b>미응답</b> 처리돼요
          </li>
          {memberCount !== undefined && memberCount <= 2 ? (
            <li>{postDeadlineRuleSentence(memberCount)}</li>
          ) : (
            <li>
              기한이 지나면 &lsquo;모두 가고 싶어요&rsquo; 대신, <b>최소 2명이 응답</b>하고 <b>미응답을 뺀 응답자 과반수</b>가 가고 싶어하면 확정할 수 있어요
            </li>
          )}
          <li>
            미응답 처리된 뒤에도 확정되기 전까지는 표시를 고르거나 바꿀 수 있어요
            {memberCount === undefined ? ". 올린 사람 혼자서는 확정할 수 없어요(멤버가 1명인 방은 예외)" : memberCount > 2 ? ". 올린 사람 혼자서는 확정할 수 없어요" : ""}
          </li>
        </ul>
      )}

      {variant === "create" && (
        <>
          <PhaseStrip startDate={startDate} now={now} />
          <p className="dl-foot">
            기한은 후보마다 올라온 때부터 따로 계산해요. 출발까지 남은 시간의 1/3(최소 6시간, 최대 7일)이고 출발일 0시를 넘지 않아요. 가고 싶은 곳은 설문과 같이
            정하기가 끝난 뒤 올릴 수 있어서, 늦게 올릴수록 기한이 짧아져요
          </p>
        </>
      )}

      {variant === "room" && (
        <details className="dl-more">
          <summary>출발일({dateLabel(startDate)})에 따른 기한 구간 보기</summary>
          <PhaseStrip startDate={startDate} now={now} />
          <p className="dl-foot">
            기한은 후보마다 올라온 때부터 따로 계산해요. 출발까지 남은 시간의 1/3(최소 6시간, 최대 7일)이고 출발일 0시를 넘지 않아요. 카드마다 남은 시간이 보여요
          </p>
        </details>
      )}

      {variant === "compact" && href && (
        <Link href={href} className="dl-link small">
          가고 싶은 곳에서 자세히 보기
        </Link>
      )}
    </section>
  );
}

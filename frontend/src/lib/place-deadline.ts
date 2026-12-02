// 조율 방 장소 후보의 응답(투표) 기한. 백엔드 PlaceCandidate.calculateVotingDeadline과 같은 계산이다.
// 출발 시각(startDate 00:00, 한국 시각)까지 남은 시간의 1/3을 [6시간, 7일]로 자르고 올린 시각에 더한 뒤, 출발 시각을 넘지 않게 한다.
// 시각은 format.ts처럼 "한국 벽시계 숫자"를 UTC 칸에 넣어 계산한다. 그래서 브라우저 시간대와 상관없다.

import { nowKst } from "@/lib/format";

const HOUR = 3_600_000;
const DAY = 24 * HOUR;
export const MIN_VOTING_MS = 6 * HOUR;
export const MAX_VOTING_MS = 7 * DAY;

/**
 * 지금 후보가 올라온다면 어느 구간인지.
 * MAX: 출발 21일 전보다 앞이라 7일, SCALED: 남은 시간의 1/3, MIN: 6시간, DEPARTURE: 출발일 0시에 마감, DEPARTED: 이미 출발 시각이 지나 바로 마감
 */
export type PlaceDeadlinePhase = "MAX" | "SCALED" | "MIN" | "DEPARTURE" | "DEPARTED";

export interface PlaceDeadlineEstimate {
  /** 마감 시각, "YYYY-MM-DDTHH:mm:ss" (한국 시각, 오프셋 없음) */
  deadline: string;
  /** 올린 때부터 마감까지 */
  durationMs: number;
  /** 출발 시각까지 남은 시간. 지났으면 0 이하 */
  remainingMs: number;
  phase: PlaceDeadlinePhase;
}

/** "YYYY-MM-DD" 또는 "YYYY-MM-DDTHH:mm(:ss)"를 한국 벽시계 숫자 그대로 epoch로 */
function epoch(value: string): number {
  const [date, time = "00:00:00"] = value.split("T");
  const [y, mo, d] = date.split("-").map(Number);
  const [h = 0, mi = 0, s = 0] = time.split(":").map(Number);
  return Date.UTC(y, mo - 1, d, h || 0, mi || 0, Math.floor(s || 0));
}

function fromEpoch(ms: number): string {
  return new Date(ms).toISOString().slice(0, 19);
}

/** 출발 시각: startDate 00:00 */
export function departureStart(startDate: string): string {
  return `${startDate}T00:00:00`;
}

/** 지금(now) 후보가 올라오면 언제 마감되는지 */
export function placeVotingDeadline(startDate: string, now: string = nowKst()): PlaceDeadlineEstimate {
  const nowMs = epoch(now);
  const departure = epoch(startDate);
  const remainingMs = departure - nowMs;
  if (remainingMs <= 0) {
    return { deadline: fromEpoch(departure), durationMs: 0, remainingMs, phase: "DEPARTED" };
  }
  const third = Math.floor(remainingMs / 3);
  const clamped = Math.min(Math.max(third, MIN_VOTING_MS), MAX_VOTING_MS);
  const capped = nowMs + clamped >= departure;
  const deadlineMs = capped ? departure : nowMs + clamped;
  const phase: PlaceDeadlinePhase = capped ? "DEPARTURE" : third >= MAX_VOTING_MS ? "MAX" : third <= MIN_VOTING_MS ? "MIN" : "SCALED";
  return { deadline: fromEpoch(deadlineMs), durationMs: deadlineMs - nowMs, remainingMs, phase };
}

export interface PlaceDeadlinePhaseRange {
  phase: Exclude<PlaceDeadlinePhase, "DEPARTED">;
  /** 이 구간이 시작하는 시각. 맨 앞 구간은 null */
  from: string | null;
  /** 이 구간이 끝나는 시각 (다음 구간 시작) */
  until: string;
}

/**
 * 출발일에 맞춘 네 구간의 경계. 21일 전(= 7일 x 3), 18시간 전(= 6시간 x 3), 6시간 전(6시간을 더하면 출발을 넘음)
 */
export function placeDeadlinePhases(startDate: string): PlaceDeadlinePhaseRange[] {
  const departure = epoch(startDate);
  const maxEnd = fromEpoch(departure - 3 * MAX_VOTING_MS);
  const minStart = fromEpoch(departure - 3 * MIN_VOTING_MS);
  const capStart = fromEpoch(departure - MIN_VOTING_MS);
  return [
    { phase: "MAX", from: null, until: maxEnd },
    { phase: "SCALED", from: maxEnd, until: minStart },
    { phase: "MIN", from: minStart, until: capStart },
    { phase: "DEPARTURE", from: capStart, until: fromEpoch(departure) },
  ];
}

/** 기간 글자: "7일", "2일 8시간", "6시간", "5시간 20분", "40분". 0인 단위는 뺀다 */
export function durationLabel(ms: number): string {
  const minutes = Math.max(0, Math.floor(ms / 60_000));
  const days = Math.floor(minutes / 1440);
  const hours = Math.floor((minutes % 1440) / 60);
  const mins = minutes % 60;
  if (days > 0) return hours > 0 ? `${days}일 ${hours}시간` : `${days}일`;
  if (hours > 0) return mins > 0 ? `${hours}시간 ${mins}분` : `${hours}시간`;
  return `${Math.max(1, mins)}분`;
}

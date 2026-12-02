/**
 * 조율 방 장소 후보의 응답(투표) 기한과 기한 뒤 확정 규칙.
 *
 * ⚠️ 백엔드와 반드시 같이 고칠 것 (화면 안내·미리 계산이 서버 판정과 어긋나면 안 된다)
 * - backend/src/main/java/world/chakchak/domain/place/entity/PlaceCandidate.java
 *   - calculateVotingDeadline  ↔ placeVotingDeadline
 *   - MIN_VOTING_DURATION (6시간) ↔ MIN_VOTING_MS
 *   - MAX_VOTING_DURATION (7일)  ↔ MAX_VOTING_MS
 *   - canConfirm · minRespondersFor (기한 뒤: 최소 응답자 수 + 응답자 과반수) ↔ postDeadlineConfirmation
 *
 * 출발 시각(startDate 00:00, 한국 시각)까지 남은 시간의 1/3을 [6시간, 7일]로 자르고 올린 시각에 더한 뒤, 출발 시각을 넘지 않게 한다.
 * 시각은 format.ts처럼 "한국 벽시계 숫자"를 UTC 칸에 넣어 계산한다. 그래서 브라우저 시간대와 상관없다.
 */

import { nowKst } from "@/lib/format";

const HOUR = 3_600_000;
const DAY = 24 * HOUR;
/** 백엔드 PlaceCandidate.MIN_VOTING_DURATION과 같은 값 */
export const MIN_VOTING_MS = 6 * HOUR;
/** 백엔드 PlaceCandidate.MAX_VOTING_DURATION과 같은 값 */
export const MAX_VOTING_MS = 7 * DAY;

/** 기한 뒤 확정에 필요한 최소 응답자 수(백엔드 PlaceCandidate.minRespondersFor). 멤버가 1명뿐인 방은 1명 */
export const MIN_POST_DEADLINE_RESPONDERS = 2;

export interface PostDeadlineConfirmation {
  /** 확정에 필요한 최소 응답자 수 = min(2, 멤버 수) */
  minResponders: number;
  /** 가고 싶어요 + 별로예요 (미응답 제외) */
  responded: number;
  /** 응답자가 minResponders 이상이고, 가고 싶어요가 응답자 과반수인지 */
  canConfirm: boolean;
  /** 응답자 수가 모자라서 확정할 수 없는지 (과반수 여부와 별개) */
  lacksResponders: boolean;
  /** 확정하려면 '가고 싶어요'가 몇 명 더 필요한지. 확정할 수 있으면 0 */
  needed: number;
}

/**
 * 기한(미응답 처리) 뒤 확정 판정. 백엔드 PlaceCandidate.canConfirm의 기한 뒤 분기와 같은 식이다.
 * - minResponders = min(2, activeMemberCount)
 * - canConfirm = activeMemberCount > 0 && responded >= minResponders && want * 2 > responded
 * - needed = max(nope - want + 1, minResponders - responded)
 */
export function postDeadlineConfirmation(want: number, nope: number, activeMemberCount: number): PostDeadlineConfirmation {
  const minResponders = Math.min(MIN_POST_DEADLINE_RESPONDERS, activeMemberCount);
  const responded = want + nope;
  const canConfirm = activeMemberCount > 0 && responded >= minResponders && want * 2 > responded;
  const needed = canConfirm ? 0 : Math.max(nope - want + 1, minResponders - responded);
  return { minResponders, responded, canConfirm, lacksResponders: responded < minResponders, needed };
}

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

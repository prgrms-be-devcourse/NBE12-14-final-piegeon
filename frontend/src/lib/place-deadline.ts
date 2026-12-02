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

import { nowKst } from "./format";
import type { PlaceStage } from "./types";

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
  /** 아직 '가고 싶어요'·'별로예요'를 누르지 않은 멤버 수 (미응답 포함) */
  nonVoters: number;
  /** 응답자가 minResponders 이상이고, 가고 싶어요가 응답자 과반수인지 */
  canConfirm: boolean;
  /** 응답자 수가 모자라서 확정할 수 없는지 (과반수 여부와 별개) */
  lacksResponders: boolean;
  /**
   * 남은 미응답·미표시 멤버가 모두 '가고 싶어요'를 눌러도 과반수가 안 되어,
   * 이미 '별로예요'를 누른 사람이 마음을 바꿔야 확정할 수 있는지
   */
  needsFlip: boolean;
  /** 확정하려면 '가고 싶어요'가 총 몇 명 더 필요한지(flipsNeeded + addsNeeded). 확정할 수 있으면 0 (정상 입력에서 activeMemberCount - want 이하) */
  needed: number;
  /** needsFlip일 때 '별로예요'에서 '가고 싶어요'로 바꿔야 하는 최소 인원. 아니면 0 (항상 nope 이하) */
  flipsNeeded: number;
  /** 미응답·미표시 멤버 중 추가로 '가고 싶어요'를 눌러야 하는 최소 인원. 확정할 수 있으면 0 (항상 nonVoters 이하) */
  addsNeeded: number;
}

/**
 * 기한(미응답 처리) 뒤 확정 판정. 백엔드 PlaceCandidate.canConfirm의 기한 뒤 분기와 같은 식이다.
 * - minResponders = min(2, activeMemberCount)
 * - canConfirm = activeMemberCount > 0 && responded >= minResponders && want * 2 > responded
 * - nonVoters = max(0, activeMemberCount - responded)
 * - neededByAdding = max(nope - want + 1, minResponders - responded)
 * - needsFlip = !canConfirm && neededByAdding > nonVoters
 *   - !needsFlip: nonVoters 중 neededByAdding명이 '가고 싶어요'를 누르면 확정 가능 (flipsNeeded = 0, addsNeeded = neededByAdding)
 *   - needsFlip: 미응답자가 '가고 싶어요'를 눌러 주는 경우까지 함께 계산해 최소 전환 인원을 구한다
 *     - flipsNeeded = ceil((nope - want + 1 - nonVoters) / 2)
 *     - addsNeeded  = max(0, nope - want + 1 - 2 * flipsNeeded, minResponders - responded)
 *     (1~2인 방과 3인 이상 방 모두 이 한 식으로 최소 (flipsNeeded, addsNeeded)가 정확히 맞아떨어진다)
 */
export function postDeadlineConfirmation(want: number, nope: number, activeMemberCount: number): PostDeadlineConfirmation {
  const safeMembers = Math.max(0, activeMemberCount);
  const minResponders = Math.min(MIN_POST_DEADLINE_RESPONDERS, safeMembers);
  const responded = want + nope;
  const nonVoters = Math.max(0, safeMembers - responded);
  const canConfirm = safeMembers > 0 && responded >= minResponders && want * 2 > responded;
  const lacksResponders = responded < minResponders;

  if (canConfirm || safeMembers === 0) {
    return { minResponders, responded, nonVoters, canConfirm, lacksResponders, needsFlip: false, needed: 0, flipsNeeded: 0, addsNeeded: 0 };
  }

  const neededByAdding = Math.max(nope - want + 1, minResponders - responded);
  const needsFlip = neededByAdding > nonVoters;

  if (!needsFlip) {
    return {
      minResponders,
      responded,
      nonVoters,
      canConfirm,
      lacksResponders,
      needsFlip: false,
      needed: neededByAdding,
      flipsNeeded: 0,
      addsNeeded: neededByAdding,
    };
  }

  const flipsNeeded = Math.ceil((nope - want + 1 - nonVoters) / 2);
  const addsNeeded = Math.max(0, nope - want + 1 - 2 * flipsNeeded, minResponders - responded);
  return {
    minResponders,
    responded,
    nonVoters,
    canConfirm,
    lacksResponders,
    needsFlip: true,
    needed: flipsNeeded + addsNeeded,
    flipsNeeded,
    addsNeeded,
  };
}

/**
 * 기한 뒤 확정 조건을 방 인원에 맞춰 한 문장으로. 최소 응답자 수가 min(2, 멤버 수)라서
 * 2명 방은 기한이 지나도 둘 다 가고 싶어해야 하고(2명 중 과반수 = 2명), 1명 방은 혼자 누르면 된다.
 * 인원을 모르면(undefined) 보통 방 기준으로 쓴다
 */
export function postDeadlineRuleSentence(memberCount?: number): string {
  if (memberCount === 1) return "혼자 쓰는 방이라 기한과 상관없이 '가고 싶어요'를 누르면 확정할 수 있어요";
  if (memberCount === 2) return "두 명뿐인 방이라 기한이 지나도 둘 다 가고 싶어해야 확정할 수 있어요";
  return "기한이 지나면 최소 2명이 응답하고 응답자 과반수가 가고 싶어할 때 확정할 수 있어요";
}

/** 장소 화면 머리말의 확정 규칙 안내 */
export function confirmRuleLead(memberCount?: number): string {
  if (memberCount === 1) return "'가고 싶어요'를 누른 곳은 확정해서 일정에 넣을 수 있어요";
  if (memberCount === 2) return "둘 다 가고 싶어하면 확정해서 일정에 넣을 수 있어요";
  return "기한 전엔 모두 가고 싶어하면, 기한이 지나면 최소 2명이 응답하고 응답자 과반수가 가고 싶어할 때 확정해서 일정에 넣을 수 있어요";
}

/** 기한 뒤 확정 가능할 때 카드·패널 꼬리표. 1~2인 방이나 전원 동의 상태에서는 '과반수' 표현을 쓰지 않는다 */
export function postDeadlineConfirmTag(memberCount?: number, stage?: PlaceStage): string {
  if (memberCount !== undefined && memberCount <= 2) return "확정 가능";
  if (stage === "FULL") return "확정 가능";
  return "과반수 확정 가능";
}

/** 기한 안내 compact 카드의 보조 설명 */
export function placeDeadlineCompactSub(memberCount?: number): string {
  return memberCount !== undefined
    ? `기한까지 응답하지 않으면 미응답 처리돼요. ${postDeadlineRuleSentence(memberCount)}`
    : "기한까지 응답하지 않으면 미응답 처리되고, 그 뒤엔 최소 2명이 응답하고 응답자 과반수가 가고 싶어하면 확정돼요";
}

/** 기한 안내 세 번째 bullet 끝의 혼자 확정 불가 덧붙임 */
export function placeDeadlineSoloSuffix(memberCount?: number): string {
  if (memberCount === undefined) return ". 올린 사람 혼자서는 확정할 수 없어요(멤버가 1명인 방은 예외)";
  return memberCount > 2 ? ". 올린 사람 혼자서는 확정할 수 없어요" : "";
}

/** 기한 전 반응 요약의 남은 인원 안내. 모두 원하면 null(아래 확정 상자가 안내) */
export function preDeadlineReactionHint(agreeCount: number, activeMemberCount: number): string | null {
  const left = activeMemberCount - agreeCount;
  if (left <= 0) return null;
  if (activeMemberCount === 1) return "'가고 싶어요'를 누르면 바로 확정할 수 있어요";
  return `모두 가고 싶어하면 확정할 수 있어요. ${left}명 남았어요`;
}

/** 기한 뒤 반응 요약의 확정 가능·필요 인원 안내 */
export function postDeadlineReactionHint(wantCount: number, nopeCount: number, activeMemberCount: number, canConfirm: boolean): string {
  const rule = postDeadlineConfirmation(wantCount, nopeCount, activeMemberCount);
  if (canConfirm) {
    if (activeMemberCount === 1) return "기한이 지났지만 '가고 싶어요'를 눌러서 바로 확정할 수 있어요";
    if (activeMemberCount === 2) return "기한이 지났지만 두 명 모두 가고 싶어해서 확정할 수 있어요";
    if (wantCount >= activeMemberCount) return "기한이 지나 미응답 처리됐어요. 모두 가고 싶어해서 확정할 수 있어요";
    return "기한이 지나 미응답 처리됐어요. 응답자 과반수가 가고 싶어해서 확정할 수 있어요";
  }
  if (activeMemberCount === 1) {
    return rule.needsFlip
      ? "기한이 지나 미응답 처리됐어요. 혼자 쓰는 방이라 '가고 싶어요'로 바꾸면 바로 확정할 수 있어요"
      : "기한이 지나 미응답 처리됐어요. 혼자 쓰는 방이라 '가고 싶어요'를 누르면 바로 확정할 수 있어요";
  }
  if (activeMemberCount === 2) {
    if (rule.needsFlip) {
      if (rule.addsNeeded > 0) {
        return "기한이 지나 미응답 처리됐어요. 두 명 모두 가고 싶어해야 해서 '별로예요'를 누른 1명이 마음을 바꾸고 나머지 1명도 '가고 싶어요'를 눌러야 확정할 수 있어요";
      }
      if (rule.flipsNeeded >= 2) {
        return "기한이 지나 미응답 처리됐어요. 두 명 모두 '가고 싶어요'로 바꿔야 확정할 수 있어요";
      }
      return "기한이 지나 미응답 처리됐어요. 두 명 모두 가고 싶어해야 해서 '별로예요'를 누른 1명이 마음을 바꿔야 확정할 수 있어요";
    }
    return rule.addsNeeded === 1
      ? "기한이 지나 미응답 처리됐어요. 두 명 모두 '가고 싶어요'를 눌러야 확정할 수 있어요. 1명 더 필요해요"
      : "기한이 지나 미응답 처리됐어요. 두 명 모두 '가고 싶어요'를 눌러야 확정할 수 있어요";
  }
  if (rule.needsFlip) {
    if (rule.addsNeeded > 0) {
      return `기한이 지나 미응답 처리됐어요. 응답자 ${rule.responded}명 중 '별로예요'가 많아 ${rule.flipsNeeded}명이 '가고 싶어요'로 바꾸고 미응답 ${rule.addsNeeded}명도 더 눌러야 확정할 수 있어요`;
    }
    return `기한이 지나 미응답 처리됐어요. 응답자 ${rule.responded}명 중 '별로예요'가 많아 ${rule.flipsNeeded}명이 '가고 싶어요'로 바꿔야 확정할 수 있어요`;
  }
  if (rule.lacksResponders) {
    return `기한이 지나 미응답 처리됐어요. 최소 ${rule.minResponders}명이 응답하고 응답자 과반수가 가고 싶어해야 확정할 수 있어요. 지금 응답 ${rule.responded}명, '가고 싶어요'가 ${rule.addsNeeded}명 더 필요해요`;
  }
  return `기한이 지나 미응답 처리됐어요. 응답자 ${rule.responded}명 중 과반수가 가고 싶어해야 확정할 수 있어요. '가고 싶어요'가 ${rule.addsNeeded}명 더 필요해요`;
}

/** 확정 가능 배너 문구 */
export function confirmReadyNotice(deadlineProcessed: boolean, stage: PlaceStage, memberCount?: number): string {
  if (memberCount === 1) return "'가고 싶어요'를 눌렀어요. 확정하면 일정에 넣을 수 있어요";
  if (deadlineProcessed && stage !== "FULL" && (memberCount === undefined || memberCount > 2)) {
    return "응답자 과반수가 가고 싶어해요. 확정하면 일정에 넣을 수 있어요";
  }
  return "모두 가고 싶어해요. 확정하면 일정에 넣을 수 있어요";
}

/** 확정 가능한 장소에서 내 '가고 싶어요'를 지우거나 바꿀 때 확인창 문구 */
export function wantChangeWarningBody({
  deadlineProcessed,
  activeMembers,
  isCancel,
  after,
}: {
  deadlineProcessed: boolean;
  activeMembers?: number;
  isCancel: boolean;
  after: PostDeadlineConfirmation | null;
}): string {
  const verb = isCancel ? "지우면" : "바꾸면";
  if (activeMembers === 1) {
    return `지금은 확정할 수 있는 곳이에요. ${verb} 다시 '가고 싶어요'를 누를 때까지 확정할 수 없어요.`;
  }
  if (!deadlineProcessed) {
    return `지금은 모두 가고 싶어하는 곳이에요. ${verb} '다 같이 가고 싶어요'에서 빠지고, 다시 모두 누를 때까지 확정할 수 없어요.`;
  }
  if (activeMembers === 2) {
    return `지금은 두 명 모두 가고 싶어해서 확정할 수 있는 곳이에요. ${verb} 다시 두 명 모두 '가고 싶어요'를 누를 때까지 확정할 수 없어요.`;
  }
  if (after?.lacksResponders) {
    return `지금은 확정할 수 있는 곳이에요. ${verb} 응답자가 ${after.minResponders}명보다 적어져서, 다시 최소 ${after.minResponders}명이 응답하고 응답자 과반수가 가고 싶어할 때까지 확정할 수 없어요.`;
  }
  return `지금은 응답자 과반수가 가고 싶어해서 확정할 수 있는 곳이에요. ${verb} 과반수가 깨져서 다시 과반수가 될 때까지 확정할 수 없어요.`;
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

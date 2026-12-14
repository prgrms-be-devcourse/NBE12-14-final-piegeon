"use client";

import { createContext, useContext, useEffect, useMemo, useRef, useState } from "react";
import { api } from "@/lib/api";
import { requestRefresh, roomTopics, topics, useApi } from "@/lib/hooks";
import type { ChangeLogItemResponse, RoomDetailResponse, RoomMemberItem, RoomType, UserResponse } from "@/lib/types";

export interface RoomContextValue {
  roomId: string;
  room: RoomDetailResponse;
  me: UserResponse;
  /** 방에서의 내 멤버. 방 상세 응답의 myMemberId로 찾는다. 방을 막 나간 직후처럼 목록에 없으면 null이다 */
  myMember: RoomMemberItem | null;
  reloadRoom: () => Promise<void>;
}

const RoomContext = createContext<RoomContextValue | null>(null);

export const RoomProvider = RoomContext.Provider;

export function useRoom(): RoomContextValue {
  const value = useContext(RoomContext);
  if (!value) throw new Error("useRoom은 방 화면 안에서만 쓴다");
  return value;
}

export const ROOM_TYPE_LABEL: Record<RoomType, string> = {
  COORDINATED: "조율 방",
  FREE: "자유 방",
};

/**
 * 조율 방인지. 설문, 같이 정하기, 장소 동의, 최종 확정은 조율 방에만 있다.
 * 자유 방은 이 API들이 409라서 부르지 않고, 대신 메모 보드를 쓴다.
 * 방 종류를 모르는 예전 응답(type 없음)은 조율 방으로 본다
 */
export function isCoordinated(room: { type?: RoomType }): boolean {
  return room.type !== "FREE";
}

// 이름으로 찾으면 같은 이름의 멤버가 둘일 때 못 찾아서, 반응·설문·선지 지우기가 모두 막혔다
export function findMyMember(room: RoomDetailResponse): RoomMemberItem | null {
  return room.members.find((m) => m.memberId === room.myMemberId) ?? null;
}

/** 새 소식 화면이 한 번에 부르는 변경 기록 수. 메뉴 배지도 같은 요청을 나눠 써서 요청이 늘지 않는다 */
export const NEWS_PAGE_SIZE = 30;

const newsSeenKey = (roomId: string) => `chakchak:news-seen:${roomId}`;

function readNewsSeen(roomId: string): number | null {
  try {
    const raw = window.localStorage.getItem(newsSeenKey(roomId));
    const value = raw === null ? NaN : Number(raw);
    return Number.isFinite(value) ? value : null;
  } catch {
    return null;
  }
}

function writeNewsSeen(roomId: string, logId: number) {
  try {
    window.localStorage.setItem(newsSeenKey(roomId), String(logId));
  } catch {
    // 저장소를 못 쓰는 브라우저에서는 이번 화면에서만 기억한다
  }
}

/** 실시간 소식(SSE) 중 화면 데이터 말고 따로 받을 것. useRoomEvents에 넘긴다 */
export interface RoomEventHandlers {
  /** 변경 기록이 남는 소식(activity). 연결이 다시 붙으면 놓친 기록이 다시 와서 같은 기록이 두 번 올 수 있다 */
  onActivity?: (item: ChangeLogItemResponse) => void;
  /** 놓친 소식을 다 돌려줄 수 없어 처음부터 다시 불러야 할 때(resync.required) */
  onResync?: () => void;
}

// 다른 멤버나 시스템이 남긴 기록인지. 내가 한 일은 배지에 세지 않는다
function byOthers(item: ChangeLogItemResponse, myMemberId: number | null): boolean {
  return item.actor === null || item.actor.memberId !== myMemberId;
}

/**
 * 새 소식 메뉴에 붙일 안 읽은 변경 기록 수. 새 소식 화면에서 마지막으로 본 기록 id를 이 브라우저에 저장해 두고, 그보다 새 기록 중
 * 다른 사람이나 시스템이 남긴 것만 센다. 내가 한 일은 세지 않는다.
 * 방에 들어올 때 최근 NEWS_PAGE_SIZE개를 한 번 부르고, 그 뒤로는 실시간 소식(activity)에 실려 온 기록으로 센다.
 * 소식마다 목록을 다시 부르면 방의 모든 화면에서 멤버 수만큼 요청이 늘어서다. 돌려준 handlers를 useRoomEvents에 넘긴다.
 * 처음 들어온 방은 지금까지의 기록을 이미 본 것으로 쳐서, 첫 방문에 배지가 가득 차지 않게 한다.
 * 처음 부른 기록이 모두 안 본 것이고 더 오래된 기록이 남아 있으면 세지 못한 기록이 더 있을 수 있어 capped가 true다
 */
export function useUnreadNews(roomId: string, myMemberId: number | null, onNewsPage: boolean) {
  // 새 소식 화면과 같은 key라 그 화면을 처음 열 때는 요청 하나를 나눠 쓴다. 실시간으로 다시 부르지 않는다
  const first = useApi(`logs:${roomId}`, () => api.changeLogs(roomId, null, NEWS_PAGE_SIZE));
  // undefined: 아직 저장소를 읽지 않음. null: 이 방의 새 소식을 본 적 없음
  const [seenId, setSeenId] = useState<number | null | undefined>(undefined);
  // 들어온 뒤 실시간 소식으로 받은 기록. logId → 다른 사람이나 시스템이 남긴 기록인지
  const [arrived, setArrived] = useState<Map<number, boolean>>(() => new Map());
  const myMemberIdRef = useRef(myMemberId);
  myMemberIdRef.current = myMemberId;
  const reloadFirst = first.reload;

  useEffect(() => {
    setSeenId(readNewsSeen(roomId));
    setArrived(new Map());
  }, [roomId]);

  const handlers = useMemo<RoomEventHandlers>(
    () => ({
      onActivity: (item) =>
        setArrived((prev) => {
          if (prev.has(item.logId)) return prev;
          const next = new Map(prev);
          next.set(item.logId, byOthers(item, myMemberIdRef.current));
          return next;
        }),
      onResync: () => void reloadFirst(),
    }),
    [reloadFirst],
  );

  const items = first.data?.items;
  const latestId = Math.max(items?.[0]?.logId ?? 0, ...arrived.keys());

  // 새 소식 화면을 보고 있으면 받은 가장 최근 기록까지 본 것으로 둔다. 처음 온 방은 처음 부른 목록이 온 뒤에 정한다
  useEffect(() => {
    if (seenId === undefined) return;
    if (seenId === null && items === undefined) return;
    if ((onNewsPage || seenId === null) && latestId > (seenId ?? -1)) {
      writeNewsSeen(roomId, latestId);
      setSeenId(latestId);
    }
  }, [items, seenId, onNewsPage, latestId, roomId]);

  if (items === undefined || seenId == null || onNewsPage) return { count: 0, capped: false, handlers };
  const inFirst = new Set(items.map((it) => it.logId));
  let count = items.filter((it) => it.logId > seenId && byOthers(it, myMemberId)).length;
  for (const [logId, others] of arrived) {
    if (others && logId > seenId && !inFirst.has(logId)) count++;
  }
  const capped = count > 0 && items.every((it) => it.logId > seenId) && first.data?.nextCursor != null;
  return { count, capped, handlers };
}

function parse<T>(e: Event): T | null {
  try {
    return JSON.parse((e as MessageEvent<string>).data) as T;
  } catch {
    return null;
  }
}

/**
 * 방의 실시간 소식(SSE)을 듣는다. 소식이 오면 화면 데이터를 다시 불러오라고 알린다.
 * 안건 하나에 대한 소식은 목록 같은 화면 공통 데이터와 그 안건의 카드만 다시 부르게 해, 카드 수만큼 요청이 늘지 않게 한다.
 * 연결이 끊기면 브라우저가 Last-Event-ID를 붙여 다시 연결한다.
 */
export function useRoomEvents(roomId: string, enabled: boolean, handlers?: RoomEventHandlers) {
  // 처리기가 바뀌어도 연결을 다시 맺지 않도록 ref로 읽는다
  const handlersRef = useRef(handlers);
  handlersRef.current = handlers;
  useEffect(() => {
    if (!enabled || typeof EventSource === "undefined") return;
    const source = new EventSource(`/api/rooms/${roomId}/events`);
    const refreshAll = () => requestRefresh();

    // 연결 종료 이벤트
    source.addEventListener("stream.replaced", () => {
      source.close();
    });

    // 데이터 갱신 이벤트
    source.addEventListener("activity", (e) => {
      const item = parse<ChangeLogItemResponse>(e);
      if (item) handlersRef.current?.onActivity?.(item);
      // 멤버 퇴장은 재연결 때 member.left 없이 이 기록으로만 오므로, 나간 멤버의 표가 빠진 모든 안건을 다시 부른다
      if (!item || item.entityType === "MEMBER") return refreshAll();
      // 자주 오는 소식은 바뀐 데이터만 다시 부른다. 일정 편집 하나에 방 정보·안건·장소까지 부르면 방 인원만큼 요청이 불어난다
      if (item.entityType === "SCHEDULE_ITEM") return requestRefresh([topics.schedule, topics.logs]);
      // 메모 보드 변경은 메모 보드와 활동 기록만 다시 부른다
      if (item.entityType === "MEMO_CATEGORY" || item.entityType === "MEMO") return requestRefresh([topics.memo, topics.logs]);
      // 장소 등록·확정은 장소 목록과, 확정 장소를 고르는 일정 화면에 보인다
      if (item.entityType === "PLACE_CANDIDATE") return requestRefresh([topics.places, topics.schedule, topics.logs]);
      // 안건의 결정·미결 마감은 그 안건 카드와 화면 공통 데이터. 설문 마감, 방 상태 등은 화면 공통 데이터만 바뀐다
      requestRefresh(item.entityType === "AGENDA" ? [...roomTopics, topics.agenda(item.entityId)] : roomTopics);
    });
    // 나간 멤버의 표가 모든 안건에서 빠지므로 전부 다시 부른다
    source.addEventListener("member.left", refreshAll);
    // 표 수, 코멘트, 설문 제출 현황, 가고 싶어요 수, 방 만료는 기록이 없는 일시 이벤트라 activity로 오지 않는다
    source.addEventListener("survey.submitted", () => requestRefresh([topics.room]));
    source.addEventListener("vote.updated", (e) => {
      const data = parse<{ agendaId: number }>(e);
      // 표 수는 안건 목록(투표한 인원)과 그 안건 카드에만 보인다
      requestRefresh(data ? [topics.agendas, topics.agenda(data.agendaId)] : undefined);
    });
    source.addEventListener("comment.created", (e) => {
      const data = parse<{ agendaId: number | null; placeId: number | null }>(e);
      if (data?.agendaId != null) requestRefresh([topics.agendaComments(data.agendaId)]);
      // 장소 코멘트 수는 보드 카드에도 보인다
      else if (data?.placeId != null) requestRefresh([topics.placeComments(data.placeId), topics.places]);
      else refreshAll();
    });
    // 가고 싶어요 수는 장소 보드(화면 공통 데이터)만 바꾸므로 안건 카드는 다시 부르지 않는다
    source.addEventListener("place.agreement_changed", () => requestRefresh([topics.places]));
    source.addEventListener("room.status_changed", refreshAll);
    source.addEventListener("resync.required", () => {
      handlersRef.current?.onResync?.();
      refreshAll();
    });
    return () => source.close();
  }, [roomId, enabled]);
}

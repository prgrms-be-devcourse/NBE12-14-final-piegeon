"use client";

import { createContext, useContext, useEffect } from "react";
import { requestRefresh, roomTopics, topics } from "@/lib/hooks";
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
export function useRoomEvents(roomId: string, enabled: boolean) {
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
    source.addEventListener("resync.required", refreshAll);
    return () => source.close();
  }, [roomId, enabled]);
}

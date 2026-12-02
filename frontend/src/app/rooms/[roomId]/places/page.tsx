"use client";

import { useEffect, useRef, useState } from "react";
import { useConfirm } from "@/components/ConfirmDialog";
import { PlaceDeadlineNotice } from "@/components/PlaceDeadlineNotice";
import { isCoordinated, useRoom } from "@/components/room";
import { Avatar, Faces, Loading, Notice } from "@/components/ui";
import { ApiError, api, errorMessage } from "@/lib/api";
import { dateTimeLabel, feedTime, nowKst, remaining, withObject } from "@/lib/format";
import { topics, useApi } from "@/lib/hooks";
import { postDeadlineConfirmation, postDeadlineRuleSentence } from "@/lib/place-deadline";
import type { PlaceCandidateItem, PlaceDetailResponse, PlaceReactionType, PlaceSearchItem, PlaceStage, RoomStatus } from "@/lib/types";

const COLUMNS: { stage: PlaceStage; title: string; desc: string }[] = [
  { stage: "COMPLEMENT", title: "한 명만 원해요", desc: "올린 사람만 가고 싶어요" },
  { stage: "PARTIAL", title: "몇 명이 좋아해요", desc: "두 명 이상 가고 싶어요" },
  { stage: "FULL", title: "다 같이 가고 싶어요", desc: "확정하면 일정에 넣을 수 있어요" },
  { stage: "CONFIRMED", title: "확정", desc: "일정에 넣을 수 있는 곳" },
];

export default function PlacesPage() {
  const { room } = useRoom();
  return isCoordinated(room) ? <CoordinatedPlaces /> : <FreePlaces />;
}

function CoordinatedPlaces() {
  const { roomId, room } = useRoom();
  const board = useApi(`board:${roomId}`, () => api.placeBoard(roomId), { live: true, topic: topics.places });
  const [selected, setSelected] = useState<number | null>(null);
  const editable = room.status === "PLANNING";
  const candidates = board.data?.candidates ?? [];
  const selectedItem = candidates.find((c) => c.placeId === selected) ?? null;
  const memberCount = board.data?.activeMemberCount;

  return (
    <>
      <div className="head">
        <div>
          <h1>가고 싶은 곳</h1>
          <p>
            {room.status === "SURVEYING" || room.status === "PLANNING"
              ? `카드를 눌러 가고 싶은지 표시하고 댓글을 남겨요. ${confirmRuleLead(memberCount)}`
              : "함께 모은 곳이에요. 카드를 눌러 누가 가고 싶어했는지와 댓글을 볼 수 있어요"}
          </p>
        </div>
        {board.data && (
          <span className="small muted">
            <b style={{ color: "var(--ink)" }}>{candidates.length}</b> / {board.data.limit}곳
          </span>
        )}
      </div>

      {/* 모든 멤버(나중에 들어온 사람 포함)가 표시를 누르는 곳이라 규칙을 가장 자세히 보여 준다 */}
      {(room.status === "SURVEYING" || room.status === "PLANNING") && <PlaceDeadlineNotice startDate={room.startDate} variant="room" memberCount={memberCount} />}

      {!editable && (
        <Notice>
          {LOCKED_REASON[room.status]}
        </Notice>
      )}
      {editable && board.data && (
        <PlaceSearch
          full={candidates.length >= board.data.limit}
          onRegistered={(placeId) => {
            void board.reload();
            if (placeId) setSelected(placeId);
          }}
        />
      )}

      {board.loading && <Loading />}
      {board.error && <Notice kind="err">{board.error.message}</Notice>}
      {board.data && (
        <div className="with-panel">
          <div className="kb grow">
            {COLUMNS.map((col) => {
              const items = candidates.filter((c) => c.stage === col.stage);
              return (
                <section key={col.stage} className="col" aria-label={col.title}>
                  <div className="col-h">
                    <span className="r">
                      <b>{col.title}</b>
                      <span className="n">{items.length}</span>
                    </span>
                    <p>{col.desc}</p>
                  </div>
                  {items.map((c) => (
                    <PlaceCard
                      key={c.placeId}
                      item={c}
                      active={selected === c.placeId}
                      showDeadline={editable}
                      memberCount={memberCount}
                      onOpen={() => setSelected(c.placeId)}
                    />
                  ))}
                </section>
              );
            })}
          </div>
          {selectedItem && (
            <PlacePanel
              key={selectedItem.placeId}
              item={selectedItem}
              memberCount={memberCount}
              onClose={() => setSelected(null)}
              onChanged={() => void board.reload()}
              onDeleted={() => {
                setSelected(null);
                void board.reload();
              }}
            />
          )}
        </div>
      )}
      {board.data && candidates.length === 0 && (
        <div className="card empty">
          <b>{EMPTY_PLACE_COPY[room.status].title}</b>
          <span>{EMPTY_PLACE_COPY[room.status].desc}</span>
        </div>
      )}
    </>
  );
}

/** 장소를 올리거나 표시를 바꿀 수 없는 단계마다 그 까닭 */
const LOCKED_REASON: Record<RoomStatus, string> = {
  SURVEYING: "같이 정하기가 끝나면 장소를 올릴 수 있어요. 지금은 둘러보고 댓글만 남길 수 있어요.",
  PLANNING: "",
  REVIEWING: "최종 확정 투표 중이라 장소를 올리거나 표시를 바꿀 수 없어요. 반대가 나와 투표가 끝나면 다시 고를 수 있어요.",
  FINALIZED: "여행이 확정돼서 장소를 올리거나 표시를 바꿀 수 없어요.",
  EXPIRED: "방이 닫혀서 장소를 올리거나 표시를 바꿀 수 없어요.",
};

/** 올라온 후보가 하나도 없을 때 방 단계별 안내 */
const EMPTY_PLACE_COPY: Record<RoomStatus, { title: string; desc: string }> = {
  SURVEYING: { title: "아직 올라온 곳이 없어요", desc: "같이 정하기가 끝나면 장소를 모아요" },
  PLANNING: { title: "아직 올라온 곳이 없어요", desc: "위에서 장소를 찾아 첫 후보를 올려 보세요" },
  REVIEWING: { title: "올라온 장소 후보가 없어요", desc: "최종 확정 투표가 끝나고 다시 일정을 짜게 되면 장소를 올릴 수 있어요" },
  FINALIZED: { title: "올라온 곳이 없어요", desc: "확정된 장소 없이 일정이 마무리됐어요" },
  EXPIRED: { title: "올라온 곳이 없어요", desc: "방이 닫혀 장소를 모을 수 없어요" },
};

/** 기한 뒤 확정 가능할 때 카드·패널 꼬리표. 1~2인 방이나 전원 동의 상태에서는 '과반수' 표현을 쓰지 않는다 */
function postDeadlineConfirmTag(memberCount?: number, stage?: PlaceStage): string {
  if (memberCount !== undefined && memberCount <= 2) return "확정 가능";
  if (stage === "FULL") return "확정 가능";
  return "과반수 확정 가능";
}

/** 머리말의 확정 규칙. 최소 응답자 수가 min(2, 멤버 수)라서 1~2명 방은 기한 전후 규칙이 사실상 같다 */
function confirmRuleLead(memberCount?: number): string {
  if (memberCount === 1) return "'가고 싶어요'를 누른 곳은 확정해서 일정에 넣을 수 있어요";
  if (memberCount === 2) return "둘 다 가고 싶어하면 확정해서 일정에 넣을 수 있어요";
  return "기한 전엔 모두 가고 싶어하면, 기한이 지나면 최소 2명이 응답하고 응답자 과반수가 가고 싶어할 때 확정해서 일정에 넣을 수 있어요";
}

// 표시 종류별 묶음. 순서대로 보여 주고, 아무도 없는 묶음은 줄을 그리지 않는다
const REACTION_GROUPS: { key: PlaceReactionType | "NONE"; label: string }[] = [
  { key: "WANT", label: "가고 싶어요" },
  { key: "NOPE", label: "별로예요" },
  { key: "ABSTAIN", label: "미응답" },
  { key: "NONE", label: "아직" },
];

/**
 * 멤버들의 표시를 한눈에 보여 준다. 맨 위에 종류별 사람 수, 그 아래에 종류마다 누가 눌렀는지 이름을 모은다.
 * 예전에는 "(0 / 2명 가고 싶어요)" 한 줄과 사람별 줄만 있어서 별로예요 수와 아직 안 누른 사람이 잘 보이지 않았다
 */
function ReactionSummary({
  detail,
  myMemberId,
  startDate,
  planning,
}: {
  detail: PlaceDetailResponse;
  myMemberId?: number;
  startDate: string;
  /** 방이 PLANNING인지. 아니면 기한·확정 안내를 띄우지 않는다(카드 꼬리표와 같은 규칙) */
  planning: boolean;
}) {
  const groups = REACTION_GROUPS.map((g) => ({
    ...g,
    members: detail.reactions.filter((r) => (r.reaction?.value ?? "NONE") === g.key),
  }));
  const showAbstain = detail.deadlineProcessedAt !== null || detail.abstainCount > 0 || groups.some((g) => g.key === "ABSTAIN" && g.members.length > 0);
  const summaryGroups = showAbstain ? groups : groups.filter((g) => g.key !== "ABSTAIN");
  const wantCount = groups.find((g) => g.key === "WANT")?.members.length ?? detail.agreeCount;
  const nopeCount = groups.find((g) => g.key === "NOPE")?.members.length ?? 0;
  const confirmed = detail.stage === "CONFIRMED";
  const processed = detail.deadlineProcessedAt !== null;
  const endsAtDeparture = Boolean(detail.votingDeadlineAt?.startsWith(`${startDate}T00:00`));

  let hint: string | null = null;
  let deadlineNote: string | null = null;
  // 최종 투표 중에는 기한이 멈췄다가 돌아올 때 늘어나고, 확정·종료된 방에서는 표시·확정을 못 하므로 안내하지 않는다
  if (planning && !confirmed) {
    if (processed) {
      // 서버 canConfirm을 따르고, 몇 명 더 필요한지·마음을 바꿔야 하는지만 같은 식으로 계산한다
      const rule = postDeadlineConfirmation(wantCount, nopeCount, detail.activeMemberCount);
      if (detail.canConfirm) {
        if (detail.activeMemberCount === 1) {
          hint = "기한이 지났지만 '가고 싶어요'를 눌러서 바로 확정할 수 있어요";
        } else if (detail.activeMemberCount === 2) {
          hint = "기한이 지났지만 두 명 모두 가고 싶어해서 확정할 수 있어요";
        } else if (wantCount >= detail.activeMemberCount) {
          hint = "기한이 지나 미응답 처리됐어요. 모두 가고 싶어해서 확정할 수 있어요";
        } else {
          hint = "기한이 지나 미응답 처리됐어요. 응답자 과반수가 가고 싶어해서 확정할 수 있어요";
        }
      } else if (detail.activeMemberCount === 1) {
        hint = rule.needsFlip
          ? "기한이 지나 미응답 처리됐어요. 혼자 쓰는 방이라 '가고 싶어요'로 바꾸면 바로 확정할 수 있어요"
          : "기한이 지나 미응답 처리됐어요. 혼자 쓰는 방이라 '가고 싶어요'를 누르면 바로 확정할 수 있어요";
      } else if (detail.activeMemberCount === 2) {
        if (rule.needsFlip) {
          if (wantCount === 1) {
            hint = "기한이 지나 미응답 처리됐어요. 두 명 모두 가고 싶어해야 해서 '별로예요'를 누른 1명이 마음을 바꿔야 확정할 수 있어요";
          } else if (rule.flipsNeeded >= 2) {
            hint = "기한이 지나 미응답 처리됐어요. 두 명 모두 '가고 싶어요'로 바꿔야 확정할 수 있어요";
          } else {
            hint =
              "기한이 지나 미응답 처리됐어요. 두 명 모두 가고 싶어해야 해서 '별로예요'를 누른 1명이 마음을 바꾸고 나머지 1명도 '가고 싶어요'를 눌러야 확정할 수 있어요";
          }
        } else {
          hint =
            rule.needed === 1
              ? "기한이 지나 미응답 처리됐어요. 두 명 모두 '가고 싶어요'를 눌러야 확정할 수 있어요. 1명 더 필요해요"
              : "기한이 지나 미응답 처리됐어요. 두 명 모두 '가고 싶어요'를 눌러야 확정할 수 있어요";
        }
      } else if (rule.needsFlip) {
        hint = `기한이 지나 미응답 처리됐어요. 응답자 ${rule.responded}명 중 '별로예요'가 많아 ${rule.flipsNeeded}명이 '가고 싶어요'로 바꿔야 확정할 수 있어요`;
      } else if (rule.lacksResponders) {
        hint = `기한이 지나 미응답 처리됐어요. 최소 ${rule.minResponders}명이 응답하고 응답자 과반수가 가고 싶어해야 확정할 수 있어요. 지금 응답 ${rule.responded}명, '가고 싶어요'가 ${rule.needed}명 더 필요해요`;
      } else {
        hint = `기한이 지나 미응답 처리됐어요. 응답자 ${rule.responded}명 중 과반수가 가고 싶어해야 확정할 수 있어요. '가고 싶어요'가 ${rule.needed}명 더 필요해요`;
      }
    } else {
      // 모두 원하면 아래 확정 상자가 알려 준다. 그 전까지만 몇 명 남았는지 적는다
      const left = detail.activeMemberCount - detail.agreeCount;
      if (left > 0) {
        hint =
          detail.activeMemberCount === 1
            ? "'가고 싶어요'를 누르면 바로 확정할 수 있어요"
            : `모두 가고 싶어하면 확정할 수 있어요. ${left}명 남았어요`;
      }
      if (detail.votingDeadlineAt) {
        const due = endsAtDeparture ? `출발일 0시(${dateTimeLabel(detail.votingDeadlineAt)})` : dateTimeLabel(detail.votingDeadlineAt);
        deadlineNote = `${due}까지 응답하지 않으면 미응답 처리돼요. ${postDeadlineRuleSentence(detail.activeMemberCount)}`;
      }
    }
  }

  return (
    <section className="stack react-box" aria-label="모두의 표시" style={{ gap: 12 }}>
      <h3 className="h3">모두의 표시</h3>
      <dl className="react-sum">
        {summaryGroups.map((g) => (
          // 0명인 칸은 흐리게, 가고 싶어요는 분홍, 나머지는 검정으로 숫자를 칠한다
          <div key={g.key} className={`react-n ${g.members.length === 0 ? "zero" : g.key.toLowerCase()}`}>
            <dt>{g.label}</dt>
            <dd>{g.members.length}명</dd>
          </div>
        ))}
      </dl>
      {hint && <p className="small react-hint">{hint}</p>}
      {deadlineNote && <p className="small muted" style={{ margin: 0 }}>{deadlineNote}</p>}
      <div className="react-groups">
        {groups
          .filter((g) => g.members.length > 0)
          .map((g) => (
            <div key={g.key} className="react-group">
              <span className="small muted react-label">{g.label}</span>
              <ul>
                {g.members.map((m) => (
                  <li key={m.memberId}>
                    <Avatar name={m.name} />
                    {m.name}
                    {m.memberId === myMemberId && <span className="muted"> (나)</span>}
                  </li>
                ))}
              </ul>
            </div>
          ))}
      </div>
    </section>
  );
}

/**
 * 자유 방의 장소. 동의 절차가 없어서 올리면 바로 확정이고, 칸반과 가고 싶어요·확정 버튼이 없다.
 * 일정에 넣은 곳은 서버가 지우지 않으므로(PLACE_IN_SCHEDULE) 몇 일차에 들어 있는지 같이 보여 준다
 */
function FreePlaces() {
  const { roomId, room, myMember } = useRoom();
  const board = useApi(`board:${roomId}`, () => api.placeBoard(roomId), { live: true, topic: topics.places });
  const schedule = useApi(`schedule:${roomId}`, () => api.schedule(roomId), { live: true, topic: topics.schedule });
  const [error, setError] = useState<string | null>(null);
  const [busyId, setBusyId] = useState<number | null>(null);
  const { confirm, dialog } = useConfirm();
  const editable = room.status === "PLANNING";
  const places = board.data?.candidates ?? [];

  // 장소마다 들어 있는 일차. 한 장소를 여러 날에 넣을 수 있다
  const daysOf = new Map<number, number[]>();
  for (const d of schedule.data?.days ?? []) {
    for (const it of d.items) {
      const list = daysOf.get(it.placeId) ?? [];
      if (!list.includes(d.dayIndex)) list.push(d.dayIndex);
      daysOf.set(it.placeId, list);
    }
  }

  async function remove(item: PlaceCandidateItem) {
    const inDays = daysOf.get(item.placeId);
    if (inDays) {
      setError(`${withObject(item.name)} 지우려면 일정 ${inDays.join(", ")}일차에서 먼저 빼 주세요.`);
      return;
    }
    const others = item.suggestedBy.memberId !== myMember?.memberId;
    const ok = await confirm({
      title: `${withObject(item.name)} 지울까요?`,
      body: "다시 올리면 일정에 넣을 수 있어요.",
      notes: others ? [`${item.suggestedBy.name}님이 올린 곳이에요.`] : undefined,
      confirmLabel: "지우기",
    });
    if (!ok) return;
    setBusyId(item.placeId);
    setError(null);
    try {
      await api.deletePlace(roomId, item.placeId);
      void board.reload();
    } catch (e) {
      // 확인창을 띄운 사이 다른 멤버가 일정에 넣었을 수 있다
      if (e instanceof ApiError && e.code === "PLACE_IN_SCHEDULE") {
        setError(`${withObject(item.name)} 누군가 방금 일정에 넣었어요. 일정에서 먼저 빼야 지울 수 있어요.`);
        void schedule.reload();
      } else {
        setError(errorMessage(e));
      }
    } finally {
      setBusyId(null);
    }
  }

  return (
    <>
      <div className="head">
        <div>
          <h1>가고 싶은 곳</h1>
          <p>Google 지도에서 찾아 올리면 바로 일정에 넣을 수 있어요. 일정에 넣지 않은 곳은 언제든 지울 수 있어요</p>
        </div>
        {board.data && (
          <span className="small muted">
            <b style={{ color: "var(--ink)" }}>{places.length}</b> / {board.data.limit}곳
          </span>
        )}
      </div>

      {editable && board.data && (
        <PlaceSearch
          full={places.length >= board.data.limit}
          fullHint="꽉 찼어요. 안 갈 곳을 지우면 더 올릴 수 있어요"
          onRegistered={() => void board.reload()}
        />
      )}

      {board.loading && <Loading />}
      {board.error && <Notice kind="err">{board.error.message}</Notice>}
      {error && (
        <div className="notice err" role="alert" style={{ display: "flex", gap: 12, alignItems: "center", justifyContent: "space-between" }}>
          <span>{error}</span>
          <button type="button" className="notice-close" onClick={() => setError(null)}>
            닫기
          </button>
        </div>
      )}

      {board.data && places.length > 0 && (
        <ul className="placegrid" aria-label="올린 곳">
          {places.map((c) => {
            const inDays = daysOf.get(c.placeId);
            return (
              <li key={c.placeId} className="card placeitem">
                <span className="stack" style={{ gap: 2 }}>
                  <b className="nm">{c.name}</b>
                  <span className="small muted">
                    {c.category ? `${c.category.label}, ` : ""}
                    {c.address}
                  </span>
                </span>
                <span className="row small" style={{ justifyContent: "space-between", marginTop: "auto" }}>
                  <span className="muted">
                    {c.suggestedBy.name}님이 올렸어요
                    {inDays && (
                      <>
                        {" · "}
                        <span style={{ color: "var(--accent)" }}>{inDays.join(", ")}일차</span>
                      </>
                    )}
                  </span>
                  {editable && (
                    // 일정에 들어 있는 곳은 서버가 지우지 않는다(PLACE_IN_SCHEDULE). 누르기 전에 알 수 있게 버튼을 흐리게 막고 밑에 이유를 적는다
                    <button
                      type="button"
                      className="btn btn-ghost btn-sm place-del"
                      disabled={busyId === c.placeId || Boolean(inDays)}
                      onClick={() => void remove(c)}
                      aria-label={`${c.name} 지우기`}
                    >
                      지우기
                    </button>
                  )}
                </span>
                {/* 안내가 없는 카드도 같은 높이의 빈 줄을 두어, 한 줄에 놓인 카드끼리 '올렸어요' 줄 높이가 맞게 한다 */}
                {editable && (
                  <span className="small muted place-del-hint" aria-hidden={inDays ? undefined : true} style={inDays ? undefined : { visibility: "hidden" }}>
                    일정에서 빼면 지울 수 있어요
                  </span>
                )}
              </li>
            );
          })}
        </ul>
      )}
      {board.data && places.length === 0 && (
        <div className="card empty">
          <b>아직 올린 곳이 없어요</b>
          <span>{editable ? "위에서 장소를 찾아 올리면 바로 일정에 넣을 수 있어요" : "방이 닫혀 장소를 올릴 수 없어요"}</span>
        </div>
      )}
      {dialog}
    </>
  );
}

/**
 * 후보의 응답 기한까지 남은 시간. 카드와 자세히 보기에서 같은 모양으로 쓴다.
 * 평소엔 회색 테두리(tag n), 6시간이 안 남으면 accent(tag)로 바꿔 서두르게 한다
 */
function DeadlineTag({ deadline }: { deadline: string }) {
  const urgent = kstEpochDiff(deadline) < 6 * 3_600_000;
  return (
    <span className={urgent ? "tag" : "tag n"} title={`${dateTimeLabel(deadline)}까지 응답하지 않으면 미응답 처리돼요`}>
      {remaining(deadline)}
    </span>
  );
}

/** 지금부터 한국 시각 value까지 남은 ms */
function kstEpochDiff(value: string): number {
  return Date.parse(`${value.slice(0, 19)}Z`) - Date.parse(`${nowKst()}Z`);
}

/**
 * showDeadline: 기한 꼬리표는 방이 PLANNING일 때만 보인다. 최종 투표(REVIEWING) 중에는 기한이 멈췄다가 돌아올 때 늘어나고,
 * 확정·종료된 방에서는 더 이상 표시·확정을 할 수 없어서 남은 시간이나 "과반수 확정 가능"이 틀린 안내가 된다
 */
function PlaceCard({
  item,
  active,
  showDeadline,
  memberCount,
  onOpen,
}: {
  item: PlaceCandidateItem;
  active: boolean;
  showDeadline: boolean;
  memberCount?: number;
  onOpen: () => void;
}) {
  return (
    <button type="button" className="pcard" aria-current={active} onClick={onOpen} aria-label={`${item.name} 자세히 보기`}>
      {item.stage === "CONFIRMED" && <span className="stamp" aria-hidden="true">확정</span>}
      <span className="stack" style={{ gap: 2, paddingRight: item.stage === "CONFIRMED" ? 40 : 0 }}>
        <span className="nm">{item.name}</span>
        <span className="meta">{item.address}</span>
      </span>
      {showDeadline && item.stage !== "CONFIRMED" && (item.deadlineProcessedAt || item.votingDeadlineAt) && (
        <span className="row" style={{ gap: 6 }}>
          {item.deadlineProcessedAt ? (
            <span className={item.canConfirm ? "tag ok" : "tag n"}>
              {item.canConfirm ? postDeadlineConfirmTag(memberCount, item.stage) : "기한 지남"}
            </span>
          ) : (
            item.votingDeadlineAt && <DeadlineTag deadline={item.votingDeadlineAt} />
          )}
        </span>
      )}
      <span className="who">
        {item.agreedBy.length > 0 && <Faces names={item.agreedBy.map((m) => m.name)} />}
        <span>
          {item.agreeCount}명 가고 싶어요
          {item.nopeCount > 0 && `, ${item.nopeCount}명 별로예요`}
          {item.abstainCount > 0 && `, ${item.abstainCount}명 미응답`}
        </span>
      </span>
      <span className="small muted">{item.suggestedBy.name}님이 올렸어요</span>
    </button>
  );
}

function ExternalIcon() {
  return (
    <svg width="14" height="14" viewBox="0 0 16 16" fill="none" stroke="currentColor" strokeWidth="1.6" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
      <path d="M9.5 2.5h4v4" />
      <path d="M13.5 2.5 7.5 8.5" />
      <path d="M12 9.5v3a1 1 0 0 1-1 1H3.5a1 1 0 0 1-1-1V5a1 1 0 0 1 1-1h3" />
    </svg>
  );
}

function PinIcon() {
  return (
    <svg width="18" height="18" viewBox="0 0 20 20" fill="none" stroke="currentColor" strokeWidth="1.6" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
      <path d="M10 18s6-5.2 6-10a6 6 0 0 0-12 0c0 4.8 6 10 6 10Z" />
      <circle cx="10" cy="8" r="2.2" />
    </svg>
  );
}

function PlaceSearch({
  full,
  fullHint = "후보가 꽉 찼어요. 한 명만 원하는 곳을 정리하면 더 올릴 수 있어요",
  onRegistered,
}: {
  full: boolean;
  /** 꽉 찼을 때의 안내. 조율 방이 아니면 정리할 곳이 다르다 */
  fullHint?: string;
  /** 새로 올렸거나 이미 올라와 있던 곳의 id. 서버가 알려 주지 않으면 없다 */
  onRegistered: (placeId?: number) => void;
}) {
  const { roomId } = useRoom();
  const [query, setQuery] = useState("");
  const [results, setResults] = useState<PlaceSearchItem[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  async function search(e: React.FormEvent) {
    e.preventDefault();
    const q = query.trim();
    if (q.length < 2) return setError("두 글자 이상 넣어 주세요.");
    setBusy(true);
    setError(null);
    try {
      setResults((await api.searchPlaces(roomId, q)).places);
    } catch (err) {
      setError(errorMessage(err));
    } finally {
      setBusy(false);
    }
  }

  async function register(p: PlaceSearchItem) {
    setBusy(true);
    setError(null);
    try {
      const created = await api.registerPlace(roomId, p.googlePlaceId);
      setResults(null);
      setQuery("");
      onRegistered(created.placeId);
    } catch (err) {
      if (err instanceof ApiError && err.code === "PLACE_ALREADY_REGISTERED") {
        // 검색한 뒤 다른 친구가 먼저 올린 경우다. 보드를 다시 불러오고, 결과 버튼도 '이미 올라왔어요'로 막는다
        const data = err.data as { placeId?: number } | undefined;
        setResults((prev) => prev?.map((r) => (r.googlePlaceId === p.googlePlaceId ? { ...r, alreadyRegistered: true } : r)) ?? null);
        onRegistered(data?.placeId);
      }
      setError(errorMessage(err));
    } finally {
      setBusy(false);
    }
  }

  return (
    <section className="card" aria-label="장소 찾기" style={{ gap: 10 }}>
      <form className="row" style={{ flexWrap: "nowrap" }} onSubmit={search}>
        <label htmlFor="q" className="sr-only">
          장소 찾기
        </label>
        <input id="q" className="in grow" placeholder="Google 지도에서 장소 찾기 (예: 구로몬 시장)" maxLength={50} value={query} onChange={(e) => setQuery(e.target.value)} />
        <button type="submit" className="btn btn-accent" disabled={busy || full}>
          찾기
        </button>
      </form>
      {full && <p className="small muted">{fullHint}</p>}
      {error && <Notice kind="err">{error}</Notice>}
      {results && (
        <ul className="stack" style={{ listStyle: "none", margin: 0, padding: 0, gap: 6 }}>
          {results.length === 0 && <li className="muted">찾은 곳이 없어요. 다른 이름으로 찾아 보세요</li>}
          {results.map((p) => (
            <li key={p.googlePlaceId} className="place-search-item">
              <span className="place-search-info">
                <span className="place-search-name">
                  <b>{p.name}</b>
                  {p.placeTypeLabel && <span className="place-type-tag">{p.placeTypeLabel}</span>}
                </span>
                <span className="small muted">{p.address}</span>
              </span>
              <span className="place-search-actions">
                {p.googleMapsUrl && (
                  <a
                    href={p.googleMapsUrl}
                    target="_blank"
                    rel="noopener noreferrer"
                    className="btn btn-ghost btn-sm place-map-link"
                    aria-label={`지도에서 보기, ${p.name}`}
                  >
                    지도에서 보기
                    <ExternalIcon />
                  </a>
                )}
                <button type="button" className="btn btn-line btn-sm" disabled={busy || p.alreadyRegistered || full} onClick={() => register(p)}>
                  {p.alreadyRegistered ? "이미 올라왔어요" : "올리기"}
                </button>
              </span>
            </li>
          ))}
        </ul>
      )}
    </section>
  );
}

function PlacePanel({
  item,
  memberCount,
  onClose,
  onChanged,
  onDeleted,
}: {
  item: PlaceCandidateItem;
  memberCount?: number;
  onClose: () => void;
  onChanged: () => void;
  onDeleted: () => void;
}) {
  const { roomId, room, myMember } = useRoom();
  // 보드가 바뀌면(표시 수, 단계, 마감 처리 여부, 기한) 상세도 다시 불러온다. 기한은 최종 투표 반대로 돌아올 때 늘어난다
  const detail = useApi(
    `place:${roomId}:${item.placeId}:${item.agreeCount}:${item.nopeCount}:${item.abstainCount}:${item.stage}:${item.deadlineProcessedAt ?? ""}:${item.votingDeadlineAt ?? ""}:${item.canConfirm}`,
    () => api.place(roomId, item.placeId),
  );
  const comments = useApi(`place-comments:${roomId}:${item.placeId}`, () => api.placeComments(roomId, item.placeId), {
    live: true,
    topic: topics.placeComments(item.placeId),
  });
  const [body, setBody] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const { confirm, dialog } = useConfirm();
  const panelRef = useRef<HTMLElement>(null);
  const scrolledAfterLoad = useRef(false);
  const detailLoaded = detail.data !== undefined;

  // 휴대폰에서는 패널이 칸반 아래에 열려 화면 밖에 있다. 카드를 눌렀는데 아무 일 없는 것처럼 보이지 않게 패널로 내려 준다.
  // 상세를 받기 전엔 패널이 짧아 끝까지 못 내려가므로 처음 받은 뒤 한 번만 더 맞춘다(표시가 바뀌어 다시 불러올 때는 움직이지 않는다)
  useEffect(() => {
    if (scrolledAfterLoad.current || !window.matchMedia("(max-width: 860px)").matches) return;
    if (detailLoaded) scrolledAfterLoad.current = true;
    const smooth = !window.matchMedia("(prefers-reduced-motion: reduce)").matches;
    panelRef.current?.scrollIntoView({ behavior: smooth ? "smooth" : "auto", block: "start" });
  }, [detailLoaded]);

  const d: PlaceDetailResponse | undefined = detail.data;
  const stage = d?.stage ?? item.stage;
  const confirmed = stage === "CONFIRMED";
  const canConfirm = d?.canConfirm ?? item.canConfirm;
  const deadlineProcessedAt = d?.deadlineProcessedAt ?? item.deadlineProcessedAt;
  const votingDeadlineAt = d?.votingDeadlineAt ?? item.votingDeadlineAt;
  const editable = room.status === "PLANNING" && !confirmed;
  const canComment = room.status === "SURVEYING" || room.status === "PLANNING" || room.status === "REVIEWING";
  const mine = d?.reactions.find((r) => r.memberId === myMember?.memberId)?.reaction?.value ?? null;

  async function run<T>(action: () => Promise<T>, after?: (result: T) => void) {
    setBusy(true);
    setError(null);
    try {
      const result = await action();
      after?.(result);
    } catch (e) {
      setError(errorMessage(e));
    } finally {
      setBusy(false);
    }
  }

  async function react(value: "WANT" | "NOPE") {
    // 이미 확정할 수 있는 곳에서 내 '가고 싶어요'를 지우거나 바꾸면 확정할 수 없게 될 수 있다
    if (canConfirm && mine === "WANT") {
      const isCancel = value === "WANT";
      const wantCount = d ? d.reactions.filter((r) => r.reaction?.value === "WANT").length : item.agreeCount;
      const nopeCount = d ? d.reactions.filter((r) => r.reaction?.value === "NOPE").length : item.nopeCount;
      // 기한 뒤에는 바꾼 뒤의 수로 다시 판정한다. 응답자가 최소 인원보다 적어지거나(예: 가고 싶어요 2·별로예요 0에서 지우기) 과반수가 깨지면 경고한다
      const after = d && deadlineProcessedAt ? postDeadlineConfirmation(wantCount - 1, isCancel ? nopeCount : nopeCount + 1, d.activeMemberCount) : null;
      const losesConfirmability = deadlineProcessedAt ? (after ? !after.canConfirm : true) : true;
      const activeMembers = d?.activeMemberCount ?? memberCount;
      const postDeadlineBody =
        activeMembers === 1
          ? `지금은 확정할 수 있는 곳이에요. ${isCancel ? "지우면" : "바꾸면"} 다시 '가고 싶어요'를 누를 때까지 확정할 수 없어요.`
          : activeMembers === 2
            ? `지금은 두 명 모두 가고 싶어해서 확정할 수 있는 곳이에요. ${isCancel ? "지우면" : "바꾸면"} 다시 두 명 모두 '가고 싶어요'를 누를 때까지 확정할 수 없어요.`
            : after?.lacksResponders
              ? `지금은 확정할 수 있는 곳이에요. ${isCancel ? "지우면" : "바꾸면"} 응답자가 ${after.minResponders}명보다 적어져서, 다시 최소 ${after.minResponders}명이 응답하고 응답자 과반수가 가고 싶어할 때까지 확정할 수 없어요.`
              : `지금은 응답자 과반수가 가고 싶어해서 확정할 수 있는 곳이에요. ${isCancel ? "지우면" : "바꾸면"} 과반수가 깨져서 다시 과반수가 될 때까지 확정할 수 없어요.`;
      const preDeadlineBody =
        activeMembers === 1
          ? `지금은 확정할 수 있는 곳이에요. ${isCancel ? "지우면" : "바꾸면"} 다시 '가고 싶어요'를 누를 때까지 확정할 수 없어요.`
          : `지금은 모두 가고 싶어하는 곳이에요. ${isCancel ? "지우면" : "바꾸면"} '다 같이 가고 싶어요'에서 빠지고, 다시 모두 누를 때까지 확정할 수 없어요.`;
      if (
        losesConfirmability &&
        !(await confirm({
          title: isCancel ? "'가고 싶어요'를 지울까요?" : "'별로예요'로 바꿀까요?",
          body: deadlineProcessedAt ? postDeadlineBody : preDeadlineBody,
          confirmLabel: isCancel ? "지우기" : "바꾸기",
        }))
      ) {
        return;
      }
    }
    // ABSTAIN은 토글 취소 대상이 아니라 새 표시(WANT/NOPE)로 바로 덮어쓴다
    void run(
      () => (mine === value ? api.cancelReaction(roomId, item.placeId) : api.react(roomId, item.placeId, value)),
      (next) => {
        detail.setData(next);
        onChanged();
      },
    );
  }

  const stageTitle = COLUMNS.find((c) => c.stage === stage)?.title;
  const commentList = comments.data?.comments ?? [];

  return (
    <aside ref={panelRef} className="panel" aria-label="장소 자세히 보기">
      <div className="p-top">
        <div className="row" style={{ gap: 6 }}>
          <span className={confirmed ? "tag ok" : "tag"}>{stageTitle}</span>
          {/* 카드와 같은 규칙: 기한 꼬리표는 PLANNING에서 아직 확정 안 된 후보에만 (editable) */}
          {editable && deadlineProcessedAt && (
            <span className={canConfirm ? "tag ok" : "tag n"}>
              {canConfirm ? postDeadlineConfirmTag(d?.activeMemberCount ?? memberCount, stage) : "기한 지남"}
            </span>
          )}
          {editable && !deadlineProcessedAt && votingDeadlineAt && <DeadlineTag deadline={votingDeadlineAt} />}
        </div>
        <button type="button" className="btn btn-ghost" onClick={onClose} aria-label="닫기">
          닫기
        </button>
      </div>
      <div className="p-body">
        <div className="stack" style={{ gap: 4 }}>
          <h2 className="h2">{item.name}</h2>
          <p className="small muted">
            {d?.category ? `${d.category.label}, ` : ""}
            {item.address}
          </p>
          <p className="small muted">{item.suggestedBy.name}님이 올렸어요</p>
        </div>
        {d?.googleMapsUrl && (
          <a href={d.googleMapsUrl} target="_blank" rel="noopener noreferrer" className="place-map-card">
            <PinIcon />
            <span className="grow">Google 지도에서 사진·리뷰 보기</span>
            <ExternalIcon />
          </a>
        )}

        {editable && (
          <section className="stack" aria-label="내 표시" style={{ gap: 8 }}>
            <h3 className="h3">나는 여기</h3>
            <div className="row">
              <button type="button" className="chip" aria-pressed={mine === "WANT"} disabled={busy || !myMember} onClick={() => void react("WANT")}>
                가고 싶어요
              </button>
              <button type="button" className="chip" aria-pressed={mine === "NOPE"} disabled={busy || !myMember} onClick={() => void react("NOPE")}>
                별로예요
              </button>
            </div>
            {mine === "ABSTAIN" ? (
              <span className="small muted">기한이 지나 미응답 처리됐어요. 지금도 가고 싶어요·별로예요를 고를 수 있어요</span>
            ) : (
              mine && <span className="small muted">한 번 더 누르면 표시를 지워요</span>
            )}
          </section>
        )}

        {d && <ReactionSummary detail={d} myMemberId={myMember?.memberId} startDate={room.startDate} planning={room.status === "PLANNING"} />}

        {room.status === "PLANNING" && !confirmed && canConfirm && (
          <div className="notice ok stack" style={{ gap: 8 }}>
            <span>
              {deadlineProcessedAt && stage !== "FULL"
                ? "응답자 과반수가 가고 싶어해요. 확정하면 일정에 넣을 수 있어요"
                : (d?.activeMemberCount ?? memberCount) === 1
                  ? "'가고 싶어요'를 눌렀어요. 확정하면 일정에 넣을 수 있어요"
                  : "모두 가고 싶어해요. 확정하면 일정에 넣을 수 있어요"}
            </span>
            <button
              type="button"
              className="btn btn-accent"
              disabled={busy}
              onClick={async () => {
                // 확정을 되돌리는 API가 없고, 확정된 곳은 표시를 바꾸거나 지울 수 없다
                const ok = await confirm({
                  title: `${withObject(item.name)} 확정할까요?`,
                  body: "확정하면 일정에 넣을 수 있어요.",
                  notes: ["확정은 되돌릴 수 없어요. 확정한 뒤에는 표시를 바꾸거나 후보에서 지울 수 없어요."],
                  confirmLabel: "확정하기",
                });
                if (!ok) return;
                void run(() => api.confirmPlace(roomId, item.placeId), onChanged);
              }}
            >
              확정하기
            </button>
          </div>
        )}
        {confirmed && <Notice kind="ok">확정된 곳이에요. 일정에서 원하는 날에 넣어요</Notice>}

        {error && <Notice kind="err">{error}</Notice>}

        <section className="stack" aria-label="댓글" style={{ gap: 10 }}>
          <h3 className="h3">댓글 {commentList.length}</h3>
          {comments.data && commentList.length === 0 && <p className="small muted">아직 댓글이 없어요. 첫 댓글을 남겨 보세요</p>}
          {commentList.map((c) => (
            <div key={c.commentId} className="cmt">
              <Avatar name={c.name} />
              <div className="bub">
                <div className="h">
                  <b>{c.name}</b>
                  {feedTime(c.createdAt)}
                </div>
                <p>{c.body}</p>
              </div>
            </div>
          ))}
        </section>

        {editable && (
          <button
            type="button"
            className="btn btn-danger btn-sm"
            style={{ alignSelf: "flex-start" }}
            disabled={busy}
            onClick={async () => {
              // 방 멤버 누구나 지울 수 있어서, 다른 친구가 올린 곳이면 그 사실을 같이 알린다
              const others = item.suggestedBy.memberId !== myMember?.memberId;
              const ok = await confirm({
                title: `${withObject(item.name)} 후보에서 지울까요?`,
                body: "친구들이 남긴 표시와 댓글도 함께 지워져요.",
                notes: others ? [`${item.suggestedBy.name}님이 올린 곳이에요.`] : undefined,
                confirmLabel: "지우기",
              });
              if (!ok) return;
              void run(() => api.deletePlace(roomId, item.placeId), onDeleted);
            }}
          >
            후보에서 지우기
          </button>
        )}
      </div>
      {canComment && (
        <form
          className="p-foot"
          onSubmit={(e) => {
            e.preventDefault();
            if (!body.trim()) return;
            void run(
              () => api.addPlaceComment(roomId, item.placeId, body.trim()),
              (c) => {
                comments.setData({ comments: [...commentList, c] });
                setBody("");
              },
            );
          }}
        >
          <label htmlFor="cmt-in" className="sr-only">
            댓글 쓰기
          </label>
          <input id="cmt-in" className="in grow" maxLength={500} placeholder="댓글 쓰기" value={body} onChange={(e) => setBody(e.target.value)} />
          <button type="submit" className="btn btn-accent" disabled={busy || !body.trim()}>
            남기기
          </button>
        </form>
      )}
      {dialog}
    </aside>
  );
}

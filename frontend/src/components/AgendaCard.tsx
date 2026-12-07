"use client";

import { useEffect, useState } from "react";
import { useConfirm } from "@/components/ConfirmDialog";
import { useRoom } from "@/components/room";
import { Avatar, Faces, Notice } from "@/components/ui";
import { ApiError, api, errorMessage } from "@/lib/api";
import { addDays, budgetHint, dateTimeLabel, feedTime, formatDigits, nowKst, parseDigits, remaining, withObject, won } from "@/lib/format";
import { requestRefresh, roomTopics, topics, useApi } from "@/lib/hooks";
import type { AgendaDetailResponse, AgendaListItem, CommentResponse } from "@/lib/types";

const BUDGET_MAX = 99_999_999;
// 서버(AgendaItem.VOTING_DAYS)와 같다. 다음 회차는 지금부터 7일 뒤에 마감하고, 출발일 0시보다 늦으면 출발일 0시로 줄인다
const NEXT_ROUND_VOTING_DAYS = 7;

/** 다음 회차를 지금 열면 언제 마감되는지. 서버가 정하는 값을 미리 보여 주려고 같은 규칙으로 계산한다 */
function nextRoundDeadline(startDate: string): string {
  const now = nowKst();
  const candidate = `${addDays(now.slice(0, 10), NEXT_ROUND_VOTING_DAYS)}T${now.slice(11)}`;
  const departure = `${startDate}T00:00:00`;
  return candidate < departure ? candidate : departure;
}

/** 선지 이름 뒤에 을/를을 붙인다. "전문 숙박시설(호텔·리조트)"처럼 괄호로 끝나면 괄호 앞 낱말의 받침을 본다 */
function labelWithObject(label: string): string {
  const head = label.replace(/\s*\([^)]*\)$/, "") || label;
  return label + withObject(head).slice(head.length);
}

/**
 * 안건 하나: 선택지별 표와 투표한 사람, 투표, 예산 선지 추가·삭제, 다음 회차, 댓글
 *
 * @param latestRound 같은 주제(자유 안건은 같은 제목)의 가장 최근 회차. 이 카드보다 크면 이미 다음 회차가 열린 지난 회차다
 */
export function AgendaCard({ item, latestRound }: { item: AgendaListItem; latestRound?: number }) {
  const { roomId, room, myMember } = useRoom();
  // 다른 멤버가 선지를 추가·삭제하면 표 수가 그대로라 실시간 신호(vote.updated)로 다시 불러온다. 이 안건의 신호에만 반응한다
  const detail = useApi(`agenda:${roomId}:${item.agendaId}`, () => api.agenda(roomId, item.agendaId), {
    live: true,
    topic: topics.agenda(item.agendaId),
  });
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [rejectOpen, setRejectOpen] = useState(false);
  const [rejectReason, setRejectReason] = useState("");
  const [amount, setAmount] = useState("");
  const { confirm, dialog, cancel } = useConfirm();

  const a: AgendaDetailResponse | undefined = detail.data;
  const isFinal = item.subject === "FINAL_PLAN";
  const isCustom = item.subject === "CUSTOM";
  // 자유 안건은 일정을 짜는 중(PLANNING)에도 투표하고 다음 회차를 열 수 있다
  const roomAllowsVote =
    room.status === "SURVEYING" || room.status === "REVIEWING" || (isCustom && room.status === "PLANNING");
  const roomAllowsReopen = room.status === "SURVEYING" || (isCustom && room.status === "PLANNING");
  const canVote = Boolean(a && a.status === "VOTING" && a.eligible && roomAllowsVote);
  const reopened = latestRound !== undefined && latestRound > item.round;
  const isSurveySubject = item.subject === "BUDGET" || item.subject === "STAY" || item.subject === "PACE";
  // 마감이 출발일 0시로 줄어든 안건은 마감 때 미결로 끝나지 않고 출발일 0시 최종 집계로 정해진다
  const endsAtDeparture = item.deadlineAt.startsWith(`${room.startDate}T00:00`);

  // 확인창이나 반대 이유 칸이 열려 있는 동안 다른 멤버의 표로 안건이 끝나면 물어보던 일이 의미 없어져 닫는다
  useEffect(() => {
    if (a?.status && a.status !== "VOTING") {
      cancel();
      setRejectOpen(false);
    }
  }, [a?.status, cancel]);

  async function run(action: () => Promise<AgendaDetailResponse | void>) {
    setBusy(true);
    setError(null);
    try {
      const next = await action();
      if (next) detail.setData(next);
      // 이 카드는 응답으로 바꿨으니 목록 같은 화면 공통 데이터만 다시 부른다. 다른 카드는 건드리지 않는다
      requestRefresh(roomTopics);
    } catch (e) {
      setError(errorMessage(e));
    } finally {
      setBusy(false);
    }
  }

  async function vote(optionId: number, value: string) {
    // 이미 고른 선지를 다시 누르면 표를 취소한다
    if (a && a.myOptionId === optionId) {
      void run(() => api.cancelVote(roomId, item.agendaId));
      return;
    }
    if (isFinal && value === "REJECT") {
      setRejectOpen(true);
      return;
    }
    // 내 표로 모두 같은 걸 고르게 되면 그 자리에서 정해져 되돌릴 수 없어 먼저 묻는다
    const option = a?.options.find((o) => o.optionId === optionId);
    if (option && a && option.voteCount === a.totalVoter - 1) {
      const changing = a.myOptionId !== null;
      const ok = await confirm(
        isFinal
          ? {
              title: "동의할까요?",
              body: "마지막 동의라서 누르면 바로 일정이 확정돼요",
              notes: ["확정된 뒤에는 장소와 일정을 고칠 수 없어요"],
              confirmLabel: "동의하고 확정하기",
            }
          : changing
            ? {
                title: "표를 바꾸면 바로 정해져요",
                body: `${option.label}에 투표하면 모두 같은 걸 골라서 바로 정해져요`,
                notes: ["정해진 뒤에는 표를 바꿀 수 없어요"],
                confirmLabel: "바꾸고 정하기",
              }
            : {
                title: "마지막 표예요",
                body: `${option.label}에 투표하면 모두 같은 걸 골라서 바로 정해져요`,
                notes: ["정해진 뒤에는 표를 바꿀 수 없어요"],
                confirmLabel: "고르고 정하기",
              },
      );
      if (!ok) return;
    }
    void run(() => api.vote(roomId, item.agendaId, optionId));
  }

  async function deleteOption(optionId: number, label: string, mine: boolean) {
    const ok = await confirm({
      title: `${label} 선지를 지울까요?`,
      body: "지운 선지는 되돌릴 수 없어요",
      notes: mine ? ["이 선지에 넣은 내 표도 같이 지워져요. 다른 선지에 다시 투표해 주세요"] : undefined,
      confirmLabel: "지우기",
    });
    if (!ok) return;
    void run(() => api.deleteOption(roomId, item.agendaId, optionId));
  }

  async function openNextRound() {
    const body = `모두 처음부터 다시 골라요. ${dateTimeLabel(nextRoundDeadline(room.startDate))}까지 정해야 해요`;
    // 투표 중이면 기한 전에 지금 회차를 닫는다. 다른 멤버가 넣은 표도 함께 끝나므로 그 사실을 먼저 보여 준다
    const ok = await confirm(
      item.status === "VOTING"
        ? {
            title: `지금 ${item.round}회차를 닫고 ${item.round + 1}회차를 열까요?`,
            body,
            notes: [
              `지금까지 넣은 표(${item.votedCount}/${item.totalVoter}명)는 다음 회차로 넘어가지 않아요`,
              ...(item.votedCount < item.totalVoter ? ["아직 투표하지 않은 멤버가 있어요"] : []),
            ],
            confirmLabel: "닫고 다음 회차 열기",
          }
        : {
            title: `${item.round + 1}회차 투표를 열까요?`,
            body,
            notes: ["이번 회차의 표는 다음 회차로 넘어가지 않아요"],
            confirmLabel: "다음 회차 열기",
          },
    );
    if (!ok) return;
    // 응답은 새 회차 안건이라 이 카드에 넣지 않는다. 목록을 다시 불러와 새 카드가 생긴다
    void run(async () => {
      await api.nextRound(roomId, item.agendaId);
    });
  }

  async function accept(label: string) {
    // 투표 중에 다음 회차를 열면 지금 표가 사라지므로, 기다리는 방법은 투표 중이면 마감까지 두기, 마감 뒤면 다음 회차 열기다
    const voting = (a?.status ?? item.status) === "VOTING";
    const ok = await confirm({
      title: `${label}, 이걸로 정할까요?`,
      body: "투표한 사람이 모두 같은 걸 골랐어요. 아직 투표하지 않은 멤버를 기다리지 않고 지금 정해요",
      notes: [
        `${a ? a.votedCount : item.votedCount}/${item.totalVoter}명이 투표했어요`,
        voting
          ? "정해진 뒤에는 표를 바꿀 수 없어요. 더 기다리려면 취소하고 마감까지 기다려요"
          : "정해진 뒤에는 표를 바꿀 수 없어요. 다시 고르려면 취소하고 다음 회차를 열어요",
      ],
      confirmLabel: "이걸로 정하기",
    });
    if (!ok) return;
    void run(() => api.acceptAgenda(roomId, item.agendaId));
  }

  const rejectOption = a?.options.find((o) => o.value === "REJECT");
  // 투표한 사람끼리는 모두 같은 걸 골라 지금 정할 수 있는 선지. 서버가 과반·최신 회차·방 상태까지 보고 알려 준다
  const acceptable = a?.acceptableOptionId ? a.options.find((o) => o.optionId === a.acceptableOptionId) : undefined;
  // 예산은 멤버가 추가한 선지가 뒤에 붙어 섞이므로 금액순으로 보여 준다. value가 원 단위 금액이다
  const options = a
    ? item.subject === "BUDGET"
      ? [...a.options].sort((x, y) => Number(x.value) - Number(y.value))
      : a.options
    : [];
  // 투표 중에 "다음 회차로 넘기기"를 보여 주는지. 아래 버튼과 같은 조건이다
  const canReopenNow = item.status === "VOTING" && !isFinal && roomAllowsReopen;
  // 설문 답이 하나뿐이라 투표 없이 바로 정해진 안건
  const bySurvey = item.status === "RESOLVED" && a !== undefined && a.options.every((o) => o.voteCount === 0);

  // 최종 확정 투표는 방의 마지막 결정이라 다른 안건보다 눈에 띄게 그린다. 동의 수를 막대로 보여 준다
  const finalVoting = isFinal && item.status === "VOTING";
  const agreeCount = a?.options.find((o) => o.value === "AGREE")?.voteCount ?? 0;

  return (
    <section className={finalVoting ? "card final-vote" : "card"} aria-labelledby={`agenda-${item.agendaId}`}>
      {finalVoting && (
        <div className="fv-head">
          <span className="fv-kick">최종 확정 투표</span>
          {a && (
            <span className="fv-meter">
              <span className="bar" aria-hidden="true">
                <i style={{ width: `${a.totalVoter > 0 ? (agreeCount / a.totalVoter) * 100 : 0}%` }} />
              </span>
              <span className="small">
                동의 <b>{agreeCount}</b> / {a.totalVoter}명
              </span>
            </span>
          )}
        </div>
      )}
      <div className="row" style={{ justifyContent: "space-between" }}>
        <h2 className="h2" id={`agenda-${item.agendaId}`}>
          {item.title}
          {item.round > 1 && <span className="small muted" style={{ fontWeight: 400 }}> {item.round}회차</span>}
        </h2>
        {item.status === "VOTING" && (
          <span className="tag">
            {item.votedCount} / {item.totalVoter}명 투표, {remaining(item.deadlineAt)}
          </span>
        )}
        {item.status === "RESOLVED" && <span className="tag ok">정해졌어요: {item.resolvedOption?.label}</span>}
        {item.status === "EXPIRED" && <span className="tag n">못 정하고 끝났어요</span>}
      </div>
      {/* 투표 자격은 없어도 과반 결과로 정하기와 다음 회차 열기는 활동 멤버 누구나 할 수 있어(V-10, V-04) 보이는 버튼과 맞춰 알린다 */}
      {item.status === "VOTING" && !item.eligible && (
        <p className="small" style={{ color: "var(--accent)", margin: 0 }}>
          {isFinal
            ? // 최종 확정에는 다음 회차가 없다. 반대 1표면 일정 짜기로 돌아가고 다음 최종 투표는 새로 열린다
              "늦게 들어와서 이번 최종 확정 투표에는 참여할 수 없어요. 친구들이 정하면 확정된 계획을 볼 수 있어요"
            : "늦게 들어와서 이번 회차 투표는 못 해요. "}
          {isFinal
            ? null
            : acceptable && !reopened && canReopenNow
            ? "친구들이 고른 결과로 정하거나 다음 회차를 열 수는 있어요"
            : acceptable && !reopened
              ? "친구들이 고른 결과로 정할 수는 있어요"
              : canReopenNow
                ? "다음 회차를 열면 그때부터 함께 골라요"
                : "다음 회차부터 함께 골라요"}
        </p>
      )}
      {item.status === "VOTING" && (
        <p className="small muted">
          {dateTimeLabel(item.deadlineAt)}까지{" "}
          {isFinal
            ? "모두 동의하면 바로 확정되고, 장소와 일정을 고칠 수 없어요. 한 명이라도 반대하면 투표가 바로 끝나요"
            : item.totalVoter >= 3
              ? "모두 같은 걸 고르면 마지막 표가 들어오는 순간 정해지고, 그 뒤에는 바꿀 수 없어요. 과반이 같은 걸 고르면 남은 사람을 기다리지 않고 정할 수도 있어요"
              : "모두 같은 걸 고르면 마지막 표가 들어오는 순간 정해지고, 그 뒤에는 바꿀 수 없어요"}
          {isSurveySubject &&
            (endsAtDeparture
              ? ". 출발일 0시까지 못 정하면 가장 많이 고른 걸로 정해지고, 동점이거나 표가 없으면 방이 닫혀요"
              : ". 마감까지 못 정하면 다음 회차를 열어 다시 골라요")}
        </p>
      )}

      {bySurvey && <p className="small muted">설문에서 모두 같은 답을 골라 투표 없이 정해졌어요</p>}

      {detail.loading && <p className="small muted">불러오는 중이에요</p>}
      {a && (
        <div className="opts">
          {options.map((o) => {
            const mine = a.myOptionId === o.optionId;
            const ownOption = o.proposedBy && myMember && o.proposedBy.memberId === myMember.memberId;
            // 다른 사람이 고른 선지는 지우면 그 사람 표가 몰래 사라져 서버가 막는다. 미리 끄고 이유를 보여 준다
            const othersVotes = o.voteCount - (mine ? 1 : 0);
            return (
              <div key={o.optionId} style={{ position: "relative", display: "flex" }}>
                <button
                  type="button"
                  className={isFinal ? `opt grow fv-${o.value.toLowerCase()}` : "opt grow"}
                  aria-pressed={mine}
                  disabled={!canVote || busy}
                  onClick={() => void vote(o.optionId, o.value)}
                >
                  <span className="nm">{o.label}</span>
                  <span className="who">
                    {o.voters.length > 0 && <Faces names={o.voters.map((v) => v.name)} />}
                    <span className="cnt" style={{ color: mine ? "var(--accent)" : undefined }}>
                      {o.voteCount}
                    </span>
                  </span>
                  <span className="k">
                    {mine
                      ? canVote
                        ? "내 표 · 다시 누르면 취소"
                        : "내 표"
                      : o.voters.length > 0
                        ? o.voters.map((v) => v.name).join(", ")
                        : a.status === "VOTING"
                          ? "아직 아무도 안 골랐어요"
                          : "고른 사람이 없어요"}
                    {o.proposedBy && `, ${o.proposedBy.name}님이 추가`}
                    {ownOption && othersVotes > 0 && room.status === "SURVEYING" && a.status === "VOTING" && ". 다른 사람이 골라서 지울 수 없어요"}
                  </span>
                </button>
                {ownOption && room.status === "SURVEYING" && a.status === "VOTING" && (
                  <button
                    type="button"
                    className="btn btn-ghost btn-sm"
                    style={{ position: "absolute", top: 6, right: 6 }}
                    disabled={busy || othersVotes > 0}
                    onClick={() => deleteOption(o.optionId, o.label, mine)}
                    aria-label={`${o.label} 선지 지우기`}
                  >
                    지우기
                  </button>
                )}
              </div>
            );
          })}
        </div>
      )}

      {item.status === "VOTING" && a && a.status === "VOTING" && a.votedCount < a.totalVoter && <PendingVoters agenda={a} />}

      {rejectOpen && rejectOption && (
        <form
          className="stack"
          onSubmit={async (e) => {
            e.preventDefault();
            if (!rejectReason.trim()) return;
            const ok = await confirm({
              title: "반대할까요?",
              body: "반대하면 최종 투표가 바로 끝나고 모두 일정 짜기로 돌아가요",
              notes: ["다른 사람이 이미 동의했어도 확정되지 않아요. 일정을 고친 뒤 최종 투표를 다시 열어야 해요"],
              confirmLabel: "반대하기",
            });
            if (!ok) return;
            void run(async () => {
              const res = await api.vote(roomId, item.agendaId, rejectOption.optionId, rejectReason.trim());
              setRejectOpen(false);
              setRejectReason("");
              return res;
            });
          }}
        >
          <label htmlFor={`reject-${item.agendaId}`} className="small">
            반대하는 이유를 남겨 주세요. 친구들이 보고 일정을 고칠 수 있어요
          </label>
          <textarea
            id={`reject-${item.agendaId}`}
            className="in"
            rows={2}
            maxLength={500}
            value={rejectReason}
            onChange={(e) => setRejectReason(e.target.value)}
          />
          <div className="row">
            <button type="submit" className="btn btn-accent btn-sm" disabled={busy || !rejectReason.trim()}>
              반대하기
            </button>
            <button type="button" className="btn btn-ghost" onClick={() => setRejectOpen(false)}>
              그만두기
            </button>
          </div>
        </form>
      )}

      {/* 늦게 들어와 투표 자격이 없는 사람은 선지도 추가할 수 없다(서버가 막는다) */}
      {a && item.subject === "BUDGET" && a.status === "VOTING" && a.eligible && room.status === "SURVEYING" && (
        <form
          className="stack"
          style={{ gap: 6 }}
          onSubmit={(e) => {
            e.preventDefault();
            const amountWon = Number(amount);
            if (!Number.isFinite(amountWon) || amountWon < 1 || amountWon > BUDGET_MAX) {
              setError(`예산은 ${won(1)}부터 ${won(BUDGET_MAX)}까지 넣을 수 있어요.`);
              return;
            }
            void run(async () => {
              const res = await api.addBudgetOption(roomId, item.agendaId, amountWon);
              setAmount("");
              return res;
            });
          }}
        >
          <div className="row">
            <label htmlFor={`amount-${item.agendaId}`} className="sr-only">
              새 예산 선지 (원)
            </label>
            <input
              id={`amount-${item.agendaId}`}
              className="in grow"
              style={{ maxWidth: 200 }}
              inputMode="numeric"
              placeholder="예: 1,500,000"
              value={formatDigits(amount)}
              onChange={(e) => setAmount(parseDigits(e.target.value).slice(0, 12))}
            />
            <span className="muted">원</span>
            <button type="submit" className="btn btn-line btn-sm" disabled={busy || !amount}>
              선지 추가
            </button>
          </div>
          <span className="small muted">{budgetHint(amount, BUDGET_MAX, "option")}</span>
        </form>
      )}

      {/* 미투표자가 있어도 투표한 사람끼리 같은 걸 골랐으면, 지금 정할지 다음 회차로 계속 고를지 고른다 */}
      {acceptable && !reopened && (
        <div className="row">
          <button
            type="button"
            className="btn btn-accent btn-sm"
            disabled={busy}
            aria-describedby={`accept-note-${item.agendaId}`}
            onClick={() => void accept(acceptable.label)}
          >
            이걸로 정하기
          </button>
          <span id={`accept-note-${item.agendaId}`} className="small muted">
            투표한 사람은 모두 {labelWithObject(acceptable.label)} 골랐어요
          </span>
        </div>
      )}

      {/* 의견이 이미 갈렸을 때 기한까지 기다리지 않도록 투표 중에도 다음 회차로 넘길 수 있다 */}
      {canReopenNow && (
        <div className="row">
          <button
            type="button"
            className="btn btn-line btn-sm"
            disabled={busy}
            aria-describedby={`round-skip-${item.agendaId}`}
            onClick={() => void openNextRound()}
          >
            다음 회차로 넘기기
          </button>
          <span id={`round-skip-${item.agendaId}`} className="small muted">
            의견이 갈렸다면 마감을 기다리지 않고 다시 골라요
          </span>
        </div>
      )}

      {/* 이미 다음 회차가 열린 지난 회차는 다시 열 수 없으니 버튼 없이 사실만 알린다 */}
      {item.status === "EXPIRED" && !isFinal && reopened && (
        <p className="small muted" style={{ margin: 0 }}>
          이번 회차는 못 정하고 끝났어요. 이미 {latestRound}회차 투표가 열렸어요
        </p>
      )}

      {item.status === "EXPIRED" && !isFinal && roomAllowsReopen && !reopened && (
        <div className="row">
          <button
            type="button"
            className="btn btn-accent btn-sm"
            disabled={busy}
            aria-describedby={`round-note-${item.agendaId}`}
            onClick={() => void openNextRound()}
          >
            다음 회차 투표 열기
          </button>
          <span id={`round-note-${item.agendaId}`} className="small muted">
            {acceptable
              ? "투표하지 않은 멤버가 있어 마감됐어요. 위 결과로 정하거나 다시 골라 봐요"
              : // 표가 없었거나 기한 전에 넘겼을 수도 있어 이유를 말하지 않는다
                "이번에는 못 정하고 끝났어요. 다시 골라 봐요"}
          </span>
        </div>
      )}

      {error && <Notice kind="err">{error}</Notice>}
      {/* 반대 이유 칸이 열려 있으면 이유를 일반 의견 칸에 잘못 적지 않게 의견 입력을 숨긴다 */}
      <AgendaComments agendaId={item.agendaId} closed={item.status !== "VOTING"} hideInput={rejectOpen} />
      {dialog}
    </section>
  );
}

/**
 * 투표 중인 안건에서 아직 고르지 않은 사람.
 * 안건이 열린 뒤 들어온 사람은 투표 대상이 아니다. 방 인원과 투표 대상 수가 같으면 그런 사람이 없으니 이름을 보여 주고,
 * 다르면 누가 대상인지 화면에서 알 수 없어 인원만 보여 준다
 */
function PendingVoters({ agenda }: { agenda: AgendaDetailResponse }) {
  const { room, myMember } = useRoom();
  const left = agenda.totalVoter - agenda.votedCount;

  if (room.members.length !== agenda.totalVoter) {
    return (
      <>
        <div className="vote-pend">
          <span className="lb">아직 투표 전</span>
          <span className="faces" aria-hidden="true">
            {Array.from({ length: Math.min(left, 5) }, (_, i) => (
              <span key={i} className="av s blank" />
            ))}
          </span>
          <span className="names">{left}명이 아직 안 골랐어요</span>
        </div>
        <p className="vote-late">안건이 열린 뒤 들어온 사람은 이번 투표에서 빠져서 인원만 보여 줘요</p>
      </>
    );
  }

  const votedIds = new Set(agenda.options.flatMap((o) => o.voters.map((v) => v.memberId)));
  const unvoted = room.members.filter((m) => !votedIds.has(m.memberId));
  if (unvoted.length === 0) return null;
  const mineLeft = unvoted.some((m) => m.memberId === myMember?.memberId);

  return (
    <div className="vote-pend">
      <span className="lb">아직 투표 전</span>
      <Faces names={unvoted.map((m) => m.name)} />
      <span className="names">
        {unvoted.map((m, i) => (
          <span key={m.memberId}>
            {i > 0 && ", "}
            {m.name}
            {m.memberId === myMember?.memberId && <span className="me-mark">(나)</span>}
          </span>
        ))}
      </span>
      {mineLeft && <span className="mine">내 표가 남았어요</span>}
    </div>
  );
}

/**
 * @param closed 투표가 끝난(정해졌거나 못 정하고 마감된) 안건이면 지난 의견은 보여 주되 새 의견은 받지 않는다. 이어서 할 이야기는 다음 회차에서 한다
 * @param hideInput 최종 확정 반대 이유를 적는 동안 의견 입력 줄을 숨긴다
 */
function AgendaComments({ agendaId, closed, hideInput = false }: { agendaId: number; closed: boolean; hideInput?: boolean }) {
  const { roomId, room } = useRoom();
  const comments = useApi(`agenda-comments:${roomId}:${agendaId}`, () => api.agendaComments(roomId, agendaId), {
    live: true,
    topic: topics.agendaComments(agendaId),
  });
  const [body, setBody] = useState("");
  const [error, setError] = useState<string | null>(null);
  const canWrite = room.status === "SURVEYING" || room.status === "PLANNING" || room.status === "REVIEWING";
  const list = comments.data?.comments ?? [];

  return (
    <div className="stack" style={{ paddingTop: 14, borderTop: "1px solid var(--line)" }}>
      <CommentList comments={list} />
      {canWrite && !hideInput && (
        <form
          className="row"
          style={{ flexWrap: "nowrap" }}
          onSubmit={async (e) => {
            e.preventDefault();
            if (!body.trim()) return;
            setError(null);
            try {
              const c = await api.addAgendaComment(roomId, agendaId, body.trim());
              comments.setData({ comments: [...list, c] });
              setBody("");
            } catch (err) {
              setError(err instanceof ApiError ? err.message : errorMessage(err));
            }
          }}
        >
          <label htmlFor={`c-${agendaId}`} className="sr-only">
            의견 남기기
          </label>
          <input
            id={`c-${agendaId}`}
            className="in grow"
            maxLength={500}
            placeholder={closed ? "끝난 안건에는 의견을 남길 수 없어요" : "의견 남기기"}
            disabled={closed}
            value={body}
            onChange={(e) => setBody(e.target.value)}
          />
          <button type="submit" className="btn btn-accent" disabled={closed || !body.trim()}>
            남기기
          </button>
        </form>
      )}
      {error && <Notice kind="err">{error}</Notice>}
    </div>
  );
}

/** 안건 의견 목록. 같이 정하기 카드와 일정 화면의 지난 최종 확정 카드가 같이 쓴다 */
export function CommentList({ comments }: { comments: CommentResponse[] }) {
  return (
    <>
      {comments.map((c) => (
        <div key={c.commentId} className="say">
          <Avatar name={c.name} size="s" />
          <p>
            <b>{c.name}</b>
            <small>{feedTime(c.createdAt)}</small>
            <br />
            {c.body}
          </p>
        </div>
      ))}
    </>
  );
}

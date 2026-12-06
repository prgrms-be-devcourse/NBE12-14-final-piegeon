"use client";

import Link from "next/link";
import { useEffect, useState } from "react";
import { useRoom } from "@/components/room";
import { useConfirm } from "@/components/ConfirmDialog";
import { Avatar, CheckIcon, CopyButton, Loading, Notice } from "@/components/ui";
import { ApiError, api, errorMessage } from "@/lib/api";
import { budgetHint, dateTimeLabel, formatDigits, parseDigits, won } from "@/lib/format";
import { requestRefresh, topics, useApi } from "@/lib/hooks";
import type { ActivityCode, AgendaSubject, Pace, StayType, SurveyOptionsResponse } from "@/lib/types";

export default function SurveyPage() {
  const { roomId, room, myMember, reloadRoom } = useRoom();
  const [selectedMemberId, setSelectedMemberId] = useState<number | null>(myMember?.memberId ?? null);
  useEffect(() => {
    if (selectedMemberId !== null && !room.members.some((member) => member.memberId === selectedMemberId)) {
      setSelectedMemberId(myMember?.memberId ?? null);
      return;
    }
    if (selectedMemberId === null && myMember?.memberId) setSelectedMemberId(myMember.memberId);
  }, [myMember?.memberId, room.members, selectedMemberId]);
  const options = useApi("survey-options", api.surveyOptions);
  const submitted = Boolean(myMember?.surveySubmitted);
  const selectedMemberSubmitted = room.members.some(
    (member) => member.memberId === selectedMemberId && member.surveySubmitted,
  );
  const showMyForm = !submitted && selectedMemberId === myMember?.memberId;
  // 내 제출로 설문이 마감됐는지. 제출하면 폼이 내 답으로 바뀌므로 알림은 바뀐 화면(내 답)에서 보여 준다
  const [closedNow, setClosedNow] = useState(false);

  return (
    <>
      <div className="head">
        <div>
          <h1>설문</h1>
          <p>방에 들어오면 설문부터 해요. 모두 같은 답은 바로 정해지고, 갈린 것은 같이 정하기에서 맞춰요</p>
        </div>
        {room.surveyClosedAt && room.status === "SURVEYING" && (
          <Link className="btn btn-accent" href={`/rooms/${roomId}/vote`}>
            같이 정하기로 가기
          </Link>
        )}
        {room.surveyClosedAt && room.status === "PLANNING" && (
          <Link className="btn btn-accent" href={`/rooms/${roomId}/places`}>
            가고 싶은 곳 모으러 가기
          </Link>
        )}
        {room.surveyClosedAt && room.status === "REVIEWING" && (
          <Link className="btn btn-accent" href={`/rooms/${roomId}/schedule`}>
            최종 확정 투표하러 가기
          </Link>
        )}
      </div>

      <SubmitStatus selectedMemberId={selectedMemberId} onSelect={setSelectedMemberId} />

      {options.loading && <Loading />}
      {options.error && <Notice kind="err">{options.error.message}</Notice>}
      {options.data && !submitted && room.status !== "FINALIZED" && room.status !== "EXPIRED" && (
        <div hidden={!showMyForm}>
          <SurveyForm
            options={options.data}
            onDone={async (closed) => {
              setClosedNow(closed);
              await reloadRoom();
              requestRefresh();
            }}
          />
        </div>
      )}
      {options.data && showMyForm && (room.status === "FINALIZED" || room.status === "EXPIRED") && (
        <Notice>이 방은 설문을 더 받지 않아요.</Notice>
      )}
      {options.data && !showMyForm && (submitted || selectedMemberSubmitted) && (
        <SurveyResultCard memberId={selectedMemberId ?? myMember?.memberId ?? null} closedNow={closedNow} />
      )}
      {options.data && !showMyForm && !submitted && !selectedMemberSubmitted && (
        <Notice>제출한 멤버를 선택하면 설문 응답을 볼 수 있어요.</Notice>
      )}
    </>
  );
}

/**
 * 누가 냈고 누가 아직인지. 낸 사람은 실선 테두리와 체크, 아직인 사람은 점선 테두리와 점으로 나눈다.
 * 색을 못 봐도 글자와 테두리 모양으로 구분된다
 */
function SubmitStatus({ selectedMemberId, onSelect }: { selectedMemberId: number | null; onSelect: (memberId: number) => void }) {
  const { room, myMember } = useRoom();
  const isSurveyClosed = Boolean(room.surveyClosedAt);
  const members = room.members;
  const total = members.length;
  const done = members.filter((m) => m.surveySubmitted).length;
  const pending = members.filter((m) => !m.surveySubmitted);
  // 설문을 더 받지 않는 방이면 내 설문을 내라고 하지 않는다
  const iAmPending =
    pending.some((m) => m.memberId === myMember?.memberId) && room.status !== "FINALIZED" && room.status !== "EXPIRED";

  // 출발 3일 안에 만든 방은 의견 기한이 출발일 0시로 잘린다. 이런 방은 기한이 지나도 안 낸 사람을 빼고 마감하지 않고,
  // 출발일 0시 최종 집계 때 설문이 마감 전이면 방이 닫힌다(RoomRepository.findRoomIdsPastOpinionDeadline, AgendaService.tallySurveyAgendas)
  const deadlineIsDeparture = Boolean(room.opinionDeadlineAt?.startsWith(`${room.startDate}T00:00`));
  const names = pending.map((m) => m.name).join(", ");

  let foot: string | null;
  let footClass = "";
  if (room.status === "FINALIZED" || room.status === "EXPIRED") {
    // 설문을 더 받지 않는 방에는 모으는 중이라는 안내를 띄우지 않는다
    foot = null;
  } else if (pending.length === 0) {
    foot =
      room.status === "SURVEYING"
        ? "모두 냈어요. 갈린 것만 같이 정하기에 올라와요"
        : "모두 냈어요. 설문은 마무리됐어요";
    footClass = "ok";
  } else if (iAmPending) {
    foot =
      room.status === "SURVEYING" && !room.surveyClosedAt && room.opinionDeadlineAt
        ? deadlineIsDeparture
          ? "내 설문이 아직이에요. 출발일 0시까지 모두 내야 같이 정하기가 열리고, 못 모이면 방이 닫혀요"
          : `내 설문이 아직이에요. ${dateTimeLabel(room.opinionDeadlineAt)}까지 아래에서 답하고 내 주세요`
        : "내 설문이 아직이에요. 아래에서 답하고 내 주세요";
    footClass = "mine";
  } else if (room.surveyClosedAt) {
    // 설문 마감 뒤에 들어온 사람은 같이 정하기가 이미 열려 있다
    foot = `${names}님은 아직 안 냈어요`;
  } else if (room.opinionDeadlineAt && deadlineIsDeparture) {
    foot = `${names}님이 아직이에요. 출발일 0시까지 모두 내야 같이 정하기가 열리고, 못 모이면 방이 닫혀요`;
  } else if (room.opinionDeadlineAt) {
    // 기한이 지나면 안 낸 사람을 빼고 마감되므로, 모두 내기를 기다린다고만 하지 않는다
    foot = `${dateTimeLabel(room.opinionDeadlineAt)}까지 모아요. ${names}님이 내거나 그때가 되면 같이 정하기가 열려요`;
  } else {
    foot = `${names}님이 내면 같이 정하기가 열려요`;
  }

  return (
    <section className="sv" aria-labelledby="sv-h">
      <div className="sv-h">
        <h2 className="h3" id="sv-h">
          설문 제출 현황
        </h2>
        <span className="sv-n">
          <b className={done === total ? "all" : undefined}>{done}</b> / {total}명 제출
        </span>
      </div>
      {/* 사람 수만큼 칸을 나눠 몇 명 남았는지 세지 않아도 보이게 한다 */}
      <div className="sv-bar" aria-hidden="true">
        {members.map((m) => (
          <i key={m.memberId} className={m.surveySubmitted ? "on" : undefined} />
        ))}
      </div>
      <ul className="sv-pills">
        {members.map((m) => {
          const me = myMember?.memberId === m.memberId;
          const status = m.surveySubmitted ? "제출 완료" : "아직 안 냈어요";
          // 화면 읽기 프로그램에는 "이름 (나), 제출 완료"처럼 글자로 읽힌다. 아바타와 칸막이는 읽지 않는다
          const chipContent = (
            <>
              <span className="st-av" aria-hidden="true">
                <Avatar name={m.name} />
                {m.surveySubmitted ? <span className="st-bd"><CheckIcon /></span> : <span className="st-bd w" />}
              </span>
              <span className="nm">{m.name}{me && <span className="me-mark">(나)</span>}</span>
              <span className="sep" aria-hidden="true" />
              <span className="sr-only">, </span>
              <span className="st">{status}</span>
            </>
          );
          const clickable = (isSurveyClosed && m.surveySubmitted) || (isSurveyClosed && me && !m.surveySubmitted);
          const selected = isSurveyClosed && selectedMemberId === m.memberId;
          return (
            <li key={m.memberId} className={`sv-pill${m.surveySubmitted ? " done" : " wait"}${clickable ? " interactive" : ""}`}>
              {clickable ? (
                <button
                  type="button"
                  className={`sv-pill-button ${m.surveySubmitted ? "done" : "wait"}${selected ? " selected" : ""}`}
                  onClick={() => onSelect(m.memberId)}
                  aria-pressed={selected}
                >
                  {chipContent}
                </button>
              ) : chipContent}
            </li>
          );
        })}
      </ul>
      {foot && <p className={footClass ? `sv-foot ${footClass}` : "sv-foot"}>{foot}</p>}
    </section>
  );
}

function SurveyResultCard({ memberId, closedNow }: { memberId: number | null; closedNow: boolean }) {
  const { roomId, room, myMember } = useRoom();
  const mine = useApi(memberId === null ? null : `survey-me:${roomId}:${memberId}`, () =>
    memberId === myMember?.memberId ? api.mySurvey(roomId) : api.memberSurvey(roomId, memberId ?? 0),
  );
  const target = room.members.find((member) => member.memberId === memberId);
  if (mine.loading) return <Loading />;
  if (mine.error) return <Notice kind="err">{mine.error.message}</Notice>;
  if (!mine.data) {
    return (
      <Notice kind="ok">
        {room.status === "SURVEYING" && !room.surveyClosedAt
          ? "설문을 냈어요. 모두 내면 갈린 것만 같이 정하기에 올라와요."
          : "설문을 냈어요."}
      </Notice>
    );
  }
  const s = mine.data;
  const isMe = memberId === myMember?.memberId;
  return (
    <section className="card" aria-label={isMe ? "내 답변" : "설문 응답"} style={{ gap: 20 }}>
      {closedNow && isMe && (
        <Notice kind="ok">
          {room.status === "SURVEYING"
            ? "설문이 마감됐어요. 답이 갈린 것은 같이 정하기에 올라왔어요."
            : "설문이 마감되고 모두 정해졌어요. 이제 가고 싶은 곳을 모아요."}
        </Notice>
      )}
      <Notice kind="ok">
        {isMe ? <><b>설문을 냈어요.</b> 낸 답은 고칠 수 없어요</> : <><b>{target?.name ?? "멤버"}</b>님의 설문 응답이에요</>}
      </Notice>
      <dl style={{ margin: 0, display: "grid", gridTemplateColumns: "max-content 1fr", gap: "10px 20px" }}>
        {s.budget !== null && (
          <>
            <dt className="muted">1인 예산</dt>
            <dd style={{ margin: 0 }}>{won(s.budget)}</dd>
          </>
        )}
        {s.stayType && (
          <>
            <dt className="muted">숙소</dt>
            <dd style={{ margin: 0 }}>{s.stayType.label}</dd>
          </>
        )}
        {s.pace && (
          <>
            <dt className="muted">하루 속도</dt>
            <dd style={{ margin: 0 }}>{s.pace.label}</dd>
          </>
        )}
        <dt className="muted">하고 싶은 것</dt>
        <dd style={{ margin: 0 }}>{s.actPrefs.map((a) => a.label).join(", ")}</dd>
        <dt className="muted">피하고 싶은 것</dt>
        <dd style={{ margin: 0 }}>{s.avoidNote}</dd>
      </dl>
    </section>
  );
}

// 확인창의 꼭 알아야 할 점(cf-notes)은 줄 전체가 강조색이라, 이 글자는 본문색에 연한 강조색 배경을 깔아 형광펜처럼 구분한다
const EMPHASIS: React.CSSProperties = { color: "var(--ink)", background: "var(--accent-soft)", padding: "0 4px", borderRadius: 4 };

// 설문 항목 이름. 받침에 따라 은/는을 붙인 꼴도 둔다
const SURVEY_SUBJECTS: { subject: AgendaSubject; name: string; topic: string }[] = [
  { subject: "BUDGET", name: "예산", topic: "예산은" },
  { subject: "STAY", name: "숙소", topic: "숙소는" },
  { subject: "PACE", name: "하루 속도", topic: "하루 속도는" },
];

/** "예산, 숙소는"처럼 이름을 잇고 마지막에만 은/는을 붙인다 */
function joinTopic(items: typeof SURVEY_SUBJECTS): string {
  return [...items.slice(0, -1).map((i) => i.name), items[items.length - 1].topic].join(", ");
}

function SurveyForm({ options, onDone }: { options: SurveyOptionsResponse; onDone: (closed: boolean) => Promise<void> }) {
  const { roomId, room } = useRoom();
  // 조율 중(SURVEYING)이면 설문 마감 뒤에도 서버가 예산, 숙소, 속도를 꼭 받는다. 아직 정하는 중인 항목만 다음 회차부터 선지에 들어간다.
  // 계획 단계부터는 이미 정해진 것이라 빼고 낸다
  const full = room.status === "SURVEYING";
  const late = full && Boolean(room.surveyClosedAt);
  // 늦게 낸 답이 어디에 쓰이는지 알리려고, 항목마다 가장 최근 회차가 이미 정해졌는지 본다
  const agendas = useApi(late ? `agendas:${roomId}` : null, () => api.agendas(roomId), { live: true, topic: topics.agendas });
  const lateNotice = (() => {
    if (!agendas.data) return "설문은 이미 마감됐어요. 예산, 숙소, 하루 속도 중 아직 정하는 것만 다음 회차가 열릴 때 선지에 들어가요.";
    const latest = (subject: AgendaSubject) =>
      agendas.data!.agendas.filter((a) => a.subject === subject).reduce<{ round: number; status: string } | null>((m, a) => (!m || a.round > m.round ? a : m), null);
    const decided = SURVEY_SUBJECTS.filter((i) => latest(i.subject)?.status === "RESOLVED");
    const deciding = SURVEY_SUBJECTS.filter((i) => latest(i.subject)?.status !== "RESOLVED");
    const parts = ["설문은 이미 마감됐어요."];
    if (decided.length > 0) parts.push(`${joinTopic(decided)} 이미 정해져서 답해도 바뀌지 않아요.`);
    if (deciding.length > 0) parts.push(`${joinTopic(deciding)} 지금 투표에는 들어가지 않고, 다음 회차가 열리면 선지에 들어가요.`);
    return parts.join(" ");
  })();
  const { limits } = options;
  const [budget, setBudget] = useState("");
  const [stayType, setStayType] = useState<StayType | null>(null);
  const [pace, setPace] = useState<Pace | null>(null);
  const [acts, setActs] = useState<ActivityCode[]>([]);
  const [avoid, setAvoid] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const { confirm, dialog } = useConfirm();

  function toggleAct(code: ActivityCode) {
    setActs((prev) =>
      prev.includes(code) ? prev.filter((c) => c !== code) : prev.length >= limits.actPrefsMax ? prev : [...prev, code],
    );
  }

  async function onSubmit(e: React.FormEvent) {
    e.preventDefault();
    const budgetWon = budget ? Number(budget) : null;
    if (full) {
      if (!budgetWon || budgetWon < limits.budgetMin || budgetWon > limits.budgetMax) {
        return setError(`1인 예산은 ${won(limits.budgetMin)}부터 ${won(limits.budgetMax)}까지 넣을 수 있어요.`);
      }
      if (!stayType) return setError("숙소 종류를 골라 주세요.");
      if (!pace) return setError("하루 속도를 골라 주세요.");
    }
    if (acts.length < limits.actPrefsMin) return setError(`하고 싶은 것을 ${limits.actPrefsMin}개 이상 골라 주세요.`);
    if (!avoid.trim()) return setError("피하고 싶은 것을 적어 주세요. 없으면 '없어요'라고 적어도 돼요.");
    const remaining = room.members.filter((member) => !member.surveySubmitted).length;
    // 내 제출로 설문이 마감되는 건 설문을 받는 중이고 아직 마감 전일 때뿐이다
    const closesSurvey = room.status === "SURVEYING" && !room.surveyClosedAt;
    if (closesSurvey && (room.members.length === 1 || (room.members.length >= 2 && remaining === 1))) {
      const solo = room.members.length === 1;
      const message = solo
        ? "제출하면 설문이 마감되고 같이 정하기 없이 바로 가고 싶은 곳을 추가할 수 있어요"
        : "제출하면 설문이 마감돼요. 답이 갈린 것만 같이 정하기에 올라와요";
      // 혼자 내면 내 답으로 바로 정해진다. 나중에 들어온 사람은 예산, 숙소, 하루 속도를 낼 수 없어(계획 단계) 미리 알리고,
      // 제출 대신 친구를 먼저 부를 수 있게 초대 링크 복사 버튼을 같이 둔다
      const notes = solo
        ? [
            <>
              혹시 같이 갈 사람이 더 있나요? 지금 누르면 나중 참여자의 설문은 <b style={EMPHASIS}>하고 싶은 것</b>,{" "}
              <b style={EMPHASIS}>피하고 싶은 것</b>만 반영돼요.
            </>,
          ]
        : undefined;
      const extra = solo ? (
        <CopyButton text={`${window.location.origin}/invite/${room.inviteCode}`} label="친구 먼저 초대하기 (초대 링크 복사)" />
      ) : undefined;
      const confirmed = await confirm({ title: "설문 제출", body: message, notes, extra, confirmLabel: "확인", cancelLabel: "취소" });
      if (!confirmed) return;
    }
    await submit(budgetWon);
  }

  async function submit(budgetWon: number | null) {
    setBusy(true);
    setError(null);
    try {
      const res = await api.submitSurvey(roomId, {
        budget: full ? budgetWon : null,
        stayType: full ? stayType : null,
        pace: full ? pace : null,
        actPrefs: acts,
        avoidNote: avoid.trim(),
      });
      await onDone(res.surveyClosed);
    } catch (err) {
      setError(err instanceof ApiError && err.code === "INVALID_INPUT" ? "답을 다시 확인해 주세요." : errorMessage(err));
      setBusy(false);
    }
  }

  return (
    <>
    {dialog}
    <form className="card" aria-label="내 답변" style={{ gap: 30 }} onSubmit={onSubmit}>
      {late && <Notice>{lateNotice}</Notice>}
      {!full && <Notice>예산, 숙소, 하루 속도는 이미 정해져서 하고 싶은 것과 피하고 싶은 것만 받아요.</Notice>}
      {full && (
        <>
          <fieldset style={{ border: 0, margin: 0, padding: 0 }} className="stack">
            <legend className="stack" style={{ gap: 2, marginBottom: 12 }}>
              <b style={{ fontSize: 18 }}>1인 예산은 어느 정도가 좋아요?</b>
              <span className="small muted">숙소와 항공권은 빼고, 여행 전체에 쓰는 돈이에요</span>
            </legend>
            <div className="row" style={{ flexWrap: "nowrap", maxWidth: 260 }}>
              <label htmlFor="budget" className="sr-only">
                1인 예산 (원)
              </label>
              <input
                id="budget"
                className="in"
                inputMode="numeric"
                placeholder="예: 1,400,000"
                value={formatDigits(budget)}
                onChange={(e) => setBudget(parseDigits(e.target.value).slice(0, 12))}
              />
              <span>원</span>
            </div>
            <span className="small muted">{budgetHint(budget, limits.budgetMax, "survey")}</span>
          </fieldset>
          <fieldset style={{ border: 0, margin: 0, padding: 0 }}>
            <legend style={{ marginBottom: 12 }}>
              <b style={{ fontSize: 18 }}>숙소는 어떤 곳이 좋아요?</b>
            </legend>
            <div className="tiles" style={{ gridTemplateColumns: "repeat(auto-fill, minmax(200px, 1fr))" }}>
              {options.stayTypes.map((o) => (
                <button key={o.value} type="button" className="tile" aria-pressed={stayType === o.value} onClick={() => setStayType(o.value as StayType)}>
                  {o.label}
                </button>
              ))}
            </div>
          </fieldset>
          <fieldset style={{ border: 0, margin: 0, padding: 0 }}>
            <legend style={{ marginBottom: 12 }}>
              <b style={{ fontSize: 18 }}>하루 일정은 어떤 속도가 좋아요?</b>
            </legend>
            <div className="tiles" style={{ gridTemplateColumns: "repeat(auto-fill, minmax(200px, 1fr))" }}>
              {options.paces.map((o) => (
                <button key={o.value} type="button" className="tile" aria-pressed={pace === o.value} onClick={() => setPace(o.value as Pace)}>
                  {o.label}
                </button>
              ))}
            </div>
          </fieldset>
        </>
      )}
      <fieldset style={{ border: 0, margin: 0, padding: 0 }}>
        <legend className="stack" style={{ gap: 2, marginBottom: 12 }}>
          <b style={{ fontSize: 18 }}>이번 여행에서 하고 싶은 것</b>
          <span className="small muted">{limits.actPrefsMax}개까지 골라요</span>
        </legend>
        <div className="chips">
          {options.actPrefs.map((o) => (
            <button key={o.value} type="button" className="chip" aria-pressed={acts.includes(o.value as ActivityCode)} onClick={() => toggleAct(o.value as ActivityCode)}>
              {o.label}
            </button>
          ))}
        </div>
      </fieldset>
      <div className="f">
        <label htmlFor="avoid">
          <b style={{ fontSize: 18 }}>이건 좀 피하고 싶어요</b>
        </label>
        <span className="help">{"자유롭게 적어요. 없으면 '없어요'라고 적어도 돼요"}</span>
        <textarea id="avoid" className="in" rows={2} maxLength={limits.avoidNoteMaxLength} value={avoid} onChange={(e) => setAvoid(e.target.value)} placeholder="예: 날 생선은 못 먹어요" />
        <span className="help" style={{ alignSelf: "flex-end" }}>
          {avoid.length} / {limits.avoidNoteMaxLength}
        </span>
      </div>
      {error && <Notice kind="err">{error}</Notice>}
      <div>
        <button type="submit" className="btn btn-accent btn-lg" disabled={busy}>
          {busy ? "내는 중" : "설문 내기"}
        </button>
        <p className="small muted" style={{ marginTop: 8 }}>
          낸 뒤에는 고칠 수 없어요
        </p>
      </div>
    </form>
    </>
  );
}

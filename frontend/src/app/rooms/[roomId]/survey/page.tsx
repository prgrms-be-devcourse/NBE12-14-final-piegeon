"use client";

import Link from "next/link";
import { useEffect, useState } from "react";
import { useRoom } from "@/components/room";
import { useConfirm } from "@/components/ConfirmDialog";
import { Avatar, CheckIcon, CopyButton, Loading, Notice } from "@/components/ui";
import { ApiError, api, errorMessage } from "@/lib/api";
import { won } from "@/lib/format";
import { requestRefresh, useApi } from "@/lib/hooks";
import type { ActivityCode, Pace, StayType, SurveyOptionsResponse } from "@/lib/types";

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

  return (
    <>
      <div className="head">
        <div>
          <h1>설문</h1>
          <p>방에 들어오면 설문부터 해요. 모두 같은 답은 바로 정해지고, 갈린 것은 같이 정하기에서 맞춰요</p>
        </div>
        {room.surveyClosedAt && (
          <Link className="btn btn-accent" href={`/rooms/${roomId}/vote`}>
            같이 정하기로 가기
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
            onDone={async () => {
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
        <SurveyResultCard memberId={selectedMemberId ?? myMember?.memberId ?? null} />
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

  let foot: string;
  let footClass = "";
  if (pending.length === 0) {
    foot = "모두 냈어요. 갈린 것만 같이 정하기에 올라와요";
    footClass = "ok";
  } else if (iAmPending) {
    foot = "내 설문이 아직이에요. 아래에서 답하고 내 주세요";
    footClass = "mine";
  } else if (room.surveyClosedAt) {
    // 설문 마감 뒤에 들어온 사람은 같이 정하기가 이미 열려 있다
    foot = `${pending.map((m) => m.name).join(", ")}님은 아직 안 냈어요`;
  } else {
    foot = `${pending.map((m) => m.name).join(", ")}님이 내면 같이 정하기가 열려요`;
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
      <p className={footClass ? `sv-foot ${footClass}` : "sv-foot"}>{foot}</p>
    </section>
  );
}

function SurveyResultCard({ memberId }: { memberId: number | null }) {
  const { roomId, room, myMember } = useRoom();
  const mine = useApi(memberId === null ? null : `survey-me:${roomId}:${memberId}`, () =>
    memberId === myMember?.memberId ? api.mySurvey(roomId) : api.memberSurvey(roomId, memberId ?? 0),
  );
  const target = room.members.find((member) => member.memberId === memberId);
  if (mine.loading) return <Loading />;
  if (mine.error) return <Notice kind="err">{mine.error.message}</Notice>;
  if (!mine.data) {
    return <Notice kind="ok">설문을 냈어요. 모두 내면 갈린 것만 같이 정하기에 올라와요.</Notice>;
  }
  const s = mine.data;
  return (
    <section className="card" aria-label="설문 응답" style={{ gap: 20 }}>
      <Notice kind="ok">
        {memberId === myMember?.memberId ? <><b>설문을 냈어요.</b> 낸 답은 고칠 수 없어요</> : <><b>{target?.name ?? "멤버"}</b>님의 설문 응답이에요</>}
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

function SurveyForm({ options, onDone }: { options: SurveyOptionsResponse; onDone: () => Promise<void> }) {
  const { roomId, room } = useRoom();
  // 조율 중(SURVEYING)이면 설문 마감 뒤에도 예산, 숙소, 속도를 묻는다. 이미 투표 중인 항목은 다음 회차부터 선지에 들어간다.
  // 계획 단계부터는 이미 정해진 것이라 빼고 낸다
  const full = room.status === "SURVEYING";
  const late = full && Boolean(room.surveyClosedAt);
  const { limits } = options;
  const [budget, setBudget] = useState("");
  const [stayType, setStayType] = useState<StayType | null>(null);
  const [pace, setPace] = useState<Pace | null>(null);
  const [acts, setActs] = useState<ActivityCode[]>([]);
  const [avoid, setAvoid] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [closedNow, setClosedNow] = useState(false);
  const { confirm, dialog } = useConfirm();

  function toggleAct(code: ActivityCode) {
    setActs((prev) =>
      prev.includes(code) ? prev.filter((c) => c !== code) : prev.length >= limits.actPrefsMax ? prev : [...prev, code],
    );
  }

  async function onSubmit(e: React.FormEvent) {
    e.preventDefault();
    const budgetWon = budget ? Math.round(Number(budget) * 10_000) : null;
    if (full) {
      if (!budgetWon || budgetWon < limits.budgetMin || budgetWon > limits.budgetMax) return setError("1인 예산을 만원 단위로 넣어 주세요.");
      if (!stayType) return setError("숙소 종류를 골라 주세요.");
      if (!pace) return setError("하루 속도를 골라 주세요.");
    }
    if (acts.length < limits.actPrefsMin) return setError(`하고 싶은 것을 ${limits.actPrefsMin}개 이상 골라 주세요.`);
    if (!avoid.trim()) return setError("피하고 싶은 것을 적어 주세요. 없으면 '없어요'라고 적어도 돼요.");
    const remaining = room.members.filter((member) => !member.surveySubmitted).length;
    if (room.members.length === 1 || (room.members.length >= 2 && remaining === 1)) {
      const solo = room.members.length === 1;
      const message = solo
        ? "제출하면 설문이 마감되고 같이 정하기 없이 바로 가고 싶은 곳을 추가할 수 있어요"
        : "제출하면 설문이 마감되고 투표가 시작돼요";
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
      setClosedNow(res.surveyClosed);
      await onDone();
    } catch (err) {
      setError(err instanceof ApiError && err.code === "INVALID_INPUT" ? "답을 다시 확인해 주세요." : errorMessage(err));
      setBusy(false);
    }
  }

  return (
    <>
    {dialog}
    <form className="card" aria-label="내 답변" style={{ gap: 30 }} onSubmit={onSubmit}>
      {closedNow && <Notice kind="ok">모두 냈어요. 갈린 것은 같이 정하기에 올라왔어요.</Notice>}
      {late && <Notice>설문은 이미 마감됐어요. 예산, 숙소, 하루 속도는 지금 투표에는 들어가지 않고, 다시 투표할 때부터 선지에 들어가요.</Notice>}
      {!full && <Notice>예산, 숙소, 하루 속도는 이미 정하고 있어서 하고 싶은 것과 피하고 싶은 것만 받아요.</Notice>}
      {full && (
        <>
          <fieldset style={{ border: 0, margin: 0, padding: 0 }} className="stack">
            <legend className="stack" style={{ gap: 2, marginBottom: 12 }}>
              <b style={{ fontSize: 18 }}>1인 예산은 어느 정도가 좋아요?</b>
              <span className="small muted">숙소와 항공권은 빼고, 여행 전체에 쓰는 돈이에요</span>
            </legend>
            <div className="row" style={{ flexWrap: "nowrap", maxWidth: 260 }}>
              <label htmlFor="budget" className="sr-only">
                1인 예산 (만원)
              </label>
              <input id="budget" className="in" inputMode="numeric" placeholder="예: 140" value={budget} onChange={(e) => setBudget(e.target.value.replace(/[^0-9]/g, ""))} />
              <span>만원</span>
            </div>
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
        <span className="help">자유롭게 적어요. 가고 싶은 곳을 고를 때와 최종 확정 전에 친구들이 봐요</span>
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

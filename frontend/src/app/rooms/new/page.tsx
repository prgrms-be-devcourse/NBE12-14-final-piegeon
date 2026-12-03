"use client";

import { useRouter } from "next/navigation";
import { useMemo, useRef, useState } from "react";
import { AuthShell } from "@/components/AuthShell";
import Link from "next/link";
import { TopBar } from "@/components/TopBar";
import { PHOTOS } from "@/lib/photos";
import { Loading, Notice } from "@/components/ui";
import { ApiError, api, errorMessage } from "@/lib/api";
import { addDays, dateLabel, dateTimeLabel, nowKst, todayKst, tripDays, tripLength } from "@/lib/format";
import { useLoginRedirect, useMe } from "@/lib/hooks";
import { useConfirm } from "@/components/ConfirmDialog";
import { PlaceDeadlineNotice, useNowKst } from "@/components/PlaceDeadlineNotice";
import { durationLabel } from "@/lib/place-deadline";
import type { RoomType } from "@/lib/types";

// 방 종류. 만든 뒤에는 바꿀 수 없어서, 방 만들기 첫 화면에서 차이를 충분히 보여 주고 고르게 한다
const ROOM_TYPES: {
  value: RoomType;
  label: string;
  tagline: string;
  desc: string;
  features: string[];
  /** 방에 들어가면 왼쪽에 보이는 메뉴 */
  menus: string[];
  goodFor: string;
  /** "이럴 때 좋아요" 밑에 강조해서 보여 주는 말. 혼자 가는 여행에 자유 방을 권할 때 쓴다. 휴대폰에서는 앞 문장(lead)만 보인다 */
  tip?: { lead: string; more: string };
}[] = [
  {
    value: "COORDINATED",
    label: "조율 방",
    tagline: "다 같이 맞춰 가는 여행",
    desc: "설문으로 서로 바라는 걸 먼저 모으고, 갈리는 건 투표로 정해요. 가고 싶은 곳은 응답 기한 안에 모두 가고 싶어하면, 기한이 지나면 최소 2명이 응답하고 응답자 과반수가 가고 싶어할 때 확정돼요.",
    features: ["설문과 같이 정하기(투표)", "가고 싶은 곳은 모두 가고 싶어하면 확정, 기한 뒤엔 최소 2명 응답 + 과반수로", "일정은 최종 확정 투표로 마무리", "초대 링크로 친구 합류"],
    menus: ["여행 홈", "설문", "같이 정하기", "가고 싶은 곳", "일정", "새 소식"],
    goodFor: "예산이나 숙소 취향이 갈릴 것 같을 때",
  },
  {
    value: "FREE",
    label: "자유 방",
    tagline: "편하게 바로 짜는 여행",
    desc: "설문이나 투표 없이, 누구나 장소·일정·메모를 바로 올리고 고쳐요.",
    tip: {
      lead: "혼자 떠나는 여행이라면 자유 방을 추천해요.",
      more: "초대 링크를 보내지 않으면 나만 쓰는 방이고, 나중에 친구를 부를 수도 있어요.",
    },
    features: ["메모 보드로 준비물·예약 정리", "가고 싶은 곳은 올리면 바로 확정", "일정은 언제든 같이 수정", "초대 링크로 친구 합류"],
    menus: ["여행 홈", "메모 보드", "가고 싶은 곳", "일정", "새 소식"],
    goodFor: "손발이 잘 맞는 친구들과 가거나, 혼자 떠날 때",
  },
];

/** 방 만들기 첫 단계. 방 종류 둘을 큰 카드로 나란히 보여 주고 하나를 고른다. 휴대폰에서도 두 장을 나란히 두어 한 화면에서 비교한다 */
function RoomTypePicker({ onPick }: { onPick: (type: RoomType) => void }) {
  const photo = PHOTOS.castle;
  return (
    <div className="type-page">
      {/* 사진은 출처를 밝혀야 하는 작품이라 alt와 출처를 함께 둔다. 위에 어두운 막을 깔아 글자와 카드가 읽히게 한다 */}
      <img className="bg" src={photo.src} alt={photo.alt} />
      <span className="scrim" aria-hidden="true" />
      <TopBar loggedIn />
      <main className="page">
        <div className="type-pick-head">
          <h1>어떤 여행방을 만들까요?</h1>
          <p className="muted">방 종류에 따라 쓰는 기능이 달라요. 만든 뒤에는 바꿀 수 없어요</p>
        </div>
        <div className="type-pick">
          {ROOM_TYPES.map((t) => (
            <section key={t.value} className="type-card" aria-labelledby={`type-${t.value}`}>
              <div className="stack" style={{ gap: 6 }}>
                <span className="type-tag">{t.tagline}</span>
                <h2 id={`type-${t.value}`}>{t.label}</h2>
                <p className="muted type-desc">{t.desc}</p>
              </div>
              <ul>
                {t.features.map((f) => (
                  <li key={f}>
                    <svg aria-hidden="true" width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.4" strokeLinecap="round" strokeLinejoin="round">
                      <path d="M5 12.5l4.5 4.5L19 7.5" />
                    </svg>
                    {f}
                  </li>
                ))}
              </ul>
              <div className="type-menus">
                <span className="muted">방에 들어가면 보이는 메뉴</span>
                <div>
                  {t.menus.map((m) => (
                    <span key={m} className="type-menu">
                      {m}
                    </span>
                  ))}
                </div>
              </div>
              <p className="type-good">
                <span className="muted">이럴 때 좋아요</span>
                <br />
                {t.goodFor}
                {t.tip && (
                  <>
                    <br />
                    <span className="type-tip">
                      {t.tip.lead}
                      <span className="type-tip-more"> {t.tip.more}</span>
                    </span>
                  </>
                )}
              </p>
              <button type="button" className="btn btn-accent btn-lg btn-block" onClick={() => onPick(t.value)}>
                {t.label}으로 만들기
              </button>
            </section>
          ))}
        </div>
        <Link href="/credits" className="type-credit">
          사진: {photo.title}, {photo.author}, {photo.license}
        </Link>
      </main>
    </div>
  );
}

const SURVEY_MS = 3 * 86_400_000;

/** "YYYY-MM-DD" 또는 "YYYY-MM-DDTHH:mm:ss"를 한국 벽시계 숫자 그대로 epoch로. format.ts와 같은 방식이라 브라우저 시간대와 상관없다 */
function wallMs(value: string): number {
  const [date, time = "00:00:00"] = value.split("T");
  const [y, mo, d] = date.split("-").map(Number);
  const [h = 0, mi = 0, s = 0] = time.split(":").map(Number);
  return Date.UTC(y, mo - 1, d, h, mi, Math.floor(s));
}

/** 지금 방을 만들면 설문이 언제 마감되는지. 백엔드 Room.opinionDeadlineAt과 같은 식: 지금+3일과 출발일 0시 중 이른 쪽 */
function surveyDeadline(startDate: string, now: string) {
  const nowMs = wallMs(now);
  const departure = wallMs(startDate);
  const capped = nowMs + SURVEY_MS >= departure;
  const end = capped ? departure : nowMs + SURVEY_MS;
  return { deadline: new Date(end).toISOString().slice(0, 19), durationMs: end - nowMs, capped };
}

/** 설문 기한 한 줄. 출발일이 가까워 3일보다 짧으면 출발일 0시와 남은 시간을 같이 쓴다 */
function surveyDeadlineLabel(startDate: string, now: string): string {
  const s = surveyDeadline(startDate, now);
  return s.capped ? `${dateLabel(startDate)} 0시까지 (약 ${durationLabel(s.durationMs)})` : `${dateTimeLabel(s.deadline)}까지 (3일)`;
}

/** 확인창 안내 한 칸. 머리말은 칸 이름처럼, 본문은 보통 글씨로 그린다 */
function ConfirmNote({ head, children }: { head: string; children: React.ReactNode }) {
  return (
    <>
      <span className="cf-note-head">{head}</span>
      <span className="cf-note-body">{children}</span>
    </>
  );
}

// 브라우저 기본 날짜 칸은 브라우저 언어에 따라 mm/dd/yyyy로 보인다.
// 달력은 브라우저 것을 그대로 쓰고, 칸에 보이는 글자만 YYYY/MM/DD로 그린다.
function DateField({
  id,
  value,
  min,
  max,
  onChange,
}: {
  id: string;
  value: string;
  min: string;
  max: string;
  onChange: (value: string) => void;
}) {
  const ref = useRef<HTMLInputElement>(null);
  const [focused, setFocused] = useState(false);
  return (
    <div style={{ position: "relative" }}>
      <div
        className="in"
        aria-hidden="true"
        style={{
          display: "flex",
          alignItems: "center",
          justifyContent: "space-between",
          outline: focused ? "2px solid var(--accent)" : undefined,
          outlineOffset: -2,
        }}
      >
        <span>{value ? value.replaceAll("-", "/") : "YYYY/MM/DD"}</span>
        <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round">
          <rect x="3" y="5" width="18" height="16" rx="2" />
          <path d="M16 3v4M8 3v4M3 11h18" />
        </svg>
      </div>
      {/* 진짜 입력칸은 보이지 않게 위에 겹쳐 두고, 누르면 달력을 연다 */}
      <input
        ref={ref}
        id={id}
        type="date"
        min={min}
        max={max}
        value={value}
        onChange={(e) => onChange(e.target.value)}
        onClick={() => {
          try {
            ref.current?.showPicker();
          } catch {
            // showPicker를 못 쓰는 브라우저는 기본 동작에 맡긴다
          }
        }}
        onFocus={() => setFocused(true)}
        onBlur={() => setFocused(false)}
        required
        style={{ position: "absolute", inset: 0, width: "100%", height: "100%", opacity: 0, cursor: "pointer" }}
      />
    </div>
  );
}

export default function NewRoomPage() {
  const router = useRouter();
  const toLogin = useLoginRedirect();
  const { confirm, dialog } = useConfirm();
  const today = todayKst();
  // 백엔드 규칙: 출발일 0시가 지금부터 24시간 넘게 남아야 하고, 1년 안이어야 하고, 31일까지
  const minStart = addDays(today, 2);
  const maxStart = addDays(today, 364);
  const [name, setName] = useState("");
  const [destination, setDestination] = useState("");
  const [startDate, setStartDate] = useState(minStart);
  const [endDate, setEndDate] = useState(addDays(minStart, 2));
  // 첫 화면에서 방 종류를 고르기 전에는 null이다
  const [type, setType] = useState<RoomType | null>(null);
  const coordinated = type === "COORDINATED";
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  // 설문 기한은 고른 출발일과 지금 시각으로 정해져서, 화면을 열어 둔 사이에도 맞도록 1분마다 다시 잰다
  const now = useNowKst();

  const days = useMemo(() => (endDate >= startDate ? tripDays(startDate, endDate) : 0), [startDate, endDate]);
  // 들어오자마자 로그인을 확인한다. 로그인이 안 됐으면(401) useApi가 /login?next=/rooms/new로 보낸다
  const me = useMe();

  // 로그인 확인 전에는 방 종류 카드나 로그인한 상단 바를 먼저 보여 주지 않는다
  if (me.loading) {
    return (
      <main className="page">
        <Loading label="로그인을 확인하는 중이에요" />
      </main>
    );
  }
  if (me.error) {
    return (
      <main className="page stack" style={{ gap: 12, maxWidth: 480, margin: "0 auto", paddingTop: 80 }}>
        <Notice kind="err">로그인 정보를 확인하지 못했어요. 잠시 뒤 다시 시도해 주세요.</Notice>
        <div className="row">
          <button type="button" className="btn btn-accent btn-sm" onClick={() => void me.reload()}>
            다시 시도
          </button>
          <Link href="/rooms" className="btn btn-line btn-sm">
            내 여행으로 돌아가기
          </Link>
        </div>
      </main>
    );
  }
  // 로그인 화면으로 가는 중
  if (!me.data) return null;

  if (type === null) return <RoomTypePicker onPick={setType} />;
  const picked = ROOM_TYPES.find((t) => t.value === type)!;

  async function onSubmit(e: React.FormEvent) {
    e.preventDefault();
    if (type === null) return;
    if (days < 1 || days > 31) {
      setError("여행 기간은 1일부터 31일까지예요. 오는 날을 다시 골라 주세요.");
      return;
    }
    const nowAtSubmit = nowKst();
    const surveyAtSubmit = surveyDeadline(startDate, nowAtSubmit);
    const agreed = await confirm({
      title: "방 만들기 전에 확인해 주세요",
      notes: [
        // 설문 기한은 조율 방에만 있다. 확인을 누르는 지금 시각으로 다시 잰다
        ...(coordinated
          ? [
              // 백엔드: 출발 3일 안 남은 방(capped)은 의견 마감 배치(RoomRepository.findRoomIdsPastOpinionDeadline)를 타지 않아
              // 출발일 0시까지 전원이 제출해야 설문이 마감되고, 못 모이면 D-day 최종 집계에서 방이 닫힌다(AgendaService.runFinalTally).
              // 여유가 있는 방(!capped)은 기한까지 제출 0건이면 닫히고, 1건 이상이면 안 낸 사람을 빼고 마감된다(Room.closeSurveyIfReady)
              <ConfirmNote key="survey" head="설문 기한">
                {surveyDeadlineLabel(startDate, nowAtSubmit)}이에요.{" "}
                {surveyAtSubmit.capped
                  ? "출발일 0시까지 모두 설문을 내지 않거나, 일정이 확정되지 않으면 방이 닫혀요."
                  : "기한까지 아무도 설문을 내지 않거나, 출발일 0시까지 일정이 확정되지 않으면 방이 닫혀요."}
              </ConfirmNote>,
              <ConfirmNote key="place" head="가고 싶은 곳 응답 기한">
                후보마다 출발까지 남은 시간의 1/3(최소 6시간, 최대 7일) 동안 응답을 받아요. 기한이 지나면 응답 안 한 멤버는 미응답이 되고, 최소 2명이 응답하고 응답자 과반수가 가고 싶어할 때 확정돼요(멤버가 1명인 방은 혼자 눌러도 확정돼요).
              </ConfirmNote>,
            ]
          : []),
        <ConfirmNote key="fixed" head="만든 뒤에는 못 바꿔요">
          방 이름, 여행지, 날짜, 방 종류는 바꿀 수 없어요.
        </ConfirmNote>,
        <ConfirmNote key="limit" head="인원">
          한 방에 10명까지 들어올 수 있어요.
        </ConfirmNote>,
      ],
      confirmLabel: "확인",
      cancelLabel: "취소",
    });
    if (!agreed) return;

    setBusy(true);
    setError(null);
    try {
      const room = await api.createRoom({ name: name.trim(), destination: destination.trim(), startDate, endDate, type });
      router.replace(`/rooms/${room.roomId}`);
    } catch (err) {
      if (err instanceof ApiError && err.status === 401) {
        toLogin();
        return;
      }
      setError(errorMessage(err));
      setBusy(false);
    }
  }

  return (
    <AuthShell
      photo="castle"
      big={
        coordinated ? (
          <>
            친구들 취향이
            <br />
            착착 맞는 여행
          </>
        ) : (
          <>
            편하게 바로
            <br />
            짜는 여행
          </>
        )
      }
      sub={coordinated ? "설문으로 서로 바라는 걸 먼저 모으고, 갈리는 건 같이 정해요" : "설문이나 투표 없이 장소·일정·메모를 바로 올려요"}
    >
      <div>
        <h1>새 여행방 만들기</h1>
        <p className="muted" style={{ marginTop: 6 }}>
          {type === "COORDINATED"
            ? "방을 만들면 초대 링크가 생겨요. 링크로 들어온 친구는 설문부터 시작해요"
            : "방을 만들면 초대 링크가 생겨요. 링크로 들어온 친구는 바로 같이 써요. 혼자 쓸 거라면 링크를 보내지 않으면 돼요"}
        </p>
      </div>
      <form onSubmit={onSubmit} className="stack" style={{ gap: 16 }}>
        <div className="type-chosen">
          <span>
            <b>{picked.label}</b>
            <span className="small muted"> · {picked.tagline}</span>
          </span>
          <button type="button" className="linkbtn small" onClick={() => setType(null)}>
            방 종류 다시 고르기
          </button>
        </div>
        <div className="f">
          <label htmlFor="name">여행 이름</label>
          <input id="name" className="in" maxLength={50} placeholder="예: 오사카 겨울 여행" value={name} onChange={(e) => setName(e.target.value)} required />
        </div>
        <div className="f">
          <label htmlFor="dest">여행지</label>
          <input id="dest" className="in" maxLength={50} placeholder="예: 일본 오사카" value={destination} onChange={(e) => setDestination(e.target.value)} required />
        </div>
        <div style={{ display: "grid", gridTemplateColumns: "1fr 1fr", gap: 12 }}>
          <div className="f">
            <label htmlFor="start">가는 날</label>
            <DateField
              id="start"
              min={minStart}
              max={maxStart}
              value={startDate}
              onChange={(v) => {
                setStartDate(v);
                if (endDate < v) setEndDate(v);
              }}
            />
          </div>
          <div className="f">
            <label htmlFor="end">오는 날</label>
            <DateField id="end" min={startDate} max={addDays(startDate, 30)} value={endDate} onChange={setEndDate} />
          </div>
        </div>
        <p className="small muted">
          {days > 0 ? `${tripLength(startDate, endDate)} 여행이에요. ` : ""}출발까지 24시간 넘게 남았고, 1년 안에 떠나는 여행만 만들 수 있어요
        </p>
        <div className="stack" style={{ gap: 8 }}>
          {/* 설문이 먼저 열리므로 설문 안내를 장소 기한 카드보다 앞에 둔다. 고른 출발일로 바로 다시 계산한다 */}
          {coordinated && startDate && (
            <div className="notice">
              <b>설문은 {surveyDeadlineLabel(startDate, now)}</b>
              <br />
              <span className="small muted">
                {surveyDeadline(startDate, now).capped
                  ? "출발일이 가까워 3일보다 짧아요. 출발일 0시까지 모두 설문을 내지 않으면 방이 닫혀요"
                  : "방을 만든 때부터 3일 동안 의견을 모아요"}
              </span>
            </div>
          )}
          {days > 0 && (
            <div className="notice">
              <b>{coordinated ? `가고 싶은 곳 후보는 ${days * 10}곳까지` : `가고 싶은 곳은 ${days * 10}곳까지`}</b>
              <br />
              <span className="small muted">여행 하루당 10곳씩이에요. 일정도 하루 10칸까지예요</span>
            </div>
          )}
        </div>
        {/* 조율 방만 장소 후보에 응답 기한이 있다. 설문 다음 단계라 설문 안내 뒤에 둔다 */}
        {coordinated && startDate && <PlaceDeadlineNotice startDate={startDate} variant="create" />}
        {error && <Notice kind="err">{error}</Notice>}
        <button type="submit" className="btn btn-accent btn-lg" disabled={busy}>
          {busy ? "만드는 중" : "방 만들기"}
        </button>
      </form>
      {dialog}
    </AuthShell>
  );
}

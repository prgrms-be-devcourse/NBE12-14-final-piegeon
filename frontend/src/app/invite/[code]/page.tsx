"use client";

import Link from "next/link";
import { useParams, useRouter } from "next/navigation";
import { useState, type CSSProperties } from "react";
import { PlaceDeadlineNotice } from "@/components/PlaceDeadlineNotice";
import { isCoordinated } from "@/components/room";
import { Loading, Notice, PlaneIcon } from "@/components/ui";
import { ApiError, api, errorMessage } from "@/lib/api";
import { dDay, dateLabel, tripLength } from "@/lib/format";
import { useApi } from "@/lib/hooks";

export default function InvitePage() {
  const { code } = useParams<{ code: string }>();
  const router = useRouter();
  const preview = useApi(`invite:${code}`, () => api.invitePreview(code));
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const here = `/invite/${encodeURIComponent(code)}`;

  async function join() {
    setBusy(true);
    setError(null);
    try {
      const res = await api.join(code);
      router.replace(res.surveyRequired ? `/rooms/${res.roomId}/survey` : `/rooms/${res.roomId}`);
    } catch (err) {
      if (err instanceof ApiError && err.status === 401) {
        router.replace(`/login?next=${encodeURIComponent(here)}`);
        return;
      }
      setError(
        err instanceof ApiError && err.code === "ROOM_CAPACITY_EXCEEDED"
          ? "방 정원(최대 10명)이 초과되어 입장할 수 없습니다."
          : errorMessage(err),
      );
      setBusy(false);
    }
  }

  const p = preview.data;
  const coordinated = p ? isCoordinated(p) : true;
  // 자유 방은 늘 PLANNING이라 조율 안내가 맞지 않다. 만료만 알린다
  const statusNotice = p && (coordinated || p.status === "EXPIRED") && {
    SURVEYING: "설문 진행 중입니다.",
    PLANNING: "일정 조율 중입니다. 하고 싶은 것과 피할 것 설문을 남겨주세요!",
    REVIEWING: "일정 조율 완료! 지금 최종 일정 투표를 진행하고 있어요.",
    FINALIZED: "모든 일정이 최종 확정되었습니다. 확정된 계획표를 확인하세요!",
    EXPIRED: "만료된 초대입니다.",
  }[p.status];
  return (
    <div style={{ minHeight: "100vh", display: "flex", alignItems: "center", justifyContent: "center", padding: "32px 16px" }}>
      {/* 초대장도 여행 목록과 같은 비행기 표 모양. 절취선 위는 여행지, 아래는 초대 내용 */}
      <main
        className={p ? "ticket" : "card"}
        style={p ? ({ width: "100%", maxWidth: 520, "--cut": "120px" } as CSSProperties) : { width: "100%", maxWidth: 520, padding: 0, overflow: "hidden", gap: 0 }}
      >
        {preview.loading && <Loading />}
        {preview.error && (
          <div className="stack" style={{ padding: 28 }}>
            <h1 style={{ margin: 0, fontSize: 26 }}>초대를 찾지 못했어요</h1>
            <p className="muted">{preview.error.code === "INVITE_CODE_NOT_FOUND" ? "코드가 맞는지 다시 확인해 주세요." : preview.error.message}</p>
            <Link href="/rooms" className="btn btn-line">
              내 여행방으로
            </Link>
          </div>
        )}
        {p && (
          <>
            <div className="ticket-stub" style={{ padding: "20px 28px 16px" }}>
              <span className="tk-top">
                <span className="dd">{dDay(p.startDate, p.endDate)}</span>
                <PlaneIcon size={30} />
              </span>
              <span className="dest" style={{ fontSize: 30 }}>
                {p.destination}
              </span>
            </div>
            <span className="ticket-cut" aria-hidden="true" />
            <div className="stack" style={{ padding: "24px 28px 28px", gap: 20 }}>
              <div className="stack" style={{ gap: 6 }}>
                <span className="small muted">착착 여행방 초대</span>
                <h1 style={{ margin: 0, fontSize: 30 }}>{p.name}</h1>
                <p>
                  {p.destination}, {dateLabel(p.startDate)}부터 {tripLength(p.startDate, p.endDate)}, <b>{dDay(p.startDate, p.endDate)}</b>
                </p>
                <p className="small muted">지금 {p.memberCount}명이 기다리고 있어요</p>
              </div>
              {statusNotice && <Notice kind="warn">{statusNotice}</Notice>}
              {coordinated && (
                <ol className="stack" style={{ margin: 0, paddingLeft: 20, gap: 8 }}>
                  <li>
                    <b>1분 설문부터 해요</b>
                    <br />
                    <span className="small muted">예산, 숙소, 하루 속도, 하고 싶은 것, 피하고 싶은 것</span>
                  </li>
                  <li>
                    <b>갈린 것만 같이 정해요</b>
                  </li>
                  <li>
                    <b>가고 싶은 곳을 모아 일정을 짜요</b>
                    <br />
                    <span className="small muted">기한 안에 모두 원하면, 기한이 지나면 2명 이상 응답 + 응답자 과반수로 확정돼요</span>
                  </li>
                </ol>
              )}
              {/* 나중에 들어오는 멤버도 참여 전에 응답 기한과 미응답 처리를 알 수 있게 한다. 장소를 고르는 단계 전후에만 보인다 */}
              {coordinated && (p.status === "SURVEYING" || p.status === "PLANNING") && <PlaceDeadlineNotice startDate={p.startDate} variant="compact" />}
              {!coordinated && (
                <ol className="stack" style={{ margin: 0, paddingLeft: 20, gap: 8 }}>
                  <li>
                    <b>설문 없이 바로 시작해요</b>
                    <br />
                    <span className="small muted">설문과 투표가 없는 방이에요</span>
                  </li>
                  <li>
                    <b>가고 싶은 곳을 올려 일정을 같이 짜요</b>
                    <br />
                    <span className="small muted">올린 곳은 바로 일정에 넣을 수 있어요</span>
                  </li>
                  <li>
                    <b>준비할 것은 메모 보드에 적어요</b>
                  </li>
                </ol>
              )}
              {error && <Notice kind="err">{error}</Notice>}
              {p.notJoinableReason === "LOGIN_REQUIRED" && (
                <div className="stack" style={{ gap: 8 }}>
                  <Link className="btn btn-accent btn-lg" href={`/login?next=${encodeURIComponent(here)}`}>
                    로그인하고 참여하기
                  </Link>
                  <Link className="btn btn-line btn-lg" href={`/signup?next=${encodeURIComponent(here)}`}>
                    처음이에요, 가입하고 참여하기
                  </Link>
                </div>
              )}
              {p.notJoinableReason === "ALREADY_MEMBER" && (
                <Link className="btn btn-accent btn-lg" href={`/rooms/${p.roomId}`}>
                  이미 참여한 방이에요. 들어가기
                </Link>
              )}
              {p.notJoinableReason === "REJOIN_NOT_ALLOWED" && (
                <Notice kind="warn">이 방에서 나간 적이 있어서 다시 들어갈 수 없어요.</Notice>
              )}
              {p.joinable && (
                <button type="button" className="btn btn-accent btn-lg" onClick={join} disabled={busy}>
                  {busy ? "참여하는 중" : "참여하기"}
                </button>
              )}
            </div>
          </>
        )}
      </main>
    </div>
  );
}

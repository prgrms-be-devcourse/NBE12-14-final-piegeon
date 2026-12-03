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

const FULL_MESSAGE = "방이 가득 찼어요. 한 방에는 10명까지 들어갈 수 있어요.";
const EXPIRED_MESSAGE = "조율을 마치지 못해 끝난 여행방이라 들어갈 수 없어요.";

/** 초대받은 사람이 들어오면 memberCount + 1명이 된다. 2인 방에서는 과반수가 곧 2명 전원이다 */
function placeRuleCopy(memberCount: number): string {
  if (memberCount <= 1) {
    return "기한이 지나도 두 명 모두 가고 싶어해야 확정돼요";
  }
  return "기한 안에 모두 원하면, 기한이 지나면 최소 2명 응답 + 응답자 과반수로 확정돼요";
}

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
          ? FULL_MESSAGE
          : err instanceof ApiError && err.code === "ROOM_EXPIRED"
            ? EXPIRED_MESSAGE
            : errorMessage(err),
      );
      setBusy(false);
    }
  }

  const p = preview.data;
  const coordinated = p ? isCoordinated(p) : true;
  // 자유 방은 늘 PLANNING이라 조율 안내가 맞지 않다. 만료만 알린다. 만료로 못 들어가면 아래 사유 안내가 같은 말을 하니 뺀다
  const statusNotice = p && (coordinated || p.status === "EXPIRED") && p.notJoinableReason !== "ROOM_EXPIRED" && {
    SURVEYING: p.surveyClosedAt ? "설문을 마치고 갈린 것을 같이 정하는 중이에요." : "지금 설문을 모으는 중이에요.",
    PLANNING: "설문·조율을 마치고 가고 싶은 곳을 모아 일정을 짜는 중이에요.",
    REVIEWING: "일정을 다 짜고 최종 확정 투표를 하는 중이에요.",
    FINALIZED: "일정이 모두 확정됐어요. 들어가면 확정된 계획을 볼 수 있어요.",
    EXPIRED: "조율을 마치지 못해 끝난 여행방이에요.",
  }[p.status];
  const closedOrFull =
    p !== undefined &&
    (p.status === "EXPIRED" ||
      p.status === "FINALIZED" ||
      p.notJoinableReason === "ROOM_EXPIRED" ||
      p.notJoinableReason === "ROOM_CAPACITY_EXCEEDED");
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
                <p className="small muted">
                  {closedOrFull ? `참여 멤버 ${p.memberCount}명` : `지금 ${p.memberCount}명이 기다리고 있어요`}
                </p>
              </div>
              {statusNotice && <Notice kind="warn">{statusNotice}</Notice>}
              {coordinated && p.status === "SURVEYING" && !p.surveyClosedAt && (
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
                    <span className="small muted">{placeRuleCopy(p.memberCount)}</span>
                  </li>
                </ol>
              )}
              {coordinated && p.status === "SURVEYING" && p.surveyClosedAt && (
                <ol className="stack" style={{ margin: 0, paddingLeft: 20, gap: 8 }}>
                  <li>
                    <b>설문은 마감됐고, 갈린 것만 같이 정하는 중이에요</b>
                    <br />
                    <span className="small muted">들어가서 내 설문 의견을 남겨 두면 다시 투표할 때 선지에 들어가요</span>
                  </li>
                  <li>
                    <b>모두 정해지면 가고 싶은 곳을 모아 일정을 짜요</b>
                    <br />
                    <span className="small muted">{placeRuleCopy(p.memberCount)}</span>
                  </li>
                  <li>
                    <b>일정이 완성되면 최종 투표로 확정해요</b>
                  </li>
                </ol>
              )}
              {coordinated && p.status === "PLANNING" && (
                <ol className="stack" style={{ margin: 0, paddingLeft: 20, gap: 8 }}>
                  <li>
                    <b>가고 싶은 곳 후보에 반응하거나 새 장소를 제안해요</b>
                    <br />
                    <span className="small muted">설문·조율은 끝났어요. {placeRuleCopy(p.memberCount)}</span>
                  </li>
                  <li>
                    <b>확정된 장소로 일정을 짜요</b>
                    <br />
                    <span className="small muted">날짜별로 순서를 정하고 시간과 메모를 적어요</span>
                  </li>
                  <li>
                    <b>최종 투표로 일정을 확정해요</b>
                    <br />
                    <span className="small muted">모두 동의하면 우리 여행 계획이 완성돼요</span>
                  </li>
                </ol>
              )}
              {coordinated && p.status === "REVIEWING" && (
                <ol className="stack" style={{ margin: 0, paddingLeft: 20, gap: 8 }}>
                  <li>
                    <b>일정 초안이 올라와 최종 확정 투표 중이에요</b>
                    <br />
                    <span className="small muted">지금은 일정이 잠겨 있고, 모두 동의하면 여행 계획이 확정돼요</span>
                  </li>
                  <li>
                    <b>방에 들어가면 짜인 일정과 투표 현황을 볼 수 있어요</b>
                    <br />
                    <span className="small muted">이미 열린 투표에는 새로 들어온 멤버가 표를 낼 수 없고, 일정이 다시 열리면 함께 고칠 수 있어요</span>
                  </li>
                </ol>
              )}
              {/* 나중에 들어오는 멤버도 참여 전에 응답 기한과 미응답 처리를 알 수 있게 한다. 장소는 PLANNING부터 올리니 설문 단계에선 위 3번 줄로 충분하다 */}
              {coordinated && p.status === "PLANNING" && <PlaceDeadlineNotice startDate={p.startDate} variant="compact" />}
              {!coordinated && p.status !== "EXPIRED" && (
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
              {/* 로그인하면 이 화면으로 돌아와 참여하기를 한 번 더 누른다. 버튼 이름이 바로 참여된다고 오해하지 않게 한다 */}
              {p.notJoinableReason === "LOGIN_REQUIRED" && (
                <div className="stack" style={{ gap: 8 }}>
                  <span className="small muted">로그인하면 이 화면으로 돌아와 참여할 수 있어요</span>
                  <Link className="btn btn-accent btn-lg" href={`/login?next=${encodeURIComponent(here)}`}>
                    로그인하기
                  </Link>
                  <Link className="btn btn-line btn-lg" href={`/signup?next=${encodeURIComponent(here)}`}>
                    처음이에요, 가입하기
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
              {(p.notJoinableReason === "ROOM_EXPIRED" || p.notJoinableReason === "ROOM_CAPACITY_EXCEEDED") && (
                <>
                  <Notice kind="warn">{p.notJoinableReason === "ROOM_EXPIRED" ? EXPIRED_MESSAGE : FULL_MESSAGE}</Notice>
                  <Link href="/rooms" className="btn btn-line btn-lg">
                    내 여행방으로
                  </Link>
                </>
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

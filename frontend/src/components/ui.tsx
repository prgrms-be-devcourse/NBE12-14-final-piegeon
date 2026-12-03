"use client";

import { useState } from "react";
import { initial } from "@/lib/format";
import { useTheme } from "@/lib/hooks";

export function Avatar({ name, size }: { name: string; size?: "s" | "l" }) {
  return (
    <span className={size ? `av ${size}` : "av"} title={name} aria-hidden="true">
      {initial(name)}
    </span>
  );
}

/** 겹쳐 놓은 아바타. 이름은 화면 읽기 프로그램에 한 번에 읽힌다 */
export function Faces({ names, max = 5 }: { names: string[]; max?: number }) {
  const shown = names.slice(0, max);
  return (
    <span className="faces" aria-label={names.join(", ")} role="img">
      {shown.map((n, i) => (
        <Avatar key={`${n}-${i}`} name={n} size="s" />
      ))}
      {names.length > max && <span className="av s">+{names.length - max}</span>}
    </span>
  );
}

/** 비행기 선 아이콘. 사진 대신 여행 티켓에 쓰는 표시라 스크린 리더에는 읽히지 않는다 */
export function PlaneIcon({ size = 24, strokeWidth = 1.5 }: { size?: number; strokeWidth?: number }) {
  return (
    <svg width={size} height={size} viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth={strokeWidth} strokeLinecap="round" strokeLinejoin="round" aria-hidden="true" style={{ flex: "none" }}>
      <path d="M17.8 19.2 16 11l3.5-3.5C21 6 21.5 4 21 3c-1-.5-3 0-4.5 1.5L13 8 4.8 6.2c-.5-.1-.9.1-1.1.5l-.3.5c-.2.5-.1 1 .3 1.3L9 12l-2 3H4l-1 1 3 2 2 3 1-1v-3l3-2 3.5 5.3c.3.4.8.5 1.3.3l.5-.2c.4-.3.6-.7.5-1.2z" />
    </svg>
  );
}

/** 완료·일치 표시용 체크 아이콘. 크기는 놓인 곳의 CSS(.st-bd, .st-line, .help.ok)에서 맞춘다 */
export function CheckIcon() {
  return (
    <svg viewBox="0 0 16 16" fill="none" stroke="currentColor" strokeWidth="2.6" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
      <path d="M3.5 8.5l3 3 6-6.5" />
    </svg>
  );
}

export function Notice({
  kind,
  children,
}: {
  kind?: "err" | "ok" | "warn";
  children: React.ReactNode;
}) {
  return (
    <div className={kind ? `notice ${kind}` : "notice"} role={kind === "err" ? "alert" : "status"}>
      {children}
    </div>
  );
}

/**
 * 불러오는 동안 보여 줄 빈 틀(스켈레톤). 글자 대신 곧 나올 제목·카드 자리를 흐리게 그린다.
 * 화면 읽기 프로그램에는 label을 읽어 준다. 금방 끝나는 요청에서 번쩍이지 않게 잠깐 늦게 나타난다(globals.css .skel)
 * 보통은 이미 그려진 제목 밑에 놓이므로 카드 자리만 그린다. 제목까지 비어 있는 화면이면 withTitle로 제목 자리도 그린다
 */
export function Loading({ label = "불러오는 중이에요", withTitle = false }: { label?: string; withTitle?: boolean }) {
  return (
    <div className="skel" role="status" aria-busy="true">
      <span className="sr-only">{label}</span>
      {withTitle && (
        <>
          <span className="skel-bar title" style={{ width: "36%" }} />
          <span className="skel-bar thin" style={{ width: "64%" }} />
        </>
      )}
      <span className="skel-card">
        <span className="skel-bar" style={{ width: "48%" }} />
        <span className="skel-bar thin" style={{ width: "82%" }} />
      </span>
      <span className="skel-card">
        <span className="skel-bar" style={{ width: "40%" }} />
        <span className="skel-bar thin" style={{ width: "70%" }} />
      </span>
      <span className="skel-card">
        <span className="skel-bar" style={{ width: "54%" }} />
        <span className="skel-bar thin" style={{ width: "60%" }} />
      </span>
    </div>
  );
}

/** 화이트/블랙 바꾸기. 지금 화이트면 달(블랙으로), 블랙이면 해(화이트로)를 보여 준다 */
export function ThemeToggle() {
  const [theme, toggle] = useTheme();
  const toDark = theme === "light";
  const label = toDark ? "블랙 화면으로 바꾸기" : "화이트 화면으로 바꾸기";
  return (
    <button type="button" className="btn btn-ghost btn-icon" onClick={toggle} aria-label={label} title={label}>
      {toDark ? (
        <svg aria-hidden="true" width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round">
          <path d="M20 14.5A8.5 8.5 0 0 1 9.5 4 8.5 8.5 0 1 0 20 14.5z" />
        </svg>
      ) : (
        <svg aria-hidden="true" width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round">
          <circle cx="12" cy="12" r="4" />
          <path d="M12 2v2M12 20v2M4.9 4.9l1.4 1.4M17.7 17.7l1.4 1.4M2 12h2M20 12h2M4.9 19.1l1.4-1.4M17.7 6.3l1.4-1.4" />
        </svg>
      )}
    </button>
  );
}

/** 글자를 복사하는 버튼. 복사가 막힌 환경이면 글자를 보여 줘서 직접 복사하게 한다 */
export function CopyButton({ text, label }: { text: string; label: string }) {
  const [state, setState] = useState<"idle" | "done" | "fail">("idle");
  return (
    <span className="stack" style={{ gap: 6 }}>
      <button
        type="button"
        className="btn btn-line"
        onClick={async () => {
          try {
            await navigator.clipboard.writeText(text);
            setState("done");
            setTimeout(() => setState("idle"), 1600);
          } catch {
            setState("fail");
          }
        }}
      >
        {state === "done" ? "복사했어요" : label}
      </button>
      {state === "fail" && (
        <input className="in" readOnly value={text} onFocus={(e) => e.currentTarget.select()} aria-label={label} />
      )}
    </span>
  );
}

"use client";

import { useCallback, useEffect, useId, useRef, useState } from "react";

export interface ConfirmOptions {
  title: string;
  body?: string;
  /** 누르기 전에 꼭 알아야 할 점. 본문 아래에 따로 눈에 띄게 보여 준다. 일부 글자를 강조하려면 요소로 넘긴다 */
  notes?: React.ReactNode[];
  /** 본문 아래에 그릴 추가 내용 (예: 일차 요약) */
  extra?: React.ReactNode;
  /**
   * 하나씩 체크해야 하는 안내(방 만들기). 한 번에 한 항목만 펼쳐 보이고, "확인했어요"를 체크하면 다음 항목이 열린다.
   * 모두 체크해야 확인 버튼이 켜진다. 길게 늘어놓으면 읽지 않고 확인을 눌러서 이렇게 나눴다
   */
  checks?: { head: string; body: React.ReactNode }[];
  confirmLabel: string;
  cancelLabel?: string;
}

/**
 * 브라우저 기본 확인창(window.confirm) 대신 쓰는 확인창.
 * `if (!(await confirm({...}))) return;`처럼 쓰고, 확인을 누르면 true, 취소·Esc·바깥을 누르면 false다.
 * 돌려준 dialog를 화면 어딘가에 그려 둬야 한다. showModal로 열어서 어디에 두든 화면 맨 위에 뜬다.
 * 확인창이 떠 있는 동안 물어보던 일이 의미 없어지면(예: 다른 멤버가 먼저 해서 화면이 바뀜) cancel()로 닫는다.
 * dialog를 그리지 않는 것만으로는 닫히지 않아서, 다시 그리는 순간 예전 확인창이 그대로 뜬다.
 */
export function useConfirm() {
  const [options, setOptions] = useState<ConfirmOptions | null>(null);
  const resolver = useRef<((ok: boolean) => void) | null>(null);

  const confirm = useCallback(
    (next: ConfirmOptions) =>
      new Promise<boolean>((resolve) => {
        // 열려 있던 확인창이 있으면 취소로 끝낸다
        resolver.current?.(false);
        resolver.current = resolve;
        setOptions(next);
      }),
    [],
  );

  const close = useCallback((ok: boolean) => {
    resolver.current?.(ok);
    resolver.current = null;
    setOptions(null);
  }, []);

  /** 열려 있는 확인창을 취소로 닫는다. 열려 있지 않으면 아무 일도 하지 않는다 */
  const cancel = useCallback(() => close(false), [close]);

  const dialog = options ? <ConfirmDialog options={options} onClose={close} /> : null;
  return { confirm, dialog, cancel };
}

function ConfirmDialog({ options, onClose }: { options: ConfirmOptions; onClose: (ok: boolean) => void }) {
  const ref = useRef<HTMLDialogElement>(null);
  const titleId = useId();
  const bodyId = useId();
  const checks = options.checks ?? [];
  // 앞에서부터 몇 개를 체크했는지. 체크는 순서대로만 하므로 개수 하나로 충분하다
  const [checked, setChecked] = useState(0);
  const allChecked = checked >= checks.length;
  const okRef = useRef<HTMLButtonElement>(null);

  // 마지막 항목을 체크하면 체크 칸이 사라지니 초점을 켜진 확인 버튼으로 옮긴다
  useEffect(() => {
    if (checks.length > 0 && checked === checks.length) okRef.current?.focus();
  }, [checked, checks.length]);

  useEffect(() => {
    const d = ref.current;
    if (!d || d.open) return;
    d.showModal();
    // 되돌릴 수 없는 일이 많아서 Enter를 바로 눌러도 실행되지 않게 한다.
    // 취소 버튼에 초점을 두면 휴대폰에서 취소에 테두리가 그려져 눌린 것처럼 보여서, 버튼 대신 확인창 자체에 초점을 둔다
    d.focus();
  }, []);

  return (
    <dialog
      ref={ref}
      className="confirm"
      tabIndex={-1}
      aria-labelledby={titleId}
      aria-describedby={options.body ? bodyId : undefined}
      // Esc를 누르면 브라우저가 닫기 전에 취소로 끝낸다
      onCancel={(e) => {
        e.preventDefault();
        onClose(false);
      }}
      // 안쪽이 창을 꽉 채워서, dialog 자신이 눌렸으면 바깥 어두운 곳을 누른 것이다
      onClick={(e) => {
        if (e.target === e.currentTarget) onClose(false);
      }}
    >
      <div className="cf-in">
        <h2 id={titleId} className="cf-title">
          {options.title}
        </h2>
        {options.body && (
          <p id={bodyId} className="cf-body">
            {options.body}
          </p>
        )}
        {options.notes && options.notes.length > 0 && (
          <ul className="cf-notes">
            {/* 요소는 key로 쓸 글자가 없어 순서로 구분한다. 확인창이 떠 있는 동안 목록은 바뀌지 않는다 */}
            {options.notes.map((n, i) => (
              <li key={i}>{n}</li>
            ))}
          </ul>
        )}
        {checks.length > 0 && <CheckList checks={checks} checked={checked} onChange={setChecked} />}
        {options.extra}
        <div className="cf-acts">
          <button type="button" className="btn btn-line" onClick={() => onClose(false)}>
            {options.cancelLabel ?? "취소"}
          </button>
          <button ref={okRef} type="button" className="btn btn-accent" disabled={!allChecked} onClick={() => onClose(true)}>
            {options.confirmLabel}
          </button>
        </div>
      </div>
    </dialog>
  );
}

/**
 * 하나씩 체크하는 안내 목록. 체크한 항목은 머리말 한 줄로 접고, 다음 항목을 펼친다.
 * 접힌 항목을 누르면 그 항목부터 다시 펼쳐 읽을 수 있다(그 뒤 체크는 풀린다).
 */
function CheckList({
  checks,
  checked,
  onChange,
}: {
  checks: { head: string; body: React.ReactNode }[];
  checked: number;
  onChange: (next: number) => void;
}) {
  const boxRef = useRef<HTMLInputElement>(null);
  const moved = useRef(false);
  const left = checks.length - checked;

  // 체크하면 지금 칸이 사라져 초점이 갈 곳을 잃는다. 키보드로도 이어서 체크할 수 있게 다음 칸으로 옮긴다.
  // 처음 열릴 때는 옮기지 않는다. 확인창 자체에 초점을 두어 Enter를 바로 눌러도 아무 일이 없게 한 것을 지킨다
  useEffect(() => {
    if (moved.current) boxRef.current?.focus();
  }, [checked]);

  return (
    <div className="cf-checks">
      <p className="cf-progress" aria-live="polite">
        <b>{checked}</b> / {checks.length} 확인{left > 0 && <span> · {left}개 남았어요</span>}
      </p>
      <ol className="cf-check-list">
        {checks.map((c, i) => {
          if (i < checked) {
            return (
              <li key={c.head}>
                <button
                  type="button"
                  className="cf-check-done"
                  aria-label={`${c.head}, 확인함. 누르면 다시 펼쳐요`}
                  onClick={() => {
                    moved.current = true;
                    onChange(i);
                  }}
                >
                  <span>{c.head}</span>
                  <span className="cf-check-mark" aria-hidden="true">
                    ✓ 확인
                  </span>
                </button>
              </li>
            );
          }
          // 아직 차례가 아닌 항목은 그리지 않는다. 한 번에 하나만 읽게 한다
          if (i > checked) return null;
          return (
            <li key={c.head} className="cf-check-open">
              <span className="cf-check-head">{c.head}</span>
              <span className="cf-check-body">{c.body}</span>
              <label className="cf-check-box">
                <input
                  ref={boxRef}
                  type="checkbox"
                  checked={false}
                  onChange={() => {
                    moved.current = true;
                    onChange(i + 1);
                  }}
                />
                확인했어요
              </label>
            </li>
          );
        })}
      </ol>
    </div>
  );
}

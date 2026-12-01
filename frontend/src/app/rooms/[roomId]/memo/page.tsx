"use client";

import Link from "next/link";
import { useEffect, useRef, useState, type CSSProperties } from "react";
import { useConfirm } from "@/components/ConfirmDialog";
import { ROOM_TYPE_LABEL, isCoordinated, useRoom } from "@/components/room";
import { Loading, Notice } from "@/components/ui";
import { api, errorMessage } from "@/lib/api";
import { ago, withObject } from "@/lib/format";
import { topics, useApi } from "@/lib/hooks";
import type { MemoCategoryResponse, MemoResponse } from "@/lib/types";

// 백엔드 한도. 넘으면 서버가 409, 400으로 거절한다
const CATEGORY_LIMIT = 10;
const MEMO_LIMIT = 50;
const NAME_MAX = 30;
const CONTENT_MAX = 500;
/** 메모지를 붙이는 기울기. 순서대로 돌려 쓴다 */
const TILTS = ["-1.2deg", "0.8deg", "-0.4deg", "1.1deg"];

/** 지금 열려 있는 입력칸. 한 번에 하나만 연다 */
type Editing =
  | { kind: "new-category" }
  | { kind: "rename"; categoryId: number }
  | { kind: "new-memo"; categoryId: number }
  | { kind: "memo"; memoId: number }
  | null;

function sameEditing(a: Editing, b: Editing): boolean {
  return JSON.stringify(a) === JSON.stringify(b);
}

export default function MemoPage() {
  const { roomId, room } = useRoom();
  if (isCoordinated(room)) {
    return (
      <>
        <div className="head">
          <div>
            <h1>메모 보드</h1>
          </div>
        </div>
        <Notice>메모 보드는 자유 방에서 써요. 이 방은 {ROOM_TYPE_LABEL.COORDINATED}이라 설문과 같이 정하기로 준비해요.</Notice>
        <div className="row">
          <Link href={`/rooms/${roomId}`} className="btn btn-line">
            여행 홈으로
          </Link>
        </div>
      </>
    );
  }
  return <MemoBoard />;
}

/**
 * 메모 보드. 메모 카테고리가 열이고, 그 안에 메모지를 한 장씩 붙인다.
 * 누구나 쓰고 고치고 지울 수 있다. 다른 멤버가 바꾸면 activity 소식으로 다시 불러온다
 */
function MemoBoard() {
  const { roomId, room } = useRoom();
  const board = useApi(`memo:${roomId}`, () => api.memoBoard(roomId), { live: true, topic: topics.memo });
  const [editing, setEditingState] = useState<Editing>(null);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const { confirm, dialog } = useConfirm();

  const categories = board.data?.categories ?? [];
  const editable = room.status === "PLANNING";
  const full = categories.length >= CATEGORY_LIMIT;

  function setEditing(next: Editing) {
    setError(null);
    setEditingState(next);
  }

  /** 쓰기 요청. 성공하면 보드를 다시 불러와 입력칸을 닫고, 실패하면 입력한 글을 남겨 둔 채 이유를 보여 준다 */
  async function run(action: () => Promise<unknown>): Promise<boolean> {
    setBusy(true);
    setError(null);
    try {
      await action();
      await board.reload();
      setEditingState(null);
      return true;
    } catch (e) {
      setError(errorMessage(e));
      // 다른 멤버가 먼저 지웠으면 지금 보드로 맞춘다
      void board.reload();
      return false;
    } finally {
      setBusy(false);
    }
  }

  async function deleteCategory(c: MemoCategoryResponse) {
    const ok = await confirm({
      title: `${withObject(c.name)} 지울까요?`,
      body: c.memos.length > 0 ? `안에 있는 메모 ${c.memos.length}개도 함께 지워져요.` : "아직 메모가 없는 카테고리예요.",
      notes: ["지운 카테고리와 메모는 되돌릴 수 없어요."],
      confirmLabel: "지우기",
    });
    if (!ok) return;
    void run(() => api.deleteMemoCategory(roomId, c.categoryId));
  }

  async function deleteMemo(m: MemoResponse) {
    const preview = m.content.length > 40 ? `${m.content.slice(0, 40)}…` : m.content;
    const ok = await confirm({
      title: "이 메모를 지울까요?",
      body: `“${preview}”`,
      notes: [`${m.writtenBy.name}님이 쓴 메모예요. 지우면 되돌릴 수 없어요.`],
      confirmLabel: "지우기",
    });
    if (!ok) return;
    void run(() => api.deleteMemo(roomId, m.memoId));
  }

  // 입력칸 밖에서 난 실패(지우기 등)는 보드 위에 보여 준다
  const looseError = error && (editing === null || !isOpenOnBoard(editing, categories)) ? error : null;

  return (
    <>
      <div className="head">
        <div>
          <h1>메모 보드</h1>
          <p>여행 전에 냉장고에 붙여 두듯, 생각난 걸 칸마다 한 장씩 붙여요</p>
        </div>
        {board.data && (
          <div className="row" style={{ gap: 12 }}>
            <span className="small muted">
              {categories.length} / {CATEGORY_LIMIT} 카테고리
            </span>
            {editable && (
              <button
                type="button"
                className="btn btn-line memo-cat-btn"
                disabled={full || busy}
                onClick={() => setEditing({ kind: "new-category" })}
              >
                + 카테고리
              </button>
            )}
          </div>
        )}
      </div>

      {full && editable && <p className="small muted" style={{ marginTop: -8 }}>카테고리는 {CATEGORY_LIMIT}개까지예요. 안 쓰는 카테고리를 지우면 더 만들 수 있어요</p>}
      {board.loading && <Loading />}
      {board.error && <Notice kind="err">{board.error.message}</Notice>}
      {looseError && <Notice kind="err">{looseError}</Notice>}

      {board.data && categories.length === 0 && editing?.kind !== "new-category" && (
        <div className="card empty">
          <b>아직 카테고리가 없어요</b>
          <span>준비물, 맛집, 예약할 것처럼 나눠서 같이 적어 둬요</span>
          {editable && (
            <button type="button" className="btn btn-accent" onClick={() => setEditing({ kind: "new-category" })}>
              첫 카테고리 만들기
            </button>
          )}
        </div>
      )}

      {board.data && (categories.length > 0 || editing?.kind === "new-category") && (
        <div className="memo-board">
          {categories.map((c) => (
            <MemoColumn
              key={c.categoryId}
              category={c}
              editable={editable}
              editing={editing}
              error={error}
              busy={busy}
              setEditing={setEditing}
              onRename={(name) => run(() => api.renameMemoCategory(roomId, c.categoryId, name))}
              onDelete={() => void deleteCategory(c)}
              onAddMemo={(content) => run(() => api.addMemo(roomId, c.categoryId, content))}
              onUpdateMemo={(m, content) => run(() => api.updateMemo(roomId, m.memoId, content))}
              onDeleteMemo={(m) => void deleteMemo(m)}
            />
          ))}
          {editing?.kind === "new-category" && (
            <section className="memo-col" aria-label="새 카테고리">
              <NameForm
                label="새 카테고리"
                initial=""
                submitLabel="만들기"
                busy={busy}
                error={error}
                onCancel={() => setEditing(null)}
                onSubmit={(name) => run(() => api.addMemoCategory(roomId, name))}
              />
            </section>
          )}
        </div>
      )}
      {dialog}
    </>
  );
}

/** 열려 있는 입력칸이 아직 보드에 있는지. 다른 멤버가 그 카테고리나 메모를 지웠으면 입력칸도 사라진다 */
function isOpenOnBoard(editing: NonNullable<Editing>, categories: MemoCategoryResponse[]): boolean {
  switch (editing.kind) {
    case "new-category":
      return true;
    case "rename":
    case "new-memo":
      return categories.some((c) => c.categoryId === editing.categoryId);
    case "memo":
      return categories.some((c) => c.memos.some((m) => m.memoId === editing.memoId));
  }
}

function MemoColumn({
  category,
  editable,
  editing,
  error,
  busy,
  setEditing,
  onRename,
  onDelete,
  onAddMemo,
  onUpdateMemo,
  onDeleteMemo,
}: {
  category: MemoCategoryResponse;
  editable: boolean;
  editing: Editing;
  error: string | null;
  busy: boolean;
  setEditing: (next: Editing) => void;
  onRename: (name: string) => Promise<boolean>;
  onDelete: () => void;
  onAddMemo: (content: string) => Promise<boolean>;
  onUpdateMemo: (memo: MemoResponse, content: string) => Promise<boolean>;
  onDeleteMemo: (memo: MemoResponse) => void;
}) {
  const c = category;
  const renaming = sameEditing(editing, { kind: "rename", categoryId: c.categoryId });
  const adding = sameEditing(editing, { kind: "new-memo", categoryId: c.categoryId });
  const memoFull = c.memos.length >= MEMO_LIMIT;

  return (
    <section className="memo-col" aria-label={`${c.name} 카테고리`}>
      {renaming ? (
        <NameForm
          label="카테고리 이름"
          initial={c.name}
          submitLabel="저장"
          busy={busy}
          error={error}
          onCancel={() => setEditing(null)}
          onSubmit={onRename}
        />
      ) : (
        <div className="memo-col-h">
          <span className="nm">
            <span className="t">{c.name}</span>
            <span className="n">{c.memos.length}장</span>
          </span>
          {editable && (
            <ColumnMenu
              name={c.name}
              disabled={busy}
              onRename={() => setEditing({ kind: "rename", categoryId: c.categoryId })}
              onDelete={onDelete}
            />
          )}
        </div>
      )}

      {c.memos.map((m, i) =>
        sameEditing(editing, { kind: "memo", memoId: m.memoId }) ? (
          <MemoForm
            key={m.memoId}
            label={`${m.writtenBy.name}님의 메모 고치기`}
            initial={m.content}
            submitLabel="저장"
            busy={busy}
            error={error}
            onCancel={() => setEditing(null)}
            onSubmit={(content) => onUpdateMemo(m, content)}
            onDelete={() => onDeleteMemo(m)}
          />
        ) : (
          <button
            key={m.memoId}
            type="button"
            className="memo-card"
            disabled={!editable}
            onClick={() => setEditing({ kind: "memo", memoId: m.memoId })}
            aria-label={`메모 고치기: ${m.content}`}
            style={{ "--tilt": TILTS[i % TILTS.length] } as CSSProperties}
          >
            <span className="memo-pin" aria-hidden="true" />
            <p>{m.content}</p>
            <span className="by">
              {m.writtenBy.name} · {ago(m.createdAt)}
            </span>
          </button>
        ),
      )}

      {adding && (
        <MemoForm
          label={`${c.name}에 붙일 한 장`}
          initial=""
          submitLabel="붙이기"
          busy={busy}
          error={error}
          onCancel={() => setEditing(null)}
          onSubmit={onAddMemo}
        />
      )}
      {editable && !adding && !memoFull && (
        <button
          type="button"
          className="memo-add"
          aria-label={`${c.name}에 메모 작성`}
          onClick={() => setEditing({ kind: "new-memo", categoryId: c.categoryId })}
        >
          메모 작성
        </button>
      )}
      {editable && memoFull && <p className="small muted" style={{ padding: "4px 6px" }}>메모는 카테고리마다 {MEMO_LIMIT}개까지예요</p>}
    </section>
  );
}

/** 카테고리 머리의 ⋯ 메뉴. 이름 바꾸기와 지우기 */
function ColumnMenu({
  name,
  disabled,
  onRename,
  onDelete,
}: {
  name: string;
  disabled: boolean;
  onRename: () => void;
  onDelete: () => void;
}) {
  const [open, setOpen] = useState(false);
  const ref = useRef<HTMLDivElement>(null);

  // 메뉴 밖을 누르거나 Esc를 누르면 닫는다
  useEffect(() => {
    if (!open) return;
    const onDown = (e: PointerEvent) => {
      if (!ref.current?.contains(e.target as Node)) setOpen(false);
    };
    const onKey = (e: KeyboardEvent) => {
      if (e.key === "Escape") setOpen(false);
    };
    document.addEventListener("pointerdown", onDown);
    document.addEventListener("keydown", onKey);
    return () => {
      document.removeEventListener("pointerdown", onDown);
      document.removeEventListener("keydown", onKey);
    };
  }, [open]);

  return (
    <div ref={ref} className="memo-menu-wrap">
      <button
        type="button"
        className="btn btn-ghost btn-icon memo-more"
        aria-label={`${name} 카테고리 이름 바꾸기·지우기`}
        aria-haspopup="menu"
        aria-expanded={open}
        disabled={disabled}
        onClick={() => setOpen((v) => !v)}
      >
        <svg width="18" height="18" viewBox="0 0 24 24" fill="currentColor" aria-hidden="true">
          <circle cx="5" cy="12" r="1.8" />
          <circle cx="12" cy="12" r="1.8" />
          <circle cx="19" cy="12" r="1.8" />
        </svg>
      </button>
      {open && (
        <div className="memo-menu" role="menu">
          <button
            type="button"
            role="menuitem"
            onClick={() => {
              setOpen(false);
              onRename();
            }}
          >
            이름 바꾸기
          </button>
          <button
            type="button"
            role="menuitem"
            className="danger"
            onClick={() => {
              setOpen(false);
              onDelete();
            }}
          >
            카테고리 지우기
          </button>
        </div>
      )}
    </div>
  );
}

/** 카테고리 이름 입력칸 (새로 만들기, 이름 바꾸기) */
function NameForm({
  label,
  initial,
  submitLabel,
  busy,
  error,
  onCancel,
  onSubmit,
}: {
  label: string;
  initial: string;
  submitLabel: string;
  busy: boolean;
  error: string | null;
  onCancel: () => void;
  onSubmit: (name: string) => Promise<boolean>;
}) {
  const [name, setName] = useState(initial);
  const trimmed = name.trim();
  const unchanged = initial !== "" && trimmed === initial;
  return (
    <form
      className="memo-form"
      onSubmit={(e) => {
        e.preventDefault();
        if (!trimmed) return;
        if (unchanged) return onCancel();
        void onSubmit(trimmed);
      }}
      onKeyDown={(e) => {
        if (e.key === "Escape") onCancel();
      }}
    >
      <label className="lb">
        {label}
        <input
          className="memo-input"
          autoFocus
          maxLength={NAME_MAX}
          placeholder="예: 준비물"
          value={name}
          onChange={(e) => setName(e.target.value)}
        />
      </label>
      {error && <Notice kind="err">{error}</Notice>}
      <span className="acts">
        <button type="button" className="btn btn-ghost" onClick={onCancel}>
          그만두기
        </button>
        <button type="submit" className="btn btn-accent btn-sm" disabled={busy || !trimmed}>
          {submitLabel}
        </button>
      </span>
    </form>
  );
}

/** 메모 입력칸 (새로 쓰기, 고치기). 고칠 때는 지우기도 함께 둔다. Ctrl·Cmd+Enter로 남기고 Esc로 그만둔다 */
function MemoForm({
  label,
  initial,
  submitLabel,
  busy,
  error,
  onCancel,
  onSubmit,
  onDelete,
}: {
  label: string;
  initial: string;
  submitLabel: string;
  busy: boolean;
  error: string | null;
  onCancel: () => void;
  onSubmit: (content: string) => Promise<boolean>;
  onDelete?: () => void;
}) {
  const [content, setContent] = useState(initial);
  const ref = useRef<HTMLTextAreaElement>(null);
  const trimmed = content.trim();

  // 고칠 때는 글 끝에 커서를 둔다
  useEffect(() => {
    const t = ref.current;
    if (!t) return;
    t.focus();
    t.setSelectionRange(t.value.length, t.value.length);
  }, []);

  function submit() {
    if (!trimmed || busy) return;
    // 바뀐 것이 없으면 요청 없이 닫는다
    if (trimmed === initial.trim() && initial !== "") return onCancel();
    void onSubmit(trimmed);
  }

  return (
    <form
      className="memo-form"
      onSubmit={(e) => {
        e.preventDefault();
        submit();
      }}
      onKeyDown={(e) => {
        if (e.key === "Escape") onCancel();
        if (e.key === "Enter" && (e.metaKey || e.ctrlKey)) {
          e.preventDefault();
          submit();
        }
      }}
    >
      <span className="memo-pin" aria-hidden="true" />
      <label className="lb">
        {label}
        <textarea
          ref={ref}
          className="memo-input"
          rows={3}
          maxLength={CONTENT_MAX}
          placeholder="같이 알아 둘 것을 적어요"
          value={content}
          onChange={(e) => setContent(e.target.value)}
        />
      </label>
      {content.length > CONTENT_MAX - 100 && (
        <span className="small muted" style={{ textAlign: "right" }}>
          {content.length} / {CONTENT_MAX}
        </span>
      )}
      {error && <Notice kind="err">{error}</Notice>}
      <span className="acts">
        {onDelete && (
          <button type="button" className="btn btn-ghost memo-del" disabled={busy} onClick={onDelete}>
            지우기
          </button>
        )}
        <button type="button" className="btn btn-ghost" onClick={onCancel}>
          그만두기
        </button>
        <button type="submit" className="btn btn-accent btn-sm" disabled={busy || !trimmed}>
          {submitLabel}
        </button>
      </span>
    </form>
  );
}

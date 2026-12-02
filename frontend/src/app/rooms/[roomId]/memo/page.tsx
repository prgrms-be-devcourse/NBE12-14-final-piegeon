"use client";

import Link from "next/link";
import { useEffect, useRef, useState, type CSSProperties, type ReactNode } from "react";
import { useConfirm } from "@/components/ConfirmDialog";
import { ROOM_TYPE_LABEL, isCoordinated, useRoom } from "@/components/room";
import { Loading, Notice } from "@/components/ui";
import { ApiError, api, errorMessage } from "@/lib/api";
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
  | { kind: "memo"; memoId: number; categoryId: number }
  | null;

/** 입력칸을 연 뒤 다른 멤버가 그 메모나 카테고리를 지운 상태. 칸을 말없이 닫지 않고 쓰던 글을 남겨 보여 준다 */
type Lost = { kind: "memo-gone"; categoryId: number; memoId: number } | { kind: "category-gone"; categoryId: number } | null;

// 이 실패는 보드를 다시 불러오면 화면이 이유를 보여 준다(새 내용 안내, 지워진 칸 안내). 같은 말을 빨간 글씨로 또 띄우지 않는다
const SHOWN_BY_BOARD = new Set(["MEMO_VERSION_CONFLICT", "MEMO_NOT_FOUND", "MEMO_CATEGORY_NOT_FOUND"]);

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
  // 열린 입력칸에 쓰던 글과 그 카테고리 이름. 다른 멤버가 지워서 칸이 다른 자리로 옮겨 가도 글을 이어 보여 주려고 둔다
  const opened = useRef<{ draft: string; categoryName: string }>({ draft: "", categoryName: "" });

  const categories = board.data?.categories ?? [];
  const editable = room.status === "PLANNING";
  const full = categories.length >= CATEGORY_LIMIT;
  // 내가 지울 때는 입력칸을 먼저 닫으므로(deleteMemo, deleteCategory) 여기 걸리는 것은 다른 멤버가 지운 경우다
  const lost = editing ? lostTarget(editing, categories) : null;

  function setEditing(next: Editing, draft = "", categoryName = "") {
    setError(null);
    opened.current = { draft, categoryName };
    setEditingState(next);
  }

  const onDraft = (text: string) => {
    opened.current.draft = text;
  };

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
      if (!(e instanceof ApiError && SHOWN_BY_BOARD.has(e.code))) setError(errorMessage(e));
      // 다른 멤버가 먼저 고치거나 지웠으면 지금 보드로 맞춘다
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
    // 이 카테고리 안에서 열어 둔 입력칸은 먼저 닫는다. 내가 지운 것을 남이 지운 것처럼 안내하지 않게 한다
    if (editing && editing.kind !== "new-category" && editing.categoryId === c.categoryId) setEditingState(null);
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
    if (editing?.kind === "memo" && editing.memoId === m.memoId) setEditingState(null);
    void run(() => api.deleteMemo(roomId, m.memoId));
  }

  // 입력칸 밖에서 난 실패(지우기 등)는 보드 위에 보여 준다. 입력칸은 지워져도 남겨 두므로 열려 있으면 그 안에 보인다
  const looseError = editing === null ? error : null;
  const overwrite = (who: string) =>
    confirm({
      title: "다른 친구가 고친 메모를 덮어쓸까요?",
      body: `${who} 방금 이 메모를 고쳤어요. 저장하면 그 내용이 내 글로 바뀌어요.`,
      confirmLabel: "덮어쓰기",
    });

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

      {board.data && categories.length === 0 && editing?.kind !== "new-category" && lost?.kind !== "category-gone" && (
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

      {board.data && (categories.length > 0 || editing?.kind === "new-category" || lost?.kind === "category-gone") && (
        <div className="memo-board">
          {categories.map((c) => (
            <MemoColumn
              key={c.categoryId}
              category={c}
              editable={editable}
              editing={editing}
              lostMemoId={lost?.kind === "memo-gone" && lost.categoryId === c.categoryId ? lost.memoId : null}
              draft={opened.current.draft}
              onDraft={onDraft}
              error={error}
              busy={busy}
              setEditing={setEditing}
              onRename={(name) => run(() => api.renameMemoCategory(roomId, c.categoryId, name))}
              onDelete={() => void deleteCategory(c)}
              onAddMemo={(content) => run(() => api.addMemo(roomId, c.categoryId, content))}
              onUpdateMemo={(m, content, version) => run(() => api.updateMemo(roomId, m.memoId, content, version))}
              confirmOverwrite={overwrite}
              onDeleteMemo={(m) => void deleteMemo(m)}
            />
          ))}
          {lost?.kind === "category-gone" && editing && (
            // 고치던 카테고리가 지워졌다. 쓰던 글은 남겨 두고, 이름이었으면 그 이름으로 다시 만들 수 있게 한다.
            // 머리 줄 없이 메모지가 맨 위에 오므로, 휴대폰에서 압정이 잘리지 않게 위를 조금 띄운다
            <section className="memo-col" aria-label="지워진 카테고리에 쓰던 글" style={{ paddingTop: 6 }}>
              {editing.kind === "rename" ? (
                <NameForm
                  key="lost-category"
                  label="쓰던 이름"
                  initial={opened.current.draft}
                  fresh
                  note={<GoneNote entityType="MEMO_CATEGORY" entityId={lost.categoryId} text={(who) => `${who} ‘${opened.current.categoryName}’ 카테고리를 지웠어요. 쓰던 이름은 그대로 있어요. 이 이름으로 새로 만들 수 있어요.`} />}
                  submitLabel="새로 만들기"
                  busy={busy}
                  error={error}
                  onDraft={onDraft}
                  onCancel={() => setEditing(null)}
                  onSubmit={(name) => run(() => api.addMemoCategory(roomId, name))}
                />
              ) : (
                <MemoForm
                  key="lost-category"
                  label="쓰던 글"
                  initial={opened.current.draft}
                  note={<GoneNote entityType="MEMO_CATEGORY" entityId={lost.categoryId} text={(who) => `${who} ‘${opened.current.categoryName}’ 카테고리를 지웠어요. 쓰던 글은 그대로 있어요. 필요하면 복사해서 다른 카테고리에 붙여 주세요.`} />}
                  busy={busy}
                  error={error}
                  onDraft={onDraft}
                  onCancel={() => setEditing(null)}
                />
              )}
            </section>
          )}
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

/** 열려 있는 입력칸의 대상이 아직 보드에 있는지. 다른 멤버가 그 카테고리나 메모를 지웠으면 무엇이 지워졌는지 알려 준다 */
function lostTarget(editing: NonNullable<Editing>, categories: MemoCategoryResponse[]): Lost {
  if (editing.kind === "new-category") return null;
  const category = categories.find((c) => c.categoryId === editing.categoryId);
  if (!category) return { kind: "category-gone", categoryId: editing.categoryId };
  if (editing.kind === "memo" && !category.memos.some((m) => m.memoId === editing.memoId)) {
    return { kind: "memo-gone", categoryId: editing.categoryId, memoId: editing.memoId };
  }
  return null;
}

/** 이 메모나 카테고리를 마지막으로 바꾼 다른 멤버 이름. 변경 기록에서 가장 최근 기록을 찾고, 못 찾거나 나면 null. key가 바뀌면 다시 찾는다 */
function useChanger(entityType: "MEMO" | "MEMO_CATEGORY", entityId: number | null, key?: unknown): string | null {
  const { roomId, myMember } = useRoom();
  const [changer, setChanger] = useState<string | null>(null);
  useEffect(() => {
    if (entityId === null) return;
    let alive = true;
    api
      .changeLogs(roomId, null, 20)
      .then((page) => {
        const log = page.items.find((l) => l.entityType === entityType && l.entityId === entityId);
        if (alive) setChanger(log?.actor && log.actor.memberId !== myMember?.memberId ? log.actor.name : null);
      })
      .catch(() => {});
    return () => {
      alive = false;
    };
  }, [roomId, entityType, entityId, key, myMember?.memberId]);
  return changer;
}

/** 다른 멤버가 지운 것을 알린다. who는 "준호님이"처럼 온다 */
function GoneNote({ entityType, entityId, text }: { entityType: "MEMO" | "MEMO_CATEGORY"; entityId: number; text: (who: string) => string }) {
  const changer = useChanger(entityType, entityId);
  return (
    <p className="changed-by-other" role="status">
      {text(changer ? `${changer}님이` : "다른 친구가")}
    </p>
  );
}

function MemoColumn({
  category,
  editable,
  editing,
  lostMemoId,
  draft,
  onDraft,
  error,
  busy,
  setEditing,
  onRename,
  onDelete,
  onAddMemo,
  onUpdateMemo,
  confirmOverwrite,
  onDeleteMemo,
}: {
  category: MemoCategoryResponse;
  editable: boolean;
  editing: Editing;
  /** 이 카테고리에서 고치던 메모를 다른 멤버가 지웠으면 그 메모 id. 쓰던 글(draft)을 새 메모로 붙일 수 있게 칸을 남긴다 */
  lostMemoId: number | null;
  draft: string;
  onDraft: (text: string) => void;
  error: string | null;
  busy: boolean;
  setEditing: (next: Editing, draft?: string, categoryName?: string) => void;
  onRename: (name: string) => Promise<boolean>;
  onDelete: () => void;
  onAddMemo: (content: string) => Promise<boolean>;
  onUpdateMemo: (memo: MemoResponse, content: string, version: number) => Promise<boolean>;
  confirmOverwrite: (who: string) => Promise<boolean>;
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
          onDraft={onDraft}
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
              onRename={() => setEditing({ kind: "rename", categoryId: c.categoryId }, c.name, c.name)}
              onDelete={onDelete}
            />
          )}
        </div>
      )}

      {c.memos.map((m, i) =>
        editing?.kind === "memo" && editing.memoId === m.memoId ? (
          <MemoForm
            key={m.memoId}
            label={`${m.writtenBy.name}님의 메모 고치기`}
            initial={m.content}
            memo={m}
            submitLabel="저장"
            busy={busy}
            error={error}
            onDraft={onDraft}
            onCancel={() => setEditing(null)}
            onSubmit={(content, version) => onUpdateMemo(m, content, version ?? m.version)}
            confirmOverwrite={confirmOverwrite}
            onDelete={() => onDeleteMemo(m)}
          />
        ) : (
          <button
            key={m.memoId}
            type="button"
            className="memo-card"
            disabled={!editable}
            onClick={() => setEditing({ kind: "memo", memoId: m.memoId, categoryId: c.categoryId }, m.content, c.name)}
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

      {lostMemoId !== null && (
        // 고치던 메모가 지워졌다. 쓰던 글은 남겨 두고 새 메모로 붙일 수 있게 한다
        <MemoForm
          key={`lost-${lostMemoId}`}
          label="쓰던 글"
          initial={draft}
          fresh
          note={<GoneNote entityType="MEMO" entityId={lostMemoId} text={(who) => `${who} 이 메모를 지웠어요. 쓰던 글은 그대로 있어요. 새 메모로 붙이거나 그만둘 수 있어요.`} />}
          submitLabel="새 메모로 붙이기"
          busy={busy}
          error={error}
          onDraft={onDraft}
          onCancel={() => setEditing(null)}
          onSubmit={onAddMemo}
        />
      )}
      {adding && (
        <MemoForm
          label={`${c.name}에 붙일 한 장`}
          initial=""
          submitLabel="붙이기"
          busy={busy}
          error={error}
          onDraft={onDraft}
          onCancel={() => setEditing(null)}
          onSubmit={onAddMemo}
        />
      )}
      {editable && !adding && !memoFull && (
        <button
          type="button"
          className="memo-add"
          aria-label={`${c.name}에 메모 작성`}
          onClick={() => setEditing({ kind: "new-memo", categoryId: c.categoryId }, "", c.name)}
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

/** 카테고리 이름 입력칸 (새로 만들기, 이름 바꾸기). fresh면 initial이 있어도 새로 만드는 것으로 보고 바로 보낸다 */
function NameForm({
  label,
  initial,
  fresh,
  note,
  submitLabel,
  busy,
  error,
  onDraft,
  onCancel,
  onSubmit,
}: {
  label: string;
  initial: string;
  fresh?: boolean;
  /** 입력칸 위에 띄울 안내 (다른 멤버가 지웠을 때) */
  note?: ReactNode;
  submitLabel: string;
  busy: boolean;
  error: string | null;
  onDraft?: (text: string) => void;
  onCancel: () => void;
  onSubmit: (name: string) => Promise<boolean>;
}) {
  const [name, setName] = useState(initial);
  const trimmed = name.trim();
  const unchanged = !fresh && initial !== "" && trimmed === initial;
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
      {note}
      <label className="lb">
        {label}
        <input
          className="memo-input"
          autoFocus
          maxLength={NAME_MAX}
          placeholder="예: 준비물"
          value={name}
          onChange={(e) => {
            setName(e.target.value);
            onDraft?.(e.target.value);
          }}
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

/**
 * 메모 입력칸 (새로 쓰기, 고치기). 고칠 때는 지우기도 함께 둔다. Ctrl·Cmd+Enter로 남기고 Esc로 그만둔다.
 * 고칠 때(memo가 있을 때)는 연 순간의 버전을 기억해 두고, 그사이 다른 멤버가 고치면 쓰던 글은 그대로 둔 채 새 내용을 보여 준다.
 * fresh면 initial이 있어도 새로 쓰는 것으로 보고 바로 보낸다. onSubmit이 없으면 남길 곳이 없어 글만 보여 준다
 */
function MemoForm({
  label,
  initial,
  memo,
  fresh,
  note,
  submitLabel,
  busy,
  error,
  onDraft,
  onCancel,
  onSubmit,
  confirmOverwrite,
  onDelete,
}: {
  label: string;
  initial: string;
  /** 고치는 메모. 실시간 소식으로 새 내용이 오면 바뀐다 */
  memo?: MemoResponse;
  fresh?: boolean;
  /** 입력칸 위에 띄울 안내 (다른 멤버가 지웠을 때) */
  note?: ReactNode;
  submitLabel?: string;
  busy: boolean;
  error: string | null;
  onDraft?: (text: string) => void;
  onCancel: () => void;
  /** version은 서버에 보낼 메모 버전. 고칠 때만 온다 */
  onSubmit?: (content: string, version?: number) => Promise<boolean>;
  /** 다른 멤버가 고친 메모를 내 글로 덮어쓸지 묻는다. who는 "준호님이"처럼 온다 */
  confirmOverwrite?: (who: string) => Promise<boolean>;
  onDelete?: () => void;
}) {
  const [content, setContent] = useState(initial);
  const ref = useRef<HTMLTextAreaElement>(null);
  const trimmed = content.trim();
  // 고치기 시작할 때 본 버전. 저장할 때 이 값을 보내서, 그사이 다른 멤버가 고쳤으면 서버가 409로 막는다.
  // 내 저장이 도는 동안에는 보지 않는다. 내 저장으로 오른 버전을 남이 고친 것으로 보면 안 된다
  const [baseVersion, setBaseVersion] = useState(memo?.version ?? 0);
  const changedByOther = memo !== undefined && !busy && memo.version !== baseVersion;
  const changer = useChanger("MEMO", changedByOther && memo ? memo.memoId : null, memo?.version);
  const who = changer ? `${changer}님이` : "다른 친구가";

  // 고칠 때는 글 끝에 커서를 둔다
  useEffect(() => {
    const t = ref.current;
    if (!t) return;
    t.focus();
    t.setSelectionRange(t.value.length, t.value.length);
  }, []);

  async function submit() {
    if (!onSubmit || !trimmed || busy) return;
    // 바뀐 것이 없으면 요청 없이 닫는다. 그사이 남이 고쳤어도 내가 고친 게 없으니 남의 글을 되돌리지 않는다
    if (!fresh && trimmed === initial.trim() && initial !== "") return onCancel();
    if (!memo) return void onSubmit(trimmed);
    // 새 내용을 보고도 내 글로 저장하려면 먼저 묻고, 그러면 지금 버전으로 보낸다
    let version = baseVersion;
    if (changedByOther) {
      if (confirmOverwrite && !(await confirmOverwrite(who))) return;
      version = memo.version;
    }
    void onSubmit(trimmed, version);
  }

  return (
    <form
      className="memo-form"
      onSubmit={(e) => {
        e.preventDefault();
        void submit();
      }}
      onKeyDown={(e) => {
        if (e.key === "Escape") onCancel();
        if (e.key === "Enter" && (e.metaKey || e.ctrlKey)) {
          e.preventDefault();
          void submit();
        }
      }}
    >
      <span className="memo-pin" aria-hidden="true" />
      {note}
      {changedByOther && memo && (
        <div className="changed-by-other" role="status">
          <p style={{ margin: 0 }}>{who} 방금 이 메모를 고쳤어요. 내 글은 그대로 있어요. 새 내용을 보고 다시 저장해 주세요.</p>
          {/* 새 내용은 안내 문구와 구분되게 보통 굵기의 본문 색으로 보여 준다 */}
          <p style={{ margin: "4px 0", fontWeight: 400, color: "var(--ink)", whiteSpace: "pre-wrap", overflowWrap: "anywhere" }}>“{memo.content}”</p>
          <button
            type="button"
            className="linkbtn"
            onClick={() => {
              setContent(memo.content);
              onDraft?.(memo.content);
              setBaseVersion(memo.version);
            }}
          >
            새 내용에서 다시 고치기
          </button>
        </div>
      )}
      <label className="lb">
        {label}
        <textarea
          ref={ref}
          className="memo-input"
          rows={3}
          maxLength={CONTENT_MAX}
          placeholder="같이 알아 둘 것을 적어요"
          value={content}
          onChange={(e) => {
            setContent(e.target.value);
            onDraft?.(e.target.value);
          }}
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
          {onSubmit ? "그만두기" : "닫기"}
        </button>
        {onSubmit && (
          <button type="submit" className="btn btn-accent btn-sm" disabled={busy || !trimmed}>
            {submitLabel}
          </button>
        )}
      </span>
    </form>
  );
}

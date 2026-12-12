"use client";

import Link from "next/link";
import { useState } from "react";
import { AuthShell } from "@/components/AuthShell";
import { Notice } from "@/components/ui";
import { api, errorMessage } from "@/lib/api";
import type { MaskedAccountResponse } from "@/lib/types";

export default function FindEmailPage() {
  const [name, setName] = useState("");
  const [accounts, setAccounts] = useState<MaskedAccountResponse[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  async function onSubmit(e: React.FormEvent) {
    e.preventDefault();
    const trimmed = name.trim();
    if (!trimmed) {
      setError("가입할 때 사용한 이름을 입력해 주세요.");
      return;
    }
    setBusy(true);
    setError(null);
    try {
      const res = await api.findEmail(trimmed);
      setAccounts(res.accounts);
    } catch (err) {
      setError(errorMessage(err));
    } finally {
      setBusy(false);
    }
  }

  return (
    <AuthShell
      photo="umeda"
      big={
        <>
          가입한 이메일을
          <br />
          찾아드려요
        </>
      }
      sub="가입할 때 입력한 이름으로 계정 이메일과 로그인 방식을 확인할 수 있어요"
    >
      <div>
        <h1>아이디 찾기</h1>
        <p className="muted" style={{ marginTop: 6 }}>
          개인정보 보호를 위해 이메일 앞부분만 보여드려요
        </p>
      </div>
      <form onSubmit={onSubmit} className="stack" style={{ gap: 16 }} noValidate>
        <div className="f">
          <label htmlFor="name">이름</label>
          <input
            id="name"
            className="in"
            placeholder="가입 시 입력한 이름"
            maxLength={50}
            value={name}
            onChange={(e) => setName(e.target.value)}
            required
          />
        </div>
        {error && <Notice kind="err">{error}</Notice>}
        <button type="submit" className="btn btn-accent btn-lg" disabled={busy}>
          {busy ? "찾는 중" : "이메일 찾기"}
        </button>
      </form>
      {accounts !== null && (
        <div className="panel stack" style={{ gap: 10 }}>
          {accounts.length === 0 ? (
            <p className="muted">입력하신 이름으로 가입된 계정이 없어요.</p>
          ) : (
            accounts.map((item, idx) => (
              <div
                key={`${item.maskedEmail}-${idx}`}
                style={{ display: "flex", justifyContent: "space-between", alignItems: "center", gap: 8 }}
              >
                <strong>{item.maskedEmail}</strong>
                <span className="muted" style={{ fontSize: 13 }}>
                  {item.authProvider === "GOOGLE" ? "Google 로그인" : "이메일 가입"}
                </span>
              </div>
            ))
          )}
        </div>
      )}
      <p className="muted" style={{ textAlign: "center", fontSize: 14 }}>
        <Link href="/login">로그인</Link>
        {" · "}
        <Link href="/reset-password">비밀번호 찾기</Link>
      </p>
    </AuthShell>
  );
}

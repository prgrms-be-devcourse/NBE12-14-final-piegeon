"use client";

import Link from "next/link";
import { useState } from "react";
import { AuthShell } from "@/components/AuthShell";
import { Notice } from "@/components/ui";
import { api, errorMessage } from "@/lib/api";

const EMAIL_RULE = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;
const PASSWORD_CHARS = /^[\x21-\x7E]*$/;
const PASSWORD_MIX = /^(?=.*[A-Za-z])(?=.*[0-9])(?=.*[\x21-\x2F\x3A-\x40\x5B-\x60\x7B-\x7E]).*$/;

export default function ResetPasswordPage() {
  const [email, setEmail] = useState("");
  const [code, setCode] = useState("");
  const [newPassword, setNewPassword] = useState("");
  const [confirmPassword, setConfirmPassword] = useState("");
  const [codeSent, setCodeSent] = useState(false);
  const [done, setDone] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  async function onSendCode() {
    const trimmed = email.trim();
    if (!EMAIL_RULE.test(trimmed)) {
      setError("올바른 이메일 형식을 입력해 주세요.");
      return;
    }
    setBusy(true);
    setError(null);
    setNotice(null);
    try {
      await api.sendVerificationCode(trimmed, "PASSWORD_RESET");
      setCodeSent(true);
      setNotice("인증 코드를 이메일로 보냈어요. 10분 안에 입력해 주세요.");
    } catch (err) {
      setError(errorMessage(err));
    } finally {
      setBusy(false);
    }
  }

  async function onSubmit(e: React.FormEvent) {
    e.preventDefault();
    setError(null);
    if (!/^\d{6}$/.test(code.trim())) {
      setError("인증 코드는 6자리 숫자로 입력해 주세요.");
      return;
    }
    if (
      !PASSWORD_CHARS.test(newPassword) ||
      newPassword.length < 8 ||
      newPassword.length > 64 ||
      !PASSWORD_MIX.test(newPassword)
    ) {
      setError("새 비밀번호는 영문, 숫자, 기호를 모두 넣어 8~64자로 입력해 주세요.");
      return;
    }
    if (newPassword !== confirmPassword) {
      setError("새 비밀번호가 서로 달라요.");
      return;
    }

    setBusy(true);
    try {
      await api.confirmPasswordReset(email.trim(), code.trim(), newPassword);
      setDone(true);
    } catch (err) {
      setError(errorMessage(err));
    } finally {
      setBusy(false);
    }
  }

  return (
    <AuthShell
      photo="kuromon"
      big={
        <>
          새 비밀번호로
          <br />
          다시 시작해요
        </>
      }
      sub="이메일로 받은 6자리 인증 코드로 비밀번호를 재설정할 수 있어요"
    >
      <div>
        <h1>비밀번호 찾기</h1>
        <p className="muted" style={{ marginTop: 6 }}>
          소셜 로그인(Google) 계정은 해당 서비스에서 비밀번호를 관리해요
        </p>
      </div>
      {done ? (
        <div className="stack" style={{ gap: 16 }}>
          <Notice kind="ok">비밀번호가 변경되었어요. 새 비밀번호로 로그인해 주세요.</Notice>
          <Link href="/login" className="btn btn-accent btn-lg" style={{ textAlign: "center" }}>
            로그인하러 가기
          </Link>
        </div>
      ) : (
        <form onSubmit={onSubmit} className="stack" style={{ gap: 16 }} noValidate>
          <div className="f">
            <label htmlFor="email">이메일</label>
            <div style={{ display: "flex", gap: 8 }}>
              <input
                id="email"
                className="in"
                type="email"
                placeholder="name@example.com"
                maxLength={255}
                value={email}
                onChange={(e) => {
                  setEmail(e.target.value);
                  setCodeSent(false);
                  setCode("");
                }}
                style={{ flex: 1 }}
                required
              />
              <button
                type="button"
                className="btn btn-line"
                disabled={busy || !email.trim()}
                onClick={onSendCode}
                style={{ whiteSpace: "nowrap" }}
              >
                {codeSent ? "재발송" : "인증 코드"}
              </button>
            </div>
            {notice && <span className="help">{notice}</span>}
          </div>
          {codeSent && (
            <>
              <div className="f">
                <label htmlFor="code">인증 코드 (6자리)</label>
                <input
                  id="code"
                  className="in"
                  inputMode="numeric"
                  placeholder="123456"
                  maxLength={6}
                  value={code}
                  onChange={(e) => setCode(e.target.value.replace(/\D/g, ""))}
                  required
                />
              </div>
              <div className="f">
                <label htmlFor="new-password">새 비밀번호</label>
                <input
                  id="new-password"
                  className="in"
                  type="password"
                  autoComplete="new-password"
                  maxLength={64}
                  value={newPassword}
                  onChange={(e) => setNewPassword(e.target.value)}
                  required
                />
                <span className="help">영문, 숫자, 기호를 모두 넣어 8자 이상</span>
              </div>
              <div className="f">
                <label htmlFor="confirm-password">새 비밀번호 확인</label>
                <input
                  id="confirm-password"
                  className="in"
                  type="password"
                  autoComplete="new-password"
                  maxLength={64}
                  value={confirmPassword}
                  onChange={(e) => setConfirmPassword(e.target.value)}
                  required
                />
              </div>
            </>
          )}
          {error && <Notice kind="err">{error}</Notice>}
          {codeSent && (
            <button type="submit" className="btn btn-accent btn-lg" disabled={busy}>
              {busy ? "변경하는 중" : "비밀번호 변경"}
            </button>
          )}
        </form>
      )}
      <p className="muted" style={{ textAlign: "center", fontSize: 14 }}>
        <Link href="/login">로그인</Link>
        {" · "}
        <Link href="/find-email">아이디 찾기</Link>
      </p>
    </AuthShell>
  );
}

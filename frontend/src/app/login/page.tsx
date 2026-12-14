"use client";

import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { Suspense, useEffect, useState } from "react";
import { AuthShell } from "@/components/AuthShell";
import { Notice } from "@/components/ui";
import { api, errorMessage } from "@/lib/api";
import { safeNext } from "@/lib/hooks";

// 백엔드 LoginRequest와 같은 규칙. 비밀번호 형식은 가입 때 이미 검사했으니 길이만 본다.
const EMAIL_RULE = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;

const OAUTH_ERROR_MESSAGES: Record<string, string> = {
  EMAIL_ALREADY_REGISTERED_LOCAL:
    "이미 이메일로 가입된 계정이에요. 아래 이메일 로그인을 이용해 주세요.",
  EMAIL_ALREADY_REGISTERED_OAUTH:
    "이미 다른 소셜 로그인으로 가입된 이메일이에요.",
  OAUTH_EMAIL_NOT_VERIFIED:
    "이메일 인증이 완료된 Google 계정만 사용할 수 있어요.",
  OAUTH_INVALID_STATE:
    "소셜 로그인 요청이 만료되었어요. 다시 시도해 주세요.",
  OAUTH_NOT_CONFIGURED:
    "현재 Google 로그인을 사용할 수 없어요.",
  OAUTH_PROVIDER_ERROR:
    "Google 로그인 중 문제가 생겼어요. 잠시 후 다시 시도해 주세요.",
};

type Field = "email" | "password";
type Errors = Partial<Record<Field, string>>;

function validate(email: string, password: string): Errors {
  const errors: Errors = {};
  const m = email.trim();
  if (!m) errors.email = "이메일을 입력해 주세요.";
  else if (!EMAIL_RULE.test(m)) errors.email = "이메일 형식이 아니에요. 예: name@example.com";
  if (!password) errors.password = "비밀번호를 입력해 주세요.";
  else if (password.length > 64) errors.password = "비밀번호는 64자 이하로 입력해 주세요.";
  return errors;
}

const FIELD_ORDER: Field[] = ["email", "password"];
const INVALID_INPUT: React.CSSProperties = { boxShadow: "inset 0 0 0 1.5px var(--accent-strong)" };

function FieldError({ id, error }: { id: string; error?: string }) {
  return error ? (
    <span id={id} className="help" role="alert" style={{ color: "var(--accent-strong)" }}>
      {error}
    </span>
  ) : null;
}

function LoginForm() {
  const router = useRouter();
  const params = useSearchParams();
  const next = safeNext(params.get("next"));
  const oauthErrorCode = params.get("oauthError");
  const initialOAuthError = oauthErrorCode
    ? (OAUTH_ERROR_MESSAGES[oauthErrorCode] ?? "소셜 로그인을 완료하지 못했어요. 다시 시도해 주세요.")
    : null;

  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [error, setError] = useState<string | null>(initialOAuthError);
  const [busy, setBusy] = useState(false);
  const [googleEnabled, setGoogleEnabled] = useState(false);
  const [touched, setTouched] = useState<Partial<Record<Field, boolean>>>({});

  const errors = validate(email, password);
  const shown = (f: Field) => (touched[f] ? errors[f] : undefined);
  const touch = (f: Field) => setTouched((t) => ({ ...t, [f]: true }));

  useEffect(() => {
    if (initialOAuthError) {
      setError(initialOAuthError);
    }
  }, [initialOAuthError]);

  useEffect(() => {
    let cancelled = false;
    api.authProviders().then(
      (res) => {
        if (!cancelled) setGoogleEnabled(res.googleEnabled);
      },
      () => undefined,
    );
    api.me().then(
      () => {
        if (!cancelled) router.replace(next);
      },
      () => undefined,
    );
    return () => {
      cancelled = true;
    };
  }, [router, next]);

  async function onSubmit(e: React.FormEvent) {
    e.preventDefault();
    setTouched({ email: true, password: true });
    const first = FIELD_ORDER.find((f) => errors[f]);
    if (first) {
      document.getElementById(first)?.focus();
      return;
    }
    setBusy(true);
    setError(null);
    try {
      await api.login(email.trim(), password);
      router.replace(next);
    } catch (err) {
      setError(errorMessage(err));
      setBusy(false);
    }
  }

  return (
    <AuthShell
      photo="umeda"
      big={
        <>
          혼자 짜지 않아도
          <br />
          되는 여행
        </>
      }
      sub="친구들 의견을 먼저 모으고, 갈리는 것만 같이 정해요"
    >
      <div>
        <h1>다시 만나서 반가워요</h1>
        <p className="muted" style={{ marginTop: 6 }}>
          로그인하고 준비 중인 여행으로 돌아가요
        </p>
      </div>
      <form onSubmit={onSubmit} className="stack" style={{ gap: 16 }} noValidate>
        <div className="f">
          <label htmlFor="email">이메일</label>
          <input
            id="email"
            className="in"
            type="email"
            autoComplete="email"
            placeholder="name@example.com"
            maxLength={255}
            value={email}
            onChange={(e) => setEmail(e.target.value)}
            onBlur={() => touch("email")}
            aria-invalid={!!shown("email")}
            aria-describedby="email-msg"
            style={shown("email") ? INVALID_INPUT : undefined}
            required
          />
          <FieldError id="email-msg" error={shown("email")} />
        </div>
        <div className="f">
          <label htmlFor="password">비밀번호</label>
          <input
            id="password"
            className="in"
            type="password"
            autoComplete="current-password"
            placeholder="비밀번호"
            maxLength={64}
            value={password}
            onChange={(e) => setPassword(e.target.value)}
            onBlur={() => touch("password")}
            aria-invalid={!!shown("password")}
            aria-describedby="password-msg"
            style={shown("password") ? INVALID_INPUT : undefined}
            required
          />
          <FieldError id="password-msg" error={shown("password")} />
        </div>
        {error && <Notice kind="err">{error}</Notice>}
        <button type="submit" className="btn btn-accent btn-lg" disabled={busy}>
          {busy ? "로그인하는 중" : "로그인"}
        </button>
        {googleEnabled && (
          <a
            href={`/api/auth/oauth2/google?next=${encodeURIComponent(next)}`}
            className="btn btn-line btn-lg"
            style={{ textAlign: "center" }}
          >
            Google로 계속하기
          </a>
        )}
      </form>
      <div className="stack" style={{ gap: 8, textAlign: "center" }}>
        <p className="muted" style={{ fontSize: 14 }}>
          <Link href="/find-email">아이디 찾기</Link>
          {" · "}
          <Link href="/reset-password">비밀번호 찾기</Link>
        </p>
        <p className="muted">
          처음이신가요? <Link href={`/signup?next=${encodeURIComponent(next)}`}>회원가입</Link>
        </p>
      </div>
    </AuthShell>
  );
}

export default function LoginPage() {
  return (
    <Suspense>
      <LoginForm />
    </Suspense>
  );
}

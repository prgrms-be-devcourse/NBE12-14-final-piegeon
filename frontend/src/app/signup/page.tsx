"use client";

import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { Suspense, useEffect, useState } from "react";
import { AuthShell } from "@/components/AuthShell";
import { CheckIcon, Notice } from "@/components/ui";
import { ApiError, api, errorMessage } from "@/lib/api";
import { safeNext } from "@/lib/hooks";

const EMAIL_RULE = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;
const PASSWORD_CHARS = /^[\x21-\x7E]*$/;
const PASSWORD_MIX = /^(?=.*[A-Za-z])(?=.*[0-9])(?=.*[\x21-\x2F\x3A-\x40\x5B-\x60\x7B-\x7E]).*$/;

const COMMON_DOMAINS = [
  "gmail.com",
  "naver.com",
  "daum.net",
  "hanmail.net",
  "kakao.com",
  "nate.com",
  "icloud.com",
  "outlook.com",
  "hotmail.com",
  "yahoo.com",
];
const KNOWN_DOMAINS = new Set([...COMMON_DOMAINS, "mail.com", "ymail.com", "email.com"]);
const TLD_TYPOS: Record<string, string> = { con: "com", cmo: "com", ocm: "com", vom: "com", nte: "net", ner: "net" };

function editDistance(a: string, b: string): number {
  const d: number[][] = Array.from({ length: a.length + 1 }, (_, i) => [i]);
  for (let j = 0; j <= b.length; j++) d[0][j] = j;
  for (let i = 1; i <= a.length; i++) {
    for (let j = 1; j <= b.length; j++) {
      d[i][j] = Math.min(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + (a[i - 1] === b[j - 1] ? 0 : 1));
      if (i > 1 && j > 1 && a[i - 1] === b[j - 2] && a[i - 2] === b[j - 1]) d[i][j] = Math.min(d[i][j], d[i - 2][j - 2] + 1);
    }
  }
  return d[a.length][b.length];
}

function suggestDomain(email: string): string | null {
  const at = email.lastIndexOf("@");
  if (at < 1) return null;
  const domain = email.slice(at + 1).toLowerCase();
  if (!domain.includes(".") || KNOWN_DOMAINS.has(domain)) return null;
  for (const candidate of COMMON_DOMAINS) {
    if (editDistance(domain, candidate) === 1) return candidate;
  }
  const parts = domain.split(".");
  const tld = parts.pop() ?? "";
  const fixed = TLD_TYPOS[tld];
  return fixed ? `${parts.join(".")}.${fixed}` : null;
}

type Field = "name" | "email" | "password" | "passwordConfirm";
type Errors = Partial<Record<Field, string>>;

function validate(name: string, email: string, password: string, passwordConfirm: string): Errors {
  const errors: Errors = {};
  const n = name.trim();
  const m = email.trim();
  if (!n) errors.name = "이름을 입력해 주세요.";
  else if (n.length > 50) errors.name = "이름은 50자 이하로 입력해 주세요.";
  if (!m) errors.email = "이메일을 입력해 주세요.";
  else if (m.length > 255) errors.email = "이메일은 255자 이하로 입력해 주세요.";
  else if (!EMAIL_RULE.test(m)) errors.email = "이메일 형식이 아니에요. 예: name@example.com";
  if (!password) errors.password = "비밀번호를 입력해 주세요.";
  else if (!PASSWORD_CHARS.test(password)) errors.password = "비밀번호는 공백 없이 영문, 숫자, 기호만 쓸 수 있어요.";
  else if (password.length < 8 || password.length > 64) errors.password = "비밀번호는 8자 이상 64자 이하로 입력해 주세요.";
  else if (!PASSWORD_MIX.test(password)) errors.password = "비밀번호에 영문, 숫자, 기호를 모두 넣어 주세요.";
  if (!passwordConfirm) errors.passwordConfirm = "비밀번호를 한 번 더 입력해 주세요.";
  else if (passwordConfirm !== password) errors.passwordConfirm = "비밀번호가 서로 달라요.";
  return errors;
}

const FIELD_ORDER: Field[] = ["name", "email", "password", "passwordConfirm"];
const FIELD_IDS: Record<Field, string> = { name: "name", email: "email", password: "password", passwordConfirm: "password-confirm" };
const INVALID_INPUT: React.CSSProperties = { boxShadow: "inset 0 0 0 1.5px var(--accent-strong)" };

function FieldMessage({ id, error, help, ok }: { id: string; error?: string; help?: string; ok?: string }) {
  if (error) {
    return (
      <span id={id} className="help" role="alert" style={{ color: "var(--accent-strong)" }}>
        {error}
      </span>
    );
  }
  if (ok) {
    return (
      <span id={id} className="help ok">
        <CheckIcon />
        {ok}
      </span>
    );
  }
  return help ? (
    <span id={id} className="help">
      {help}
    </span>
  ) : null;
}

function SignupForm() {
  const router = useRouter();
  const params = useSearchParams();
  const next = safeNext(params.get("next"));
  const [name, setName] = useState("");
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [passwordConfirm, setPasswordConfirm] = useState("");
  const [verificationCode, setVerificationCode] = useState("");
  const [codeSent, setCodeSent] = useState(false);
  const [emailVerified, setEmailVerified] = useState(false);
  const [verificationRequired, setVerificationRequired] = useState(true);
  const [googleEnabled, setGoogleEnabled] = useState(false);
  const [codeBusy, setCodeBusy] = useState(false);
  const [codeNotice, setCodeNotice] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [touched, setTouched] = useState<Partial<Record<Field, boolean>>>({});

  const errors = validate(name, email, password, passwordConfirm);
  const shown = (f: Field) => (touched[f] ? errors[f] : undefined);
  const touch = (f: Field) => setTouched((t) => ({ ...t, [f]: true }));
  const confirmOk = Boolean(passwordConfirm) && !errors.passwordConfirm && !errors.password;
  const suggestion = suggestDomain(email.trim());

  useEffect(() => {
    let cancelled = false;
    api.authProviders().then(
      (res) => {
        if (!cancelled) {
          setGoogleEnabled(res.googleEnabled);
          setVerificationRequired(res.emailVerificationRequired);
        }
      },
      () => undefined,
    );
    return () => {
      cancelled = true;
    };
  }, []);

  function onEmailChange(nextEmail: string) {
    setEmail(nextEmail);
    setCodeSent(false);
    setEmailVerified(false);
    setVerificationCode("");
    setCodeNotice(null);
  }

  function applySuggestion() {
    if (!suggestion) return;
    const v = email.trim();
    onEmailChange(`${v.slice(0, v.lastIndexOf("@") + 1)}${suggestion}`);
    touch("email");
    document.getElementById("email")?.focus();
  }

  async function onSendCode() {
    touch("email");
    if (errors.email) {
      document.getElementById("email")?.focus();
      return;
    }
    setCodeBusy(true);
    setError(null);
    setCodeNotice(null);
    try {
      await api.sendVerificationCode(email.trim(), "SIGNUP");
      setCodeSent(true);
      setEmailVerified(false);
      setCodeNotice("인증 코드를 이메일로 보냈어요. 10분 안에 6자리 숫자를 입력해 주세요.");
    } catch (err) {
      setError(errorMessage(err));
    } finally {
      setCodeBusy(false);
    }
  }

  async function onConfirmCode() {
    const trimmedCode = verificationCode.trim();
    if (!/^\d{6}$/.test(trimmedCode)) {
      setError("인증 코드는 6자리 숫자로 입력해 주세요.");
      return;
    }
    setCodeBusy(true);
    setError(null);
    try {
      await api.confirmVerificationCode(email.trim(), "SIGNUP", trimmedCode);
      setEmailVerified(true);
      setCodeNotice(null);
    } catch (err) {
      setError(errorMessage(err));
    } finally {
      setCodeBusy(false);
    }
  }

  async function onSubmit(e: React.FormEvent) {
    e.preventDefault();
    setTouched({ name: true, email: true, password: true, passwordConfirm: true });
    const first = FIELD_ORDER.find((f) => errors[f]);
    if (first) {
      document.getElementById(FIELD_IDS[first])?.focus();
      return;
    }
    if (verificationRequired && !emailVerified) {
      setError("먼저 이메일 인증을 완료해 주세요.");
      return;
    }
    setBusy(true);
    setError(null);
    try {
      await api.signup(email.trim(), name.trim(), password);
      await api.login(email.trim(), password);
      router.replace(next);
    } catch (err) {
      if (err instanceof ApiError && err.code === "INVALID_INPUT") {
        setError("입력한 내용을 다시 확인해 주세요. 이름은 50자, 이메일은 형식에 맞게 써 주세요.");
      } else {
        setError(errorMessage(err));
      }
      setBusy(false);
    }
  }

  return (
    <AuthShell
      photo="kuromon"
      big={
        <>
          친구들 취향이
          <br />
          착착 맞는 여행
        </>
      }
      sub="가입하고 첫 여행방을 만들거나, 받은 초대로 들어가요"
    >
      <div>
        <h1>착착 시작하기</h1>
        <p className="muted" style={{ marginTop: 6 }}>
          이메일 인증 후 가입하거나 소셜 계정으로 바로 시작해요
        </p>
      </div>
      <form onSubmit={onSubmit} className="stack" style={{ gap: 16 }} noValidate>
        <div className="f">
          <label htmlFor="name">이름</label>
          <input
            id="name"
            className="in"
            autoComplete="name"
            placeholder="친구들에게 보일 이름"
            maxLength={50}
            value={name}
            onChange={(e) => setName(e.target.value)}
            onBlur={() => touch("name")}
            aria-invalid={!!shown("name")}
            aria-describedby="name-msg"
            style={shown("name") ? INVALID_INPUT : undefined}
            required
          />
          <FieldMessage id="name-msg" error={shown("name")} help="여행방에서 이 이름과 첫 글자가 보여요" />
        </div>
        <div className="f">
          <label htmlFor="email">이메일</label>
          <div style={{ display: "flex", gap: 8 }}>
            <input
              id="email"
              className="in"
              type="email"
              autoComplete="email"
              placeholder="name@example.com"
              maxLength={255}
              value={email}
              onChange={(e) => onEmailChange(e.target.value)}
              onBlur={() => touch("email")}
              aria-invalid={!!shown("email")}
              aria-describedby={suggestion ? "email-msg email-sug" : "email-msg"}
              style={{ flex: 1, ...(shown("email") ? INVALID_INPUT : undefined) }}
              required
            />
            {verificationRequired && (
              <button
                type="button"
                className="btn btn-line"
                disabled={codeBusy || !email.trim()}
                onClick={onSendCode}
                style={{ whiteSpace: "nowrap" }}
              >
                {codeSent ? "재발송" : "인증 코드"}
              </button>
            )}
          </div>
          <FieldMessage
            id="email-msg"
            error={shown("email")}
            ok={emailVerified ? "이메일 인증이 완료되었어요" : undefined}
          />
          {suggestion && (
            <div id="email-sug" className="email-sug" aria-live="polite">
              <span>
                혹시 <em>{suggestion}</em>인가요?
              </span>
              <button type="button" onClick={applySuggestion}>
                바꾸기
              </button>
            </div>
          )}
        </div>
        {verificationRequired && codeSent && !emailVerified && (
          <div className="f">
            <label htmlFor="verification-code">이메일 인증 코드 (6자리)</label>
            <div style={{ display: "flex", gap: 8 }}>
              <input
                id="verification-code"
                className="in"
                inputMode="numeric"
                placeholder="123456"
                maxLength={6}
                value={verificationCode}
                onChange={(e) => setVerificationCode(e.target.value.replace(/\D/g, ""))}
                style={{ flex: 1 }}
              />
              <button
                type="button"
                className="btn btn-accent"
                disabled={codeBusy || verificationCode.length !== 6}
                onClick={onConfirmCode}
                style={{ whiteSpace: "nowrap" }}
              >
                확인
              </button>
            </div>
            {codeNotice && <span className="help">{codeNotice}</span>}
          </div>
        )}
        <div className="f">
          <label htmlFor="password">비밀번호</label>
          <input
            id="password"
            className="in"
            type="password"
            autoComplete="new-password"
            maxLength={64}
            value={password}
            onChange={(e) => {
              setPassword(e.target.value);
              if (e.target.value) touch("password");
            }}
            onBlur={() => touch("password")}
            aria-invalid={!!shown("password")}
            aria-describedby="password-msg"
            style={shown("password") ? INVALID_INPUT : undefined}
            required
          />
          <FieldMessage id="password-msg" error={shown("password")} help="영문, 숫자, 기호를 모두 넣어 8자 이상" />
        </div>
        <div className="f">
          <label htmlFor="password-confirm">비밀번호 확인</label>
          <input
            id="password-confirm"
            className={confirmOk ? "in good" : "in"}
            type="password"
            autoComplete="new-password"
            placeholder="위 비밀번호를 한 번 더"
            maxLength={64}
            value={passwordConfirm}
            onChange={(e) => {
              setPasswordConfirm(e.target.value);
              if (e.target.value) touch("passwordConfirm");
            }}
            onBlur={() => touch("passwordConfirm")}
            aria-invalid={!!shown("passwordConfirm")}
            aria-describedby="password-confirm-msg"
            style={shown("passwordConfirm") ? INVALID_INPUT : undefined}
            required
          />
          <FieldMessage
            id="password-confirm-msg"
            error={shown("passwordConfirm")}
            ok={confirmOk ? "비밀번호가 같아요" : undefined}
            help="같은 비밀번호를 한 번 더 넣어 주세요"
          />
        </div>
        {error && <Notice kind="err">{error}</Notice>}
        <button type="submit" className="btn btn-accent btn-lg" disabled={busy}>
          {busy ? "가입하는 중" : "가입하기"}
        </button>
        {googleEnabled && (
          <a
            href={`/api/auth/oauth2/google?next=${encodeURIComponent(next)}`}
            className="btn btn-line btn-lg"
            style={{ textAlign: "center" }}
          >
            Google로 시작하기
          </a>
        )}
      </form>
      <p className="muted" style={{ textAlign: "center" }}>
        이미 계정이 있나요? <Link href={`/login?next=${encodeURIComponent(next)}`}>로그인</Link>
      </p>
    </AuthShell>
  );
}

export default function SignupPage() {
  return (
    <Suspense>
      <SignupForm />
    </Suspense>
  );
}

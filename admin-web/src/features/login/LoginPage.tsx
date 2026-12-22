import { Check, Copy, KeyRound, MapPin, X } from 'lucide-react';
import { QRCodeSVG } from 'qrcode.react';
import { useEffect, useRef, useState } from 'react';
import { Navigate, useNavigate, useSearchParams } from 'react-router-dom';
import { hasCode, isApiError } from '@/api/errors';
import { postPublic } from '@/api/http';
import { errorMessage } from '@/api/problem';
import type { TokenResponse, TotpEnrollment } from '@/api/types';
import { useAuth } from '@/auth/AuthProvider';
import { Field } from '@/components/Field';
import { ProblemAlert } from '@/components/States';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import { vi } from '@/i18n/vi';
import { formatDateTime, groupSecret } from '@/lib/format';
import { cn } from '@/lib/utils';
import { passwordRules } from './passwordRules';

type Step = 'credentials' | 'enroll' | 'confirm' | 'password';
const STEP_INDEX: Record<Step, number> = { credentials: 0, enroll: 1, confirm: 2, password: 3 };

/** Problem answers that carry a step token (403 TOTP_ENROLLMENT_REQUIRED / PASSWORD_CHANGE_REQUIRED). */
function stepToken(e: unknown, key: 'enrollmentToken' | 'passwordChangeToken'): string | null {
  if (!isApiError(e)) return null;
  const v = e.body[key];
  return typeof v === 'string' ? v : null;
}

function Stepper({ step }: { step: Step }) {
  const current = STEP_INDEX[step];
  return (
    <ol className="mb-2 flex items-center gap-2 text-xs" aria-label="Các bước đăng nhập">
      {vi.login.steps.map((label, i) => (
        <li
          key={label}
          className="flex flex-1 items-center gap-2"
          aria-current={i === current ? 'step' : undefined}
        >
          <span
            className={cn(
              'flex h-6 w-6 shrink-0 items-center justify-center rounded-full border text-[11px] font-semibold',
              i < current && 'border-primary bg-primary text-primary-foreground',
              i === current && 'border-primary text-primary',
              i > current && 'text-muted-foreground',
            )}
          >
            {i < current ? <Check className="h-3 w-3" aria-hidden /> : i + 1}
          </span>
          <span
            className={cn(
              'hidden sm:inline',
              i === current ? 'font-medium' : 'text-muted-foreground',
            )}
          >
            {label}
          </span>
        </li>
      ))}
    </ol>
  );
}

function CodeInput({
  value,
  onChange,
  onComplete,
  autoFocus,
  ...aria
}: {
  value: string;
  onChange: (v: string) => void;
  onComplete?: (v: string) => void;
  autoFocus?: boolean;
} & Omit<React.InputHTMLAttributes<HTMLInputElement>, 'value' | 'onChange'>) {
  return (
    <Input
      {...aria}
      value={value}
      onChange={(e) => {
        const digits = e.target.value.replace(/\D/g, '').slice(0, 6);
        onChange(digits);
        if (digits.length === 6 && value.length !== 6) onComplete?.(digits);
      }}
      inputMode="numeric"
      autoComplete="one-time-code"
      pattern="\d{6}"
      maxLength={6}
      autoFocus={autoFocus}
      className="font-mono text-lg tracking-[0.4em]"
    />
  );
}

export function LoginPage() {
  const { status, session } = useAuth();
  const navigate = useNavigate();
  const [params] = useSearchParams();
  const reason = params.get('reason') as keyof typeof vi.login.reasons | null;
  const next = params.get('next');

  const [step, setStep] = useState<Step>('credentials');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [code, setCode] = useState('');
  const [pending, setPending] = useState(false);
  const [error, setError] = useState<unknown>(null);
  const [notice, setNotice] = useState<string | null>(
    reason ? (vi.login.reasons[reason] ?? null) : null,
  );

  // Step tokens and the TOTP secret live in memory only.
  const enrollmentToken = useRef<string | null>(null);
  const passwordChangeToken = useRef<string | null>(null);
  const [enrollment, setEnrollment] = useState<TotpEnrollment | null>(null);
  const [newPassword, setNewPassword] = useState('');
  const [newPassword2, setNewPassword2] = useState('');
  const [passwordErrors, setPasswordErrors] = useState<string[]>([]);
  const [copied, setCopied] = useState(false);

  const target = next && next.startsWith('/') && !next.startsWith('//') ? next : '/';

  if (status === 'authenticated') return <Navigate to={target} replace />;

  function finish(tokens: TokenResponse) {
    enrollmentToken.current = null;
    passwordChangeToken.current = null;
    setEnrollment(null);
    session.start(tokens, email.trim());
    navigate(target, { replace: true });
  }

  function restart(message?: string) {
    enrollmentToken.current = null;
    passwordChangeToken.current = null;
    setEnrollment(null);
    setCode('');
    setNewPassword('');
    setNewPassword2('');
    setStep('credentials');
    setNotice(message ?? null);
  }

  /** Shared handling of the step answers of every call. */
  function handleStepError(e: unknown): boolean {
    if (hasCode(e, 'TOTP_ENROLLMENT_REQUIRED')) {
      enrollmentToken.current = stepToken(e, 'enrollmentToken');
      setCode('');
      setStep('enroll');
      return true;
    }
    if (hasCode(e, 'PASSWORD_CHANGE_REQUIRED')) {
      passwordChangeToken.current = stepToken(e, 'passwordChangeToken');
      setCode('');
      setStep('password');
      return true;
    }
    if (hasCode(e, 'ADMIN_STEP_TOKEN_INVALID')) {
      restart(vi.errors.codes.ADMIN_STEP_TOKEN_INVALID);
      return true;
    }
    return false;
  }

  async function login(totp = code) {
    if (pending) return;
    setPending(true);
    setError(null);
    setNotice(null);
    try {
      const tokens = await postPublic<TokenResponse>('/admin/auth/login', {
        identifier: email.trim(),
        password,
        ...(totp ? { totpCode: totp } : {}),
      });
      finish(tokens);
    } catch (e) {
      if (!handleStepError(e)) {
        setError(e);
        if (hasCode(e, 'INVALID_CREDENTIALS')) setCode('');
      }
    } finally {
      setPending(false);
    }
  }

  async function confirmEnrollment(totp = code) {
    if (pending) return;
    setPending(true);
    setError(null);
    try {
      const tokens = await postPublic<TokenResponse>('/admin/auth/totp/enrollment/confirm', {
        enrollmentToken: enrollmentToken.current,
        code: totp,
      });
      finish(tokens);
    } catch (e) {
      if (!handleStepError(e)) {
        setCode('');
        setError(e);
      }
    } finally {
      setPending(false);
    }
  }

  async function changePassword() {
    const rules = passwordRules(newPassword, newPassword2, email);
    if (!rules.every((r) => r.ok)) return;
    setPending(true);
    setError(null);
    setPasswordErrors([]);
    try {
      const tokens = await postPublic<TokenResponse>('/admin/auth/password', {
        passwordChangeToken: passwordChangeToken.current,
        newPassword,
      });
      finish(tokens);
    } catch (e) {
      if (!handleStepError(e)) {
        if (hasCode(e, 'WEAK_PASSWORD', 'PASSWORD_REUSED')) {
          setPasswordErrors(e.violations.length ? e.violations : [errorMessage(e)]);
        } else setError(e);
      }
    } finally {
      setPending(false);
    }
  }

  return (
    <div className="flex min-h-screen items-center justify-center bg-muted/40 p-4">
      <Card className="w-full max-w-md">
        <CardHeader className="items-center gap-2 text-center">
          <span className="flex h-10 w-10 items-center justify-center rounded-xl bg-primary text-primary-foreground">
            <MapPin className="h-5 w-5" aria-hidden />
          </span>
          <CardTitle className="text-xl">{vi.login.title}</CardTitle>
          <CardDescription>{vi.login.subtitle}</CardDescription>
        </CardHeader>
        <CardContent className="flex flex-col gap-4">
          <Stepper step={step} />
          {notice && (
            <p role="status" className="rounded-md border bg-muted p-3 text-sm">
              {notice}
            </p>
          )}

          {step === 'credentials' && (
            <form
              className="flex flex-col gap-4"
              onSubmit={(e) => {
                e.preventDefault();
                void login();
              }}
            >
              <Field label={vi.login.email} required>
                <Input
                  type="email"
                  autoComplete="username"
                  value={email}
                  onChange={(e) => setEmail(e.target.value)}
                  required
                  autoFocus
                />
              </Field>
              <Field label={vi.login.password} required>
                <Input
                  type="password"
                  autoComplete="current-password"
                  value={password}
                  onChange={(e) => setPassword(e.target.value)}
                  required
                />
              </Field>
              <Field label={vi.login.code} hint={vi.login.codeHint}>
                <CodeInput
                  value={code}
                  onChange={setCode}
                  onComplete={(c) => {
                    if (email && password) void login(c);
                  }}
                />
              </Field>
              <ProblemAlert error={error} />
              <Button type="submit" loading={pending} disabled={!email || !password}>
                {vi.login.submit}
              </Button>
              <p className="text-xs text-muted-foreground">{vi.login.codeOnce}</p>
            </form>
          )}

          {step === 'enroll' && (
            <EnrollStep
              enrollmentToken={enrollmentToken.current}
              enrollment={enrollment}
              setEnrollment={setEnrollment}
              onStepError={handleStepError}
              copied={copied}
              setCopied={setCopied}
              onNext={() => {
                setError(null);
                setStep('confirm');
              }}
            />
          )}

          {step === 'confirm' && (
            <form
              className="flex flex-col gap-4"
              onSubmit={(e) => {
                e.preventDefault();
                void confirmEnrollment();
              }}
            >
              <div>
                <h2 className="font-semibold">{vi.login.confirmTitle}</h2>
                <p className="text-sm text-muted-foreground">{vi.login.confirmIntro}</p>
              </div>
              <Field label={vi.login.code} required>
                <CodeInput
                  value={code}
                  onChange={setCode}
                  onComplete={(c) => void confirmEnrollment(c)}
                  autoFocus
                />
              </Field>
              <ProblemAlert
                error={error}
                message={hasCode(error, 'INVALID_CREDENTIALS') ? vi.login.codeWrong : undefined}
              />
              <Button type="submit" loading={pending} disabled={code.length !== 6}>
                {vi.login.confirmSubmit}
              </Button>
              <Button type="button" variant="ghost" onClick={() => setStep('enroll')}>
                {vi.common.back}
              </Button>
              <p className="text-xs text-muted-foreground">{vi.login.codeOnce}</p>
            </form>
          )}

          {step === 'password' && (
            <form
              className="flex flex-col gap-4"
              onSubmit={(e) => {
                e.preventDefault();
                void changePassword();
              }}
            >
              <div>
                <h2 className="font-semibold">{vi.login.passwordTitle}</h2>
                <p className="text-sm text-muted-foreground">{vi.login.passwordIntro}</p>
              </div>
              <Field
                label={vi.login.newPassword}
                required
                error={passwordErrors.join('. ') || undefined}
              >
                <Input
                  type="password"
                  autoComplete="new-password"
                  value={newPassword}
                  onChange={(e) => setNewPassword(e.target.value)}
                  autoFocus
                />
              </Field>
              <Field label={vi.login.newPasswordAgain} required>
                <Input
                  type="password"
                  autoComplete="new-password"
                  value={newPassword2}
                  onChange={(e) => setNewPassword2(e.target.value)}
                />
              </Field>
              <ul className="grid gap-1 text-sm" aria-label="Yêu cầu mật khẩu">
                {passwordRules(newPassword, newPassword2, email).map((r) => (
                  <li
                    key={r.label}
                    className={cn(
                      'flex items-center gap-2',
                      r.ok ? 'text-success' : 'text-muted-foreground',
                    )}
                  >
                    {r.ok ? (
                      <Check className="h-4 w-4" aria-hidden />
                    ) : (
                      <X className="h-4 w-4" aria-hidden />
                    )}
                    <span>
                      {r.label}
                      <span className="sr-only">{r.ok ? ' — đạt' : ' — chưa đạt'}</span>
                    </span>
                  </li>
                ))}
              </ul>
              <ProblemAlert error={error} />
              <Button
                type="submit"
                loading={pending}
                disabled={!passwordRules(newPassword, newPassword2, email).every((r) => r.ok)}
              >
                {vi.login.passwordSubmit}
              </Button>
            </form>
          )}

          {step !== 'credentials' && (
            <Button variant="link" size="sm" onClick={() => restart()}>
              {vi.login.startOver}
            </Button>
          )}
        </CardContent>
      </Card>
    </div>
  );
}

function EnrollStep({
  enrollmentToken,
  enrollment,
  setEnrollment,
  onStepError,
  onNext,
  copied,
  setCopied,
}: {
  enrollmentToken: string | null;
  enrollment: TotpEnrollment | null;
  setEnrollment: (e: TotpEnrollment) => void;
  onStepError: (e: unknown) => boolean;
  onNext: () => void;
  copied: boolean;
  setCopied: (v: boolean) => void;
}) {
  const [error, setError] = useState<unknown>(null);
  const [loading, setLoading] = useState(!enrollment);
  const started = useRef(false);

  useEffect(() => {
    if (enrollment || started.current) return;
    started.current = true;
    postPublic<TotpEnrollment>('/admin/auth/totp/enrollment', { enrollmentToken })
      .then(setEnrollment)
      .catch((e: unknown) => {
        if (!onStepError(e)) setError(e);
      })
      .finally(() => setLoading(false));
  }, [enrollment, enrollmentToken, onStepError, setEnrollment]);

  return (
    <div className="flex flex-col gap-4">
      <div>
        <h2 className="flex items-center gap-2 font-semibold">
          <KeyRound className="h-4 w-4" aria-hidden />
          {vi.login.enrollTitle}
        </h2>
        <p className="text-sm text-muted-foreground">{vi.login.enrollIntro}</p>
      </div>
      {loading && <p className="text-sm text-muted-foreground">{vi.common.loading}</p>}
      <ProblemAlert error={error} />
      {enrollment?.otpauthUri && (
        <>
          <div className="flex justify-center rounded-lg bg-white p-4">
            <QRCodeSVG
              value={enrollment.otpauthUri}
              size={184}
              role="img"
              aria-label="Mã QR để thêm tài khoản vào ứng dụng xác thực"
            />
          </div>
          <div className="flex flex-col gap-1">
            <p className="text-sm">{vi.login.enrollManual}</p>
            <div className="flex items-center gap-2">
              <code
                className="flex-1 break-all rounded-md bg-muted px-3 py-2 font-mono text-sm"
                data-testid="totp-secret"
              >
                {groupSecret(enrollment.secret ?? '')}
              </code>
              <Button
                type="button"
                variant="outline"
                size="icon"
                aria-label={copied ? vi.common.copied : vi.common.copy}
                onClick={() => {
                  void navigator.clipboard?.writeText(enrollment.secret ?? '');
                  setCopied(true);
                }}
              >
                {copied ? <Check aria-hidden /> : <Copy aria-hidden />}
              </Button>
            </div>
          </div>
          {enrollment.expiresAt && (
            <p className="text-xs text-muted-foreground">
              {vi.login.enrollExpires(formatDateTime(enrollment.expiresAt))}
            </p>
          )}
          <Button onClick={onNext}>{vi.login.enrollNext}</Button>
        </>
      )}
    </div>
  );
}

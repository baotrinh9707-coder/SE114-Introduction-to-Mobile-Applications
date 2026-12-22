import { vi } from '@/i18n/vi';

export interface PasswordRule {
  label: string;
  ok: boolean;
}

/** FR-ID-01 rules checked live on W01 step 4 (the server checks them again). */
export function passwordRules(password: string, again: string, email: string): PasswordRule[] {
  const r = vi.login.passwordRules;
  const normalizedEmail = email.trim().toLowerCase();
  return [
    { label: r.length, ok: password.length >= 8 },
    { label: r.letter, ok: /\p{L}/u.test(password) },
    { label: r.digit, ok: /\d/.test(password) },
    { label: r.notEmail, ok: !!password && password.toLowerCase() !== normalizedEmail },
    { label: r.match, ok: !!password && password === again },
  ];
}

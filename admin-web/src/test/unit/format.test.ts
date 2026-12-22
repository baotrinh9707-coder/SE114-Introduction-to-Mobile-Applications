import { describe, expect, it } from 'vitest';
import { ApiError } from '@/api/errors';
import { errorMessage, messageForCode } from '@/api/problem';
import { diffFields } from '@/components/JsonDiff';
import { passwordRules } from '@/features/login/passwordRules';
import { vi } from '@/i18n/vi';
import {
  addDaysIso,
  daysInclusive,
  formatDate,
  formatDateTime,
  formatPhone,
  formatVnd,
  groupSecret,
  maskAccount,
  vnToday,
} from '@/lib/format';

describe('formatting', () => {
  it.each([
    ['+84912345678', '+84 912 345 678'],
    ['0912345678', '+84 912 345 678'],
    ['84912345678', '+84 912 345 678'],
    ['0912 345 678', '+84 912 345 678'],
    ['12345', '12345'],
  ])('formats phone %s', (input, expected) => {
    expect(formatPhone(input)).toBe(expected);
  });

  it('formats VND with dots and the đồng sign', () => {
    expect(formatVnd(1234567).replace(/\s/g, ' ')).toBe('1.234.567 ₫');
    expect(formatVnd(0).replace(/\s/g, ' ')).toBe('0 ₫');
    expect(formatVnd(undefined)).toBe('—');
  });

  it('masks account numbers to the last 4 digits', () => {
    expect(maskAccount('0123456789')).toBe('•••• 6789');
    expect(maskAccount('****6789')).toBe('•••• 6789');
    expect(maskAccount(undefined)).toBe('—');
  });

  it('shows times in Asia/Ho_Chi_Minh', () => {
    expect(formatDateTime('2026-12-02T03:05:00Z')).toBe('02/12/2026 10:05');
    expect(formatDate('2026-11-30')).toBe('30/11/2026');
    // 23:30 UTC is already the next day in Vietnam
    expect(vnToday(new Date('2026-12-01T23:30:00Z'))).toBe('2026-12-02');
  });

  it('does calendar arithmetic', () => {
    expect(addDaysIso('2026-03-01', -1)).toBe('2026-02-28');
    expect(daysInclusive('2026-01-01', '2026-12-31')).toBe(365);
  });

  it('groups the TOTP secret by 4', () => {
    expect(groupSecret('JBSWY3DPEHPK3PXP')).toBe('JBSW Y3DP EHPK 3PXP');
  });
});

describe('error code → message', () => {
  it.each([
    ['INVALID_CREDENTIALS', 401, 'Email, mật khẩu hoặc mã xác thực không đúng'],
    ['ACCOUNT_BANNED', 403, 'Tài khoản quản trị đã bị vô hiệu hoá'],
    ['ACCESS_DENIED', 403, vi.errors.codes.ACCESS_DENIED],
    ['TOTP_UNAVAILABLE', 503, 'Hệ thống quản trị chưa được cấu hình, liên hệ bộ phận kỹ thuật'],
    ['LAST_SUPER_ADMIN', 409, 'Phải còn ít nhất một Super Admin đang hoạt động'],
    ['SAME_OPERATOR_FORBIDDEN', 403, vi.errors.codes.SAME_OPERATOR_FORBIDDEN],
  ])('%s', (code, status, message) => {
    expect(errorMessage(new ApiError({ status, code }))).toBe(message);
  });

  it('turns LOGIN_LOCKED Retry-After seconds into minutes', () => {
    expect(messageForCode({ status: 429, code: 'LOGIN_LOCKED', retryAfterSeconds: 600 })).toBe(
      'Đăng nhập sai quá nhiều lần. Thử lại sau 10 phút',
    );
  });

  it('falls back on the status for unknown codes', () => {
    expect(errorMessage(new ApiError({ status: 500, code: 'WHATEVER' }))).toBe(vi.errors.server);
    expect(errorMessage(new ApiError({ status: 418, code: 'WHATEVER' }))).toBe(vi.errors.generic);
    expect(errorMessage(new Error('x'))).toBe(vi.errors.generic);
  });
});

describe('diffFields', () => {
  it('marks changed keys', () => {
    const rows = diffFields(
      { roles: ['MODERATOR'], email: 'a' },
      { roles: ['FINANCE'], email: 'a' },
    );
    expect(rows).toEqual([
      { key: 'email', before: 'a', after: 'a', changed: false },
      { key: 'roles', before: ['MODERATOR'], after: ['FINANCE'], changed: true },
    ]);
  });
});

describe('passwordRules', () => {
  it('checks length, letters, digits, email and match', () => {
    expect(passwordRules('NewSecret456', 'NewSecret456', 'a@b.c').every((r) => r.ok)).toBe(true);
    expect(passwordRules('short1', 'short1', 'a@b.c').find((r) => !r.ok)?.label).toBe(
      vi.login.passwordRules.length,
    );
    expect(passwordRules('NoDigitsHere', 'NoDigitsHere', '').some((r) => !r.ok)).toBe(true);
    expect(passwordRules('NewSecret456', 'other', '').at(-1)?.ok).toBe(false);
  });
});

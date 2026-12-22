import { screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { afterEach, describe, expect, it } from 'vitest';
import { session } from '@/auth/session';
import { API, server } from '../server';
import { renderApp, signOut, tokenResponse } from '../utils';

const stats = http.get(`${API}/admin/statistics`, () =>
  HttpResponse.json({ from: '2026-11-01', to: '2026-11-30', granularity: 'DAY', buckets: [] }),
);

function problem(
  status: number,
  code: string,
  extra: Record<string, unknown> = {},
  headers: Record<string, string> = {},
) {
  return HttpResponse.json(
    { type: 'about:blank', title: 'x', status, code, ...extra },
    {
      status,
      headers: { 'Content-Type': 'application/problem+json', 'X-Request-Id': 'req-1', ...headers },
    },
  );
}

afterEach(() => signOut());

async function fillCredentials(user: ReturnType<typeof userEvent.setup>) {
  await user.type(screen.getByLabelText(/^Email/), 'admin@example.com');
  await user.type(screen.getByLabelText(/^Mật khẩu/), 'Secret123');
}

describe('W01 sign-in (FA-W01)', () => {
  it('first sign-in: enrollment → QR → confirm → new password → W02', async () => {
    const bodies: Record<string, unknown> = {};
    server.use(
      stats,
      http.post(`${API}/admin/auth/login`, async ({ request }) => {
        bodies.login = await request.json();
        return problem(403, 'TOTP_ENROLLMENT_REQUIRED', {
          enrollmentToken: 'enr-1',
          expiresAt: '2030-01-01T00:00:00Z',
        });
      }),
      http.post(`${API}/admin/auth/totp/enrollment`, async ({ request }) => {
        bodies.enroll = await request.json();
        return HttpResponse.json({
          secret: 'JBSWY3DPEHPK3PXP',
          otpauthUri: 'otpauth://totp/Nearby%20Admin:admin%40example.com?secret=JBSWY3DPEHPK3PXP',
          expiresAt: '2030-01-01T00:00:00Z',
        });
      }),
      http.post(`${API}/admin/auth/totp/enrollment/confirm`, async ({ request }) => {
        bodies.confirm = await request.json();
        return problem(403, 'PASSWORD_CHANGE_REQUIRED', {
          passwordChangeToken: 'pwd-1',
          expiresAt: '2030-01-01T00:00:00Z',
        });
      }),
      http.post(`${API}/admin/auth/password`, async ({ request }) => {
        bodies.password = await request.json();
        return HttpResponse.json(tokenResponse(['SUPER_ADMIN']));
      }),
    );
    const user = userEvent.setup();
    renderApp('/login');

    await fillCredentials(user);
    await user.click(screen.getByRole('button', { name: 'Đăng nhập' }));

    // Step 2: QR and grouped secret
    expect(await screen.findByRole('img', { name: /Mã QR/ })).toBeInTheDocument();
    expect(screen.getByTestId('totp-secret')).toHaveTextContent('JBSW Y3DP EHPK 3PXP');
    expect(bodies.login).toEqual({ identifier: 'admin@example.com', password: 'Secret123' });
    expect(bodies.enroll).toEqual({ enrollmentToken: 'enr-1' });

    await user.click(screen.getByRole('button', { name: 'Tôi đã thêm tài khoản' }));
    // Step 3: six digits auto-submit
    await user.type(screen.getByLabelText(/^Mã xác thực/), '123456');
    expect(await screen.findByText('Đặt mật khẩu mới')).toBeInTheDocument();
    expect(bodies.confirm).toEqual({ enrollmentToken: 'enr-1', code: '123456' });

    // Step 4
    await user.type(screen.getByLabelText(/^Mật khẩu mới/), 'NewSecret456');
    await user.type(screen.getByLabelText(/^Nhập lại mật khẩu mới/), 'NewSecret456');
    await user.click(screen.getByRole('button', { name: 'Lưu mật khẩu và vào hệ thống' }));

    expect(await screen.findByRole('heading', { name: 'Bảng điều khiển' })).toBeInTheDocument();
    expect(bodies.password).toEqual({ passwordChangeToken: 'pwd-1', newPassword: 'NewSecret456' });
    expect(session.getState().status).toBe('authenticated');
    // Refresh token in sessionStorage only, nothing in localStorage.
    expect(sessionStorage.getItem('nearby-admin.refreshToken')).toBe('refresh-1');
    expect(JSON.stringify(localStorage)).not.toContain('refresh');
  });

  it('wrong code: generic message and the code field is cleared', async () => {
    server.use(http.post(`${API}/admin/auth/login`, () => problem(401, 'INVALID_CREDENTIALS')));
    const user = userEvent.setup();
    renderApp('/login');
    await fillCredentials(user);
    const code = screen.getByLabelText(/^Mã xác thực/);
    await user.type(code, '111111');
    expect(await screen.findByRole('alert')).toHaveTextContent(
      'Email, mật khẩu hoặc mã xác thực không đúng',
    );
    expect(screen.getByRole('alert')).toHaveTextContent('Mã tra cứu: req-1');
    expect(code).toHaveValue('');
  });

  it('LOGIN_LOCKED shows the wait from Retry-After', async () => {
    server.use(
      http.post(`${API}/admin/auth/login`, () =>
        problem(429, 'LOGIN_LOCKED', {}, { 'Retry-After': '840' }),
      ),
    );
    const user = userEvent.setup();
    renderApp('/login');
    await fillCredentials(user);
    await user.click(screen.getByRole('button', { name: 'Đăng nhập' }));
    expect(await screen.findByRole('alert')).toHaveTextContent(
      'Đăng nhập sai quá nhiều lần. Thử lại sau 14 phút',
    );
  });

  it('ACCOUNT_BANNED', async () => {
    server.use(http.post(`${API}/admin/auth/login`, () => problem(403, 'ACCOUNT_BANNED')));
    const user = userEvent.setup();
    renderApp('/login');
    await fillCredentials(user);
    await user.click(screen.getByRole('button', { name: 'Đăng nhập' }));
    expect(await screen.findByRole('alert')).toHaveTextContent(
      'Tài khoản quản trị đã bị vô hiệu hoá',
    );
  });

  it('an expired step token goes back to step 1', async () => {
    server.use(
      http.post(`${API}/admin/auth/login`, () =>
        problem(403, 'PASSWORD_CHANGE_REQUIRED', { passwordChangeToken: 'p' }),
      ),
      http.post(`${API}/admin/auth/password`, () => problem(401, 'ADMIN_STEP_TOKEN_INVALID')),
    );
    const user = userEvent.setup();
    renderApp('/login');
    await fillCredentials(user);
    await user.click(screen.getByRole('button', { name: 'Đăng nhập' }));
    await user.type(await screen.findByLabelText(/^Mật khẩu mới/), 'NewSecret456');
    await user.type(screen.getByLabelText(/^Nhập lại/), 'NewSecret456');
    await user.click(screen.getByRole('button', { name: 'Lưu mật khẩu và vào hệ thống' }));
    await waitFor(() =>
      expect(screen.getByRole('button', { name: 'Đăng nhập' })).toBeInTheDocument(),
    );
    expect(screen.getByRole('status')).toHaveTextContent('Bước đăng nhập đã hết hạn');
  });
});

import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { afterEach, describe, expect, it } from 'vitest';
import type { AuditEntry, StaffView } from '@/api/types';
import { API, server } from '../server';
import { ME, page, renderApp, signIn, signOut } from '../utils';

afterEach(() => signOut());

function problem(status: number, code: string, extra: Record<string, unknown> = {}) {
  return HttpResponse.json(
    { status, code, ...extra },
    { status, headers: { 'Content-Type': 'application/problem+json', 'X-Request-Id': 'req-9' } },
  );
}

const SUPER: StaffView = {
  id: ME,
  email: 'admin@example.com',
  displayName: 'Trần Quản Trị',
  roles: ['SUPER_ADMIN'],
  status: 'ACTIVE',
  totpEnrolled: true,
  passwordChangeRequired: false,
  createdAt: '2026-12-01T00:00:00Z',
};

describe('W16 staff accounts (FA-W16)', () => {
  it('creates a staff account with roles', async () => {
    signIn(['SUPER_ADMIN']);
    let body: Record<string, unknown> | undefined;
    const created: StaffView = {
      ...SUPER,
      id: 'new-1',
      email: 'mod@example.com',
      displayName: 'Moderator One',
      roles: ['MODERATOR'],
      totpEnrolled: false,
      passwordChangeRequired: true,
    };
    server.use(
      http.get(`${API}/admin/staff`, () => HttpResponse.json(body ? [SUPER, created] : [SUPER])),
      http.post(`${API}/admin/staff`, async ({ request }) => {
        body = (await request.json()) as Record<string, unknown>;
        return HttpResponse.json(created, { status: 201 });
      }),
    );
    const user = userEvent.setup();
    renderApp('/staff');
    await user.click(await screen.findByRole('button', { name: 'Thêm tài khoản' }));
    const dialog = await screen.findByRole('dialog');
    await user.type(within(dialog).getByLabelText(/^Email/), 'mod@example.com');
    await user.type(within(dialog).getByLabelText(/^Tên hiển thị/), 'Moderator One');
    // At least one role is required.
    await user.click(within(dialog).getByRole('button', { name: 'Thêm tài khoản' }));
    expect(await within(dialog).findByText('Chọn ít nhất một vai trò')).toBeInTheDocument();
    await user.click(within(dialog).getByRole('checkbox', { name: 'Kiểm duyệt' }));
    await user.click(within(dialog).getByRole('button', { name: 'Thêm tài khoản' }));

    expect(await within(dialog).findByText(/Gửi mật khẩu tạm cho đồng nghiệp/)).toBeInTheDocument();
    expect(body).toMatchObject({
      email: 'mod@example.com',
      displayName: 'Moderator One',
      roles: ['MODERATOR'],
    });
    expect(String(body?.temporaryPassword)).toMatch(/^(?=.*\d)(?=.*[A-Za-z]).{8,}$/);
  });

  it('shows EMAIL_UNAVAILABLE under the email field', async () => {
    signIn(['SUPER_ADMIN']);
    server.use(
      http.get(`${API}/admin/staff`, () => HttpResponse.json([SUPER])),
      http.post(`${API}/admin/staff`, () => problem(409, 'EMAIL_UNAVAILABLE')),
    );
    const user = userEvent.setup();
    renderApp('/staff');
    await user.click(await screen.findByRole('button', { name: 'Thêm tài khoản' }));
    const dialog = await screen.findByRole('dialog');
    await user.type(within(dialog).getByLabelText(/^Email/), 'taken@example.com');
    await user.type(within(dialog).getByLabelText(/^Tên hiển thị/), 'Someone');
    await user.click(within(dialog).getByRole('checkbox', { name: 'Hỗ trợ' }));
    await user.click(within(dialog).getByRole('button', { name: 'Thêm tài khoản' }));
    const email = within(dialog).getByLabelText(/^Email/);
    await waitFor(() => expect(email).toHaveAttribute('aria-invalid', 'true'));
    expect(
      within(dialog).getByText('Email này đã được dùng cho tài khoản khác'),
    ).toBeInTheDocument();
  });

  it('changes roles and explains 409 LAST_SUPER_ADMIN', async () => {
    signIn(['SUPER_ADMIN']);
    const other: StaffView = {
      ...SUPER,
      id: 'other',
      email: 'fin@example.com',
      displayName: 'Finance One',
      roles: ['FINANCE'],
    };
    const puts: unknown[] = [];
    server.use(
      http.get(`${API}/admin/staff`, () => HttpResponse.json([SUPER, other])),
      http.put(`${API}/admin/staff/:id/roles`, async ({ params, request }) => {
        puts.push({ id: params.id, body: await request.json() });
        return params.id === ME
          ? problem(409, 'LAST_SUPER_ADMIN')
          : HttpResponse.json({ ...other, roles: ['FINANCE', 'SUPPORT'] });
      }),
    );
    const user = userEvent.setup();
    renderApp('/staff');

    const table = await screen.findByRole('table');
    await user.click(within(table).getByRole('button', { name: 'Sửa vai trò Finance One' }));
    let dialog = await screen.findByRole('dialog');
    expect(within(dialog).getByText(/bị đăng xuất khỏi mọi phiên/)).toBeInTheDocument();
    await user.click(within(dialog).getByRole('checkbox', { name: 'Hỗ trợ' }));
    await user.click(within(dialog).getByRole('button', { name: 'Lưu' }));
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument());
    expect(puts[0]).toEqual({ id: 'other', body: { roles: ['FINANCE', 'SUPPORT'] } });

    // Removing SUPER_ADMIN from oneself: warned first, then refused by the server.
    await user.click(
      within(screen.getByRole('table')).getByRole('button', { name: 'Sửa vai trò Trần Quản Trị' }),
    );
    dialog = await screen.findByRole('dialog');
    expect(within(dialog).getByText(/phiên của bạn sẽ kết thúc/)).toBeInTheDocument();
    await user.click(within(dialog).getByRole('checkbox', { name: 'Tài chính' }));
    await user.click(within(dialog).getByRole('checkbox', { name: 'Super Admin' }));
    await user.click(within(dialog).getByRole('button', { name: 'Lưu' }));
    expect(await within(dialog).findByRole('alert')).toHaveTextContent(
      'Phải còn ít nhất một Super Admin đang hoạt động',
    );
    expect(within(dialog).getByRole('alert')).toHaveTextContent('Mã tra cứu: req-9');
  });
});

describe('W15 audit log (FA-W15)', () => {
  const row = (id: number, extra: Partial<AuditEntry> = {}): AuditEntry => ({
    id,
    createdAt: '2026-12-02T03:05:11Z',
    actorId: ME,
    actorName: 'Trần Quản Trị',
    actorRoles: 'SUPER_ADMIN',
    action: 'STAFF_ROLES_CHANGED',
    targetType: 'STAFF',
    targetId: '6f1c0000-0000-4000-8000-000000000000',
    before: { roles: ['MODERATOR'] },
    after: { roles: ['FINANCE'] },
    reason: null as unknown as undefined,
    ip: '203.0.113.7',
    userAgent: 'Mozilla/5.0',
    requestId: 'req-staff-1',
    ...extra,
  });

  it('puts filters in the query string, loads more with the cursor and renders the diff', async () => {
    signIn(['SUPER_ADMIN']);
    const urls: URL[] = [];
    server.use(
      http.get(`${API}/admin/audit-log`, ({ request }) => {
        const url = new URL(request.url);
        urls.push(url);
        return url.searchParams.get('cursor') === 'c2'
          ? HttpResponse.json(
              page([row(2, { action: 'STAFF_CREATED', actorId: undefined, actorName: undefined })]),
            )
          : HttpResponse.json(page([row(1)], 'c2'));
      }),
    );
    const user = userEvent.setup();
    const { router } = renderApp('/audit');
    await screen.findByText('STAFF_ROLES_CHANGED');

    await user.type(screen.getByLabelText('Hành động'), 'staff_roles_changed');
    await user.click(screen.getByRole('button', { name: 'Tìm kiếm' }));
    await waitFor(() =>
      expect(router.state.location.search).toContain('action=STAFF_ROLES_CHANGED'),
    );
    await waitFor(() =>
      expect(urls.at(-1)?.searchParams.get('action')).toBe('STAFF_ROLES_CHANGED'),
    );

    await user.click(await screen.findByRole('button', { name: 'Tải thêm' }));
    await screen.findByText('STAFF_CREATED');
    expect(urls.at(-1)?.searchParams.get('cursor')).toBe('c2');
    expect(screen.getByText('Hệ thống')).toBeInTheDocument();

    await user.click(screen.getAllByRole('button', { name: 'Chi tiết' })[0]);
    expect(screen.getByRole('columnheader', { name: 'Trước' })).toBeInTheDocument();
    expect(screen.getByText('["MODERATOR"]')).toBeInTheDocument();
    expect(screen.getByText('["FINANCE"]')).toBeInTheDocument();
    expect(screen.getByText('req-staff-1')).toBeInTheDocument();
  });
});

describe('W08 finance (FP10)', () => {
  it('two clicks in the same dialog send the same Idempotency-Key', async () => {
    signIn(['FINANCE']);
    const keys: (string | null)[] = [];
    server.use(
      http.get(`${API}/admin/payouts/batches`, () => HttpResponse.json(page([]))),
      http.post(`${API}/admin/payouts/batches`, ({ request }) => {
        keys.push(request.headers.get('Idempotency-Key'));
        // First attempt fails (gateway hiccup); the retry must replay the same key.
        return keys.length === 1
          ? problem(503, 'SERVICE_UNAVAILABLE')
          : HttpResponse.json(
              { batchRef: 'B-1', payoutCount: 0, totalAmount: 0, lines: [] },
              { status: 201 },
            );
      }),
      http.get(`${API}/admin/payouts/batches/B-1`, () =>
        HttpResponse.json({
          batchRef: 'B-1',
          payoutCount: 1,
          totalAmount: 500000,
          lines: [
            {
              payoutId: 'p1',
              maskedAccountNumber: '0123456789',
              amount: 500000,
              status: 'PROCESSING',
              bankName: 'VCB',
              accountHolderName: 'NGUYEN VAN A',
            },
          ],
        }),
      ),
    );
    const user = userEvent.setup();
    const { router } = renderApp('/finance?tab=payouts');
    await user.click(await screen.findByRole('button', { name: 'Tạo lô chi trả' }));
    const dialog = await screen.findByRole('dialog');
    const confirm = within(dialog).getByRole('button', { name: 'Tạo lô chi trả' });
    await user.click(confirm);
    expect(await within(dialog).findByRole('alert')).toBeInTheDocument();
    await user.click(confirm);
    await waitFor(() => expect(router.state.location.pathname).toBe('/finance/batches/B-1'));
    expect(keys).toHaveLength(2);
    expect(keys[0]).toMatch(/^[0-9a-f-]{36}$/);
    expect(keys[1]).toBe(keys[0]);
    // Account numbers are never shown in full.
    expect(
      await within(await screen.findByRole('table')).findByText('•••• 6789'),
    ).toBeInTheDocument();
    expect(screen.queryByText('0123456789')).not.toBeInTheDocument();
  });
});

describe('W02 dashboard (FA-W02)', () => {
  it('renders missing map keys and fields as 0', async () => {
    signIn(['SUPPORT']);
    server.use(
      http.get(`${API}/admin/statistics`, () =>
        HttpResponse.json({
          from: '2026-11-01',
          to: '2026-11-02',
          granularity: 'DAY',
          buckets: [
            {
              start: '2026-11-01',
              activeUsers: 5,
              newUsers: 1,
              gmvByPaymentMethod: { CASH: 2350000 },
            },
            { start: '2026-11-02', activeUsers: 7, gmvByPaymentMethod: { SAFE_PAYMENT: 510000 } },
          ],
        }),
      ),
    );
    renderApp('/');
    const tile = (label: string) => screen.getAllByText(label)[0].parentElement as HTMLElement;
    await screen.findAllByText('Người dùng hoạt động');
    expect(tile('Người dùng hoạt động')).toHaveTextContent('7');
    expect(tile('Tin đăng mới')).toHaveTextContent('0');
    expect(tile('Báo cáo')).toHaveTextContent('0');
    expect(tile('GMV').textContent?.replace(/\s/g, ' ')).toContain('2.860.000 ₫');
  });

  it('blocks a 400-day range client-side', async () => {
    signIn(['SUPPORT']);
    let calls = 0;
    server.use(
      http.get(`${API}/admin/statistics`, () => {
        calls += 1;
        return HttpResponse.json({ buckets: [] });
      }),
    );
    renderApp('/?from=2025-01-01&to=2026-02-05&preset=custom');
    expect((await screen.findAllByText('Khoảng thời gian tối đa 366 ngày')).length).toBeGreaterThan(
      0,
    );
    expect(screen.getByRole('button', { name: 'Áp dụng' })).toBeDisabled();
    expect(calls).toBe(0);
  });

  it('shows INVALID_STATISTICS_RANGE when the server refuses', async () => {
    signIn(['SUPPORT']);
    server.use(http.get(`${API}/admin/statistics`, () => problem(400, 'INVALID_STATISTICS_RANGE')));
    renderApp('/');
    expect(await screen.findByRole('alert')).toHaveTextContent(
      'Khoảng thời gian không hợp lệ (tối đa 366 ngày)',
    );
  });
});

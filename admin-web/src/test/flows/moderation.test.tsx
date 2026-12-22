import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { afterEach, describe, expect, it } from 'vitest';
import type { AdminDisputeView, QueueItem, User360 } from '@/api/types';
import { API, server } from '../server';
import { ME, page, renderApp, signIn, signOut } from '../utils';

afterEach(() => signOut());

const REPORT: QueueItem = {
  id: 'r1',
  targetType: 'LISTING',
  targetId: 'L1',
  targetUserId: 'u-target',
  targetUserName: 'Người Bán',
  reporterId: 'u-reporter',
  reporterName: 'Người Mua',
  reasonCode: 'SCAM',
  reasonLabel: 'Lừa đảo',
  status: 'IN_REVIEW',
  assignedTo: ME,
  createdAt: '2026-12-01T00:00:00Z',
  version: 3,
};

function reportHandlers(decision: (body: unknown) => Response) {
  return [
    http.get(`${API}/admin/reports`, () => HttpResponse.json(page([REPORT]))),
    http.get(`${API}/report-reasons`, () =>
      HttpResponse.json([{ id: 1, code: 'SCAM', label: 'Lừa đảo' }]),
    ),
    http.get(`${API}/admin/reports/r1`, () =>
      HttpResponse.json({
        report: REPORT,
        targetSnapshot: { title: 'Xe đạp cũ', price: 500000 },
        evidenceUrls: [],
      }),
    ),
    http.post(`${API}/admin/reports/r1/decision`, async ({ request }) =>
      decision(await request.json()),
    ),
  ];
}

describe('W03 report queue (FW3)', () => {
  it('decides UPHELD + SUSPEND 7 days with the version shown', async () => {
    signIn(['MODERATOR']);
    let body: unknown;
    server.use(
      ...reportHandlers((b) => {
        body = b;
        return HttpResponse.json({ ...REPORT, status: 'UPHELD', version: 4 });
      }),
    );
    const user = userEvent.setup();
    renderApp('/reports/r1');
    expect(await screen.findByText('Xe đạp cũ')).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Xác nhận vi phạm' }));
    const dialog = await screen.findByRole('dialog');
    // R5: a listing report offers REMOVE_LISTING but not HIDE_REVIEW.
    const action = within(dialog).getByLabelText(/^Hành động/);
    expect(within(action).queryByRole('option', { name: 'Ẩn đánh giá' })).toBeNull();
    await user.selectOptions(action, 'SUSPEND');
    await user.selectOptions(within(dialog).getByLabelText(/^Thời hạn/), '7');
    await user.type(within(dialog).getByLabelText(/^Lý do/), 'Bán hàng giả');
    await user.click(within(dialog).getByRole('button', { name: /Xác nhận vi phạm/ }));
    await waitFor(() =>
      expect(body).toEqual({
        version: 3,
        outcome: 'UPHELD',
        action: 'SUSPEND',
        durationDays: 7,
        reason: 'Bán hàng giả',
      }),
    );
  });

  it('a stale version keeps the dialog open and reloads', async () => {
    signIn(['MODERATOR']);
    let detailLoads = 0;
    server.use(
      // First matching handler wins: count the detail loads before the shared handlers.
      http.get(`${API}/admin/reports/r1`, () => {
        detailLoads += 1;
        return HttpResponse.json({ report: REPORT, targetSnapshot: {}, evidenceUrls: [] });
      }),
      ...reportHandlers(() =>
        HttpResponse.json(
          { status: 409, code: 'VERSION_CONFLICT', currentVersion: 4 },
          { status: 409 },
        ),
      ),
    );
    const user = userEvent.setup();
    renderApp('/reports/r1');
    await user.click(await screen.findByRole('button', { name: 'Bác bỏ' }));
    const dialog = await screen.findByRole('dialog');
    await user.type(within(dialog).getByLabelText(/^Lý do/), 'Không vi phạm');
    await user.click(within(dialog).getByRole('button', { name: 'Bác bỏ' }));
    expect(await within(dialog).findByRole('alert')).toHaveTextContent(
      'Mục đã thay đổi, đã tải lại',
    );
    await waitFor(() => expect(detailLoads).toBeGreaterThan(1));
    expect(within(dialog).getByLabelText(/^Lý do/)).toHaveValue('Không vi phạm');
  });
});

describe('W05 User 360 and W06 sanctions (FW5, FW6)', () => {
  const view = (role: string): User360 => ({
    profile: {
      id: 'u1',
      displayName: 'Lan Anh',
      phone: '+84912345678',
      role,
      status: 'ACTIVE',
      createdAt: '2026-01-01T00:00:00Z',
    },
    reputation: { score: 4.5, tier: 'TRUSTED' },
    sanctions: [],
    reportsFiled: [],
    reportsAbout: [],
    transactions: [],
    disputes: [],
    areaVerifications: [
      {
        id: 'v1',
        kind: 'INITIAL',
        result: 'ACCEPTED',
        latitude: null as unknown as undefined,
        longitude: null as unknown as undefined,
        signals: [],
      },
    ],
  });

  it('issues a 7-day suspension from User 360', async () => {
    signIn(['MODERATOR']);
    let body: unknown;
    server.use(
      http.get(`${API}/admin/users/u1/360`, () => HttpResponse.json(view('USER'))),
      http.post(`${API}/admin/sanctions`, async ({ request }) => {
        body = await request.json();
        return HttpResponse.json({ id: 's1', status: 'ACTIVE' }, { status: 201 });
      }),
    );
    const user = userEvent.setup();
    renderApp('/users/u1');
    expect(
      await screen.findByText('Lượt xem User 360 được ghi vào audit log.'),
    ).toBeInTheDocument();
    expect(screen.getByText('+84 912 345 678')).toBeInTheDocument();
    await user.click(screen.getByRole('tab', { name: 'Xác minh khu vực' }));
    expect(screen.getByText('Toạ độ đã xoá sau 90 ngày')).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: 'Tạm khoá' }));
    const dialog = await screen.findByRole('dialog');
    await user.type(within(dialog).getByLabelText(/^Lý do/), 'Spam');
    await user.click(within(dialog).getByRole('button', { name: 'Tạm khoá 7 ngày' }));
    await waitFor(() =>
      expect(body).toEqual({ userId: 'u1', type: 'SUSPENSION', reason: 'Spam', durationDays: 7 }),
    );
  });

  it('offers no sanction for a staff account', async () => {
    signIn(['MODERATOR']);
    server.use(http.get(`${API}/admin/users/u1/360`, () => HttpResponse.json(view('ADMIN'))));
    renderApp('/users/u1');
    expect(
      await screen.findByText('Không thể xử phạt tài khoản quản trị hoặc chính bạn.'),
    ).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Cấm vĩnh viễn' })).toBeNull();
  });
});

describe('W07 disputes with two-person approval (FW7)', () => {
  const base: AdminDisputeView = {
    id: 'd1',
    type: 'PAYMENT',
    raisedBy: 'buyer',
    raisedByName: 'Người Mua',
    againstUserId: 'seller',
    againstUserName: 'Người Bán',
    status: 'IN_REVIEW',
    assignedTo: ME,
    createdAt: '2026-12-01T00:00:00Z',
    version: 5,
    payment: { status: 'SUCCEEDED_HELD', total: 510000, amount: 500000, method: 'SAFE_PAYMENT' },
    evidence: [],
  };

  it('a moderator proposes a refund; REFUND with RELEASE is refused client-side', async () => {
    signIn(['MODERATOR']);
    let body: unknown;
    server.use(
      http.get(`${API}/admin/disputes`, () => HttpResponse.json(page([base]))),
      http.get(`${API}/admin/disputes/d1`, () => HttpResponse.json(base)),
      http.post(`${API}/admin/disputes/d1/resolution`, async ({ request }) => {
        body = await request.json();
        return HttpResponse.json({
          ...base,
          proposal: { outcome: 'UPHELD', actions: ['REFUND'], proposedBy: ME },
        });
      }),
    );
    const user = userEvent.setup();
    renderApp('/disputes/d1');
    await user.click(await screen.findByRole('button', { name: 'Ra quyết định' }));
    const dialog = await screen.findByRole('dialog');
    await user.click(within(dialog).getByRole('checkbox', { name: /Hoàn tiền cho người mua/ }));
    await user.click(within(dialog).getByRole('checkbox', { name: /Giải ngân cho người bán/ }));
    expect(
      within(dialog).getByText('Không thể chọn cùng lúc hoàn tiền và giải ngân.'),
    ).toBeInTheDocument();
    expect(within(dialog).getByRole('button', { name: 'Ra quyết định' })).toBeDisabled();
    await user.click(within(dialog).getByRole('checkbox', { name: /Giải ngân cho người bán/ }));
    await user.type(within(dialog).getByLabelText(/^Ghi chú/), 'Hàng không đúng mô tả');
    await user.click(within(dialog).getByRole('button', { name: 'Ra quyết định' }));
    await waitFor(() =>
      expect(body).toEqual({
        version: 5,
        outcome: 'UPHELD',
        actions: ['REFUND'],
        note: 'Hàng không đúng mô tả',
      }),
    );
  });

  it('Finance approves someone else’s proposal; the proposer cannot', async () => {
    const proposal = {
      ...base,
      proposal: {
        outcome: 'UPHELD' as const,
        actions: ['REFUND' as const],
        proposedBy: 'mod-2',
        note: 'Hoàn',
      },
    };
    let approved: unknown;
    server.use(
      http.get(`${API}/admin/disputes`, () => HttpResponse.json(page([proposal]))),
      http.get(`${API}/admin/disputes/d1`, () => HttpResponse.json(proposal)),
      http.post(`${API}/admin/disputes/d1/approve`, async ({ request }) => {
        approved = await request.json();
        return HttpResponse.json({ ...proposal, status: 'RESOLVED_UPHELD' });
      }),
    );
    signIn(['FINANCE']);
    const user = userEvent.setup();
    renderApp('/disputes/d1');
    expect((await screen.findAllByText(/Hoàn 510\.000\s₫ cho người mua/)).length).toBeGreaterThan(
      0,
    );
    // Finance has no moderator actions.
    expect(screen.queryByRole('button', { name: 'Ra quyết định' })).toBeNull();
    await user.click(screen.getByRole('button', { name: 'Duyệt' }));
    const dialog = await screen.findByRole('dialog');
    await user.click(within(dialog).getByRole('button', { name: 'Duyệt' }));
    await waitFor(() => expect(approved).toEqual({ version: 5 }));

    signOut();
  });

  it('the proposer sees why they cannot approve', async () => {
    const proposal = {
      ...base,
      proposal: { outcome: 'UPHELD' as const, actions: ['REFUND' as const], proposedBy: ME },
    };
    server.use(
      http.get(`${API}/admin/disputes`, () => HttpResponse.json(page([proposal]))),
      http.get(`${API}/admin/disputes/d1`, () => HttpResponse.json(proposal)),
    );
    signIn(['SUPER_ADMIN']);
    renderApp('/disputes/d1');
    expect(
      await screen.findByText('Bạn là người đề xuất nên không thể tự duyệt.'),
    ).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Duyệt' })).toBeNull();
  });
});

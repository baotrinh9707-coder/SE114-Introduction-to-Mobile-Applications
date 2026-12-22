import { screen, within } from '@testing-library/react';
import { http, HttpResponse } from 'msw';
import { afterEach, describe, expect, it } from 'vitest';
import { API, server } from '../server';
import { renderApp, signIn, signOut } from '../utils';

afterEach(() => signOut());

describe('role-based menu and route guards (FR-AD-02)', () => {
  it('a FINANCE user sees the dashboard, disputes (money approval) and finance only; /staff is 403', async () => {
    signIn(['FINANCE']);
    server.use(http.get(`${API}/admin/staff`, () => HttpResponse.json([])));
    renderApp('/staff');
    expect(
      await screen.findByRole('heading', { name: 'Không có quyền truy cập' }),
    ).toBeInTheDocument();
    const nav = screen.getAllByRole('navigation', { name: 'Menu chính' })[0];
    const items = within(nav)
      .getAllByRole('link')
      .map((a) => a.textContent);
    expect(items).toEqual(['Bảng điều khiển', 'Tranh chấp', 'Tài chính']);
  });

  it('a SUPPORT user sees only the dashboard', async () => {
    signIn(['SUPPORT']);
    server.use(http.get(`${API}/admin/statistics`, () => HttpResponse.json({ buckets: [] })));
    renderApp('/');
    const nav = (await screen.findAllByRole('navigation', { name: 'Menu chính' }))[0];
    expect(
      within(nav)
        .getAllByRole('link')
        .map((a) => a.textContent),
    ).toEqual(['Bảng điều khiển']);
  });

  it('an anonymous visitor is sent to /login with the requested route', async () => {
    const { router } = renderApp('/audit?action=X');
    expect(await screen.findByRole('button', { name: 'Đăng nhập' })).toBeInTheDocument();
    expect(router.state.location.search).toContain('next=%2Faudit%3Faction%3DX');
  });
});

import { screen } from '@testing-library/react';
import { http, HttpResponse } from 'msw';
import { afterEach, describe, expect, it } from 'vitest';
import { createClient } from '@/api/client';
import { SessionManager, session } from '@/auth/session';
import { API, server } from '../server';
import { renderApp, signIn, signOut, tokenResponse } from '../utils';

afterEach(() => signOut());

describe('session (FR-AD-01)', () => {
  it('three parallel requests with an expired access token trigger exactly one refresh', async () => {
    const manager = new SessionManager(sessionStorage, 30 * 60_000);
    manager.start(
      tokenResponse(['SUPER_ADMIN'], { accessInMs: -1000, refreshToken: 'old' }),
      'a@b.c',
    );
    const fresh = tokenResponse(['SUPER_ADMIN'], { refreshToken: 'new' });
    let refreshes = 0;
    server.use(
      http.post(`${API}/admin/auth/refresh`, async ({ request }) => {
        refreshes += 1;
        expect(await request.json()).toEqual({ refreshToken: 'old' });
        await new Promise((r) => setTimeout(r, 20));
        return HttpResponse.json(fresh);
      }),
      http.get(`${API}/admin/staff`, ({ request }) =>
        request.headers.get('Authorization') === `Bearer ${fresh.accessToken}`
          ? HttpResponse.json([])
          : HttpResponse.json({ status: 401, code: 'UNAUTHENTICATED' }, { status: 401 }),
      ),
    );
    const client = createClient(manager);
    const results = await Promise.all([
      client.get('/admin/staff'),
      client.get('/admin/staff'),
      client.get('/admin/staff'),
    ]);
    expect(results).toEqual([[], [], []]);
    expect(refreshes).toBe(1);
    // The rotated refresh token is stored.
    expect(sessionStorage.getItem('nearby-admin.refreshToken')).toBe('new');
  });

  it('ADMIN_SESSION_EXPIRED leads to /login with the idle message', async () => {
    signIn(['SUPER_ADMIN'], { accessInMs: -1000 });
    server.use(
      http.get(`${API}/admin/statistics`, () =>
        HttpResponse.json({ status: 401, code: 'UNAUTHENTICATED' }, { status: 401 }),
      ),
      http.post(`${API}/admin/auth/refresh`, () =>
        HttpResponse.json({ status: 401, code: 'ADMIN_SESSION_EXPIRED' }, { status: 401 }),
      ),
    );
    const { router } = renderApp('/');
    expect(await screen.findByText('Phiên đã hết hạn do không hoạt động')).toBeInTheDocument();
    expect(router.state.location.pathname).toBe('/login');
    expect(session.getState().status).toBe('anonymous');
    expect(sessionStorage.getItem('nearby-admin.refreshToken')).toBeNull();
  });

  it('logout calls the API and drops both tokens', async () => {
    signIn(['SUPPORT']);
    let body: unknown;
    server.use(
      http.get(`${API}/admin/statistics`, () => HttpResponse.json({ buckets: [] })),
      http.post(`${API}/admin/auth/logout`, async ({ request }) => {
        body = await request.json();
        return new HttpResponse(null, { status: 204 });
      }),
    );
    renderApp('/');
    (await screen.findByRole('button', { name: /Đăng xuất/ })).click();
    expect(await screen.findByRole('button', { name: 'Đăng nhập' })).toBeInTheDocument();
    expect(body).toEqual({ refreshToken: 'refresh-1' });
    expect(session.getAccessToken()).toBeNull();
  });
});

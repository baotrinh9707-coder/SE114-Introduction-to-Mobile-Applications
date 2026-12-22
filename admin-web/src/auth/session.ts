import { hasCode, isApiError } from '@/api/errors';
import { postPublic } from '@/api/http';
import type { TokenResponse } from '@/api/types';
import { env } from '@/lib/env';
import { decodeAdminClaims, type AdminClaims } from './jwt';
import { decideSession, type SessionTimes } from './sessionPolicy';

export type EndReason = 'idle' | 'expired' | 'revoked' | 'logout';

export interface SessionState {
  status: 'restoring' | 'anonymous' | 'authenticated';
  claims: AdminClaims | null;
  email: string | null;
  sessionEndsAt: number | null;
  endReason: EndReason | null;
}

const REFRESH_KEY = 'nearby-admin.refreshToken';
const EMAIL_KEY = 'nearby-admin.email';
const ENDS_KEY = 'nearby-admin.sessionEndsAt';

/** Answers that end the session: the user must sign in again. */
const SESSION_END_CODES = [
  'ADMIN_SESSION_EXPIRED',
  'REFRESH_TOKEN_REUSED',
  'INVALID_REFRESH_TOKEN',
  'ADMIN_SESSION_REQUIRED',
  'ACCOUNT_BANNED',
];

/**
 * Holds the admin-web session: the access token in memory only, the refresh token in
 * sessionStorage (survives a reload, not a new tab). One refresh in flight at a time.
 */
export class SessionManager {
  private accessToken: string | null = null;
  private accessExpiresAt = 0;
  private refreshPromise: Promise<void> | null = null;
  private lastActivityAt: number;
  private lastRefreshAt = 0;
  private state: SessionState;
  private readonly listeners = new Set<() => void>();

  constructor(
    private readonly storage: Storage,
    readonly idleTimeoutMs: number,
    private readonly now: () => number = () => Date.now(),
  ) {
    this.lastActivityAt = now();
    const hasRefresh = !!storage.getItem(REFRESH_KEY);
    this.state = {
      status: hasRefresh ? 'restoring' : 'anonymous',
      claims: null,
      email: storage.getItem(EMAIL_KEY),
      sessionEndsAt: Number(storage.getItem(ENDS_KEY)) || null,
      endReason: null,
    };
  }

  subscribe = (listener: () => void): (() => void) => {
    this.listeners.add(listener);
    return () => this.listeners.delete(listener);
  };

  getState = (): SessionState => this.state;

  private setState(patch: Partial<SessionState>) {
    this.state = { ...this.state, ...patch };
    this.listeners.forEach((l) => l());
  }

  markActivity(): void {
    this.lastActivityAt = this.now();
  }

  times(): SessionTimes {
    return {
      now: this.now(),
      lastActivityAt: this.lastActivityAt,
      lastRefreshAt: this.lastRefreshAt,
      accessExpiresAt: this.accessExpiresAt,
      sessionEndsAt: this.state.sessionEndsAt ?? 0,
      idleTimeoutMs: this.idleTimeoutMs,
    };
  }

  /** Stores a fresh token pair (sign-in, enrollment confirm, password change, refresh). */
  start(tokens: TokenResponse, email?: string): void {
    this.applyTokens(tokens);
    if (email) {
      this.storage.setItem(EMAIL_KEY, email);
    }
    this.lastActivityAt = this.now();
    this.setState({ email: email ?? this.state.email, endReason: null });
  }

  private applyTokens(tokens: TokenResponse): void {
    if (!tokens.accessToken || !tokens.refreshToken) throw new Error('Incomplete token response');
    const claims = decodeAdminClaims(tokens.accessToken);
    if (!claims) throw new Error('Unreadable access token');
    this.accessToken = tokens.accessToken;
    this.accessExpiresAt = tokens.accessTokenExpiresAt
      ? Date.parse(tokens.accessTokenExpiresAt)
      : (claims.exp ?? 0) * 1000;
    const endsAt = tokens.refreshTokenExpiresAt ? Date.parse(tokens.refreshTokenExpiresAt) : null;
    this.storage.setItem(REFRESH_KEY, tokens.refreshToken);
    if (endsAt) this.storage.setItem(ENDS_KEY, String(endsAt));
    this.lastRefreshAt = this.now();
    this.setState({ status: 'authenticated', claims, sessionEndsAt: endsAt });
  }

  getAccessToken(): string | null {
    return this.accessToken;
  }

  hasRefreshToken(): boolean {
    return !!this.storage.getItem(REFRESH_KEY);
  }

  /** Called before each authenticated request and by the periodic tick. */
  async ensureFresh(): Promise<void> {
    if (this.state.status !== 'authenticated') return;
    const decision = decideSession(this.times());
    if (decision === 'end-idle') this.end('idle');
    else if (decision === 'end-expired') this.end('expired');
    else if (decision === 'refresh') await this.refresh();
  }

  /** Single-flight refresh: concurrent callers wait for the same call. */
  refresh(): Promise<void> {
    if (this.refreshPromise) return this.refreshPromise;
    const refreshToken = this.storage.getItem(REFRESH_KEY);
    if (!refreshToken) {
      this.end('revoked');
      return Promise.reject(new Error('No refresh token'));
    }
    this.refreshPromise = postPublic<TokenResponse>('/admin/auth/refresh', { refreshToken })
      .then((tokens) => this.applyTokens(tokens))
      .catch((e: unknown) => {
        if (hasCode(e, ...SESSION_END_CODES) || (isApiError(e) && e.status === 401)) {
          const ended = isApiError(e) && e.code === 'ADMIN_SESSION_EXPIRED';
          const endsAt = this.state.sessionEndsAt ?? 0;
          this.end(ended ? (this.now() >= endsAt ? 'expired' : 'idle') : 'revoked');
        }
        throw e;
      })
      .finally(() => {
        this.refreshPromise = null;
      });
    return this.refreshPromise;
  }

  /** After a reload: the refresh token in sessionStorage brings the session back. */
  async restore(): Promise<void> {
    if (!this.hasRefreshToken()) {
      this.setState({ status: 'anonymous' });
      return;
    }
    this.markActivity();
    try {
      await this.refresh();
    } catch {
      if (this.state.status !== 'anonymous') this.end('revoked');
    }
  }

  async logout(): Promise<void> {
    const refreshToken = this.storage.getItem(REFRESH_KEY);
    if (refreshToken) {
      try {
        await postPublic('/admin/auth/logout', { refreshToken });
      } catch {
        // Logout always ends the local session.
      }
    }
    this.end('logout');
  }

  end(reason: EndReason): void {
    this.accessToken = null;
    this.accessExpiresAt = 0;
    this.storage.removeItem(REFRESH_KEY);
    this.storage.removeItem(ENDS_KEY);
    if (this.state.status === 'anonymous' && this.state.endReason) return;
    this.setState({ status: 'anonymous', claims: null, sessionEndsAt: null, endReason: reason });
  }

  /** The admin request answered with a code that ends the session. */
  isSessionEndCode(code: string): boolean {
    return SESSION_END_CODES.includes(code);
  }
}

export const session = new SessionManager(window.sessionStorage, env.idleTimeoutMs);

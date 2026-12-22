/** Inputs of the FR-AD-01 client-side session policy. All times are epoch milliseconds. */
export interface SessionTimes {
  now: number;
  lastActivityAt: number;
  lastRefreshAt: number;
  accessExpiresAt: number;
  /** End of the 8-hour session (refreshTokenExpiresAt). */
  sessionEndsAt: number;
  idleTimeoutMs: number;
}

export type SessionDecision = 'none' | 'refresh' | 'end-idle' | 'end-expired';

/** Refresh when the access token has less than this left. */
export const REFRESH_MARGIN_MS = 60_000;
/** Warn this long before the session ends (idle or 8 h). */
export const WARNING_MS = 120_000;

/**
 * The server refuses a refresh after 30 min without one and 8 h after sign-in. The client mirrors
 * that: it refreshes only when the token is about to expire *and* the user did something since the
 * last refresh, so an idle console really times out.
 */
export function decideSession(t: SessionTimes): SessionDecision {
  if (t.now >= t.sessionEndsAt) return 'end-expired';
  if (t.now - t.lastActivityAt >= t.idleTimeoutMs) return 'end-idle';
  const expiringSoon = t.accessExpiresAt - t.now < REFRESH_MARGIN_MS;
  const activeSinceRefresh = t.lastActivityAt > t.lastRefreshAt;
  if (expiringSoon && activeSinceRefresh) return 'refresh';
  return 'none';
}

/** Milliseconds until the next forced end (idle or 8 h), for the warning banner. */
export function msUntilEnd(t: SessionTimes): { ms: number; kind: 'idle' | 'expired' } {
  const idleLeft = t.lastActivityAt + t.idleTimeoutMs - t.now;
  const sessionLeft = t.sessionEndsAt - t.now;
  return idleLeft < sessionLeft
    ? { ms: Math.max(0, idleLeft), kind: 'idle' }
    : { ms: Math.max(0, sessionLeft), kind: 'expired' };
}

import { describe, expect, it } from 'vitest';
import { decideSession, msUntilEnd, type SessionTimes } from '@/auth/sessionPolicy';

const MIN = 60_000;
const base: SessionTimes = {
  now: 100 * MIN,
  lastActivityAt: 100 * MIN,
  lastRefreshAt: 90 * MIN,
  accessExpiresAt: 105 * MIN,
  sessionEndsAt: 500 * MIN,
  idleTimeoutMs: 30 * MIN,
};

describe('decideSession (FR-AD-01)', () => {
  it('does nothing while the token is fresh', () => {
    expect(decideSession(base)).toBe('none');
  });

  it('refreshes when the token is about to expire and the user was active since the last refresh', () => {
    expect(decideSession({ ...base, accessExpiresAt: base.now + 30_000 })).toBe('refresh');
  });

  it('does not refresh without activity since the last refresh', () => {
    expect(
      decideSession({
        ...base,
        accessExpiresAt: base.now + 30_000,
        lastActivityAt: 80 * MIN,
        lastRefreshAt: 90 * MIN,
      }),
    ).toBe('none');
  });

  it('keeps the session at 29:59 idle and ends it at 30:00', () => {
    expect(decideSession({ ...base, lastActivityAt: base.now - (30 * MIN - 1000) })).toBe('none');
    expect(decideSession({ ...base, lastActivityAt: base.now - 30 * MIN })).toBe('end-idle');
  });

  it('ends the session at the 8-hour limit even when busy', () => {
    expect(decideSession({ ...base, sessionEndsAt: base.now })).toBe('end-expired');
  });

  it('reports the nearest end for the warning banner', () => {
    expect(msUntilEnd({ ...base, lastActivityAt: base.now - 29 * MIN })).toEqual({
      ms: MIN,
      kind: 'idle',
    });
    expect(msUntilEnd({ ...base, sessionEndsAt: base.now + 30_000 })).toEqual({
      ms: 30_000,
      kind: 'expired',
    });
  });
});

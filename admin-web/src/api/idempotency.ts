import { useCallback, useRef } from 'react';

export function newIdempotencyKey(): string {
  return crypto.randomUUID();
}

/**
 * One Idempotency-Key per user action (W08): created when the dialog opens, reused on every retry
 * or double click, dropped once the action succeeded.
 */
export function useIdempotencyKey() {
  const keyRef = useRef<string | null>(null);
  const current = useCallback(() => {
    if (!keyRef.current) keyRef.current = newIdempotencyKey();
    return keyRef.current;
  }, []);
  const reset = useCallback(() => {
    keyRef.current = null;
  }, []);
  return { current, reset };
}

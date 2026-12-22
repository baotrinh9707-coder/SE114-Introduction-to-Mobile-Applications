/** Field error of a 400 VALIDATION_FAILED answer. */
export interface FieldError {
  field: string;
  message: string;
}

/** An RFC 9457 problem answer (or a network failure) turned into one typed error. */
export class ApiError extends Error {
  readonly status: number;
  readonly code: string;
  readonly detail: string | undefined;
  readonly fieldErrors: FieldError[];
  readonly violations: string[];
  readonly retryAfterSeconds: number | undefined;
  readonly requestId: string | undefined;
  /** Every extra top-level member of the problem body (enrollmentToken, currentVersion…). */
  readonly body: Record<string, unknown>;

  constructor(init: {
    status: number;
    code: string;
    detail?: string;
    fieldErrors?: FieldError[];
    violations?: string[];
    retryAfterSeconds?: number;
    requestId?: string;
    body?: Record<string, unknown>;
  }) {
    super(`${init.status} ${init.code}${init.detail ? `: ${init.detail}` : ''}`);
    this.name = 'ApiError';
    this.status = init.status;
    this.code = init.code;
    this.detail = init.detail;
    this.fieldErrors = init.fieldErrors ?? [];
    this.violations = init.violations ?? [];
    this.retryAfterSeconds = init.retryAfterSeconds;
    this.requestId = init.requestId;
    this.body = init.body ?? {};
  }
}

export function isApiError(e: unknown): e is ApiError {
  return e instanceof ApiError;
}

export function hasCode(e: unknown, ...codes: string[]): e is ApiError {
  return isApiError(e) && codes.includes(e.code);
}

const DEFAULT_CODE_BY_STATUS: Record<number, string> = {
  400: 'VALIDATION_FAILED',
  401: 'UNAUTHENTICATED',
  403: 'ACCESS_DENIED',
  404: 'NOT_FOUND',
  409: 'CONFLICT',
  429: 'RATE_LIMITED',
};

function parseRetryAfter(value: string | null): number | undefined {
  if (!value) return undefined;
  const seconds = Number(value);
  if (Number.isFinite(seconds)) return Math.max(0, Math.ceil(seconds));
  const date = Date.parse(value);
  if (Number.isNaN(date)) return undefined;
  return Math.max(0, Math.ceil((date - Date.now()) / 1000));
}

function asStringArray(value: unknown): string[] {
  if (!Array.isArray(value)) return [];
  return value
    .map((v) =>
      typeof v === 'string'
        ? v
        : typeof v === 'object' && v && 'message' in v
          ? String((v as { message: unknown }).message)
          : null,
    )
    .filter((v): v is string => v != null);
}

/** Builds an ApiError from a non-2xx response. Never reads the body twice. */
export async function problemFromResponse(response: Response): Promise<ApiError> {
  let body: Record<string, unknown> = {};
  try {
    const text = await response.text();
    if (text) {
      const parsed: unknown = JSON.parse(text);
      if (parsed && typeof parsed === 'object') body = parsed as Record<string, unknown>;
    }
  } catch {
    // Not JSON (proxy error page…): keep the status only.
  }
  const fieldErrors: FieldError[] = Array.isArray(body.errors)
    ? (body.errors as unknown[])
        .filter((e): e is Record<string, unknown> => !!e && typeof e === 'object')
        .map((e) => ({ field: String(e.field ?? ''), message: String(e.message ?? '') }))
    : [];
  const status = response.status;
  return new ApiError({
    status,
    code:
      typeof body.code === 'string'
        ? body.code
        : (DEFAULT_CODE_BY_STATUS[status] ?? (status >= 500 ? 'SERVER_ERROR' : 'HTTP_ERROR')),
    detail: typeof body.detail === 'string' ? body.detail : undefined,
    fieldErrors,
    violations: asStringArray(body.violations),
    retryAfterSeconds: parseRetryAfter(response.headers.get('Retry-After')),
    requestId: response.headers.get('X-Request-Id') ?? undefined,
    body,
  });
}

export function networkError(cause: unknown): ApiError {
  return new ApiError({
    status: 0,
    code: 'NETWORK_ERROR',
    detail: cause instanceof Error ? cause.message : undefined,
  });
}

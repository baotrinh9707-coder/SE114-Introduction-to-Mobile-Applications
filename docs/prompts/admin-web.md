# Prompt: design and build the Nearby Admin Console (web)

Read [`README.md`](README.md) first for the context to attach and the workflow. Copy everything below the line into your AI coding tool, together with [`docs/api/admin-api.md`](../api/admin-api.md) (flows FA-W01, FA-W02, FA-W15, FA-W16, FA-W08), flows FW3, FW5, FW6, FW7 of [`docs/api/moderation-api.md`](../api/moderation-api.md), the design plan [`docs/plans/admin-web-ui-plan.md`](../plans/admin-web-ui-plan.md), flow F14 of [`docs/api/identity-api.md`](../api/identity-api.md#f14-find-a-user-and-act-uc-ad-0407-w05--w06), flow FP10 of [`docs/api/payment-api.md`](../api/payment-api.md) and [`docs/api/openapi.yml`](../api/openapi.yml). It describes only the screens the backend serves today; do not invent other screens or endpoints.

---

## Role and goal

You are a senior frontend engineer and product designer. Design and build **Nearby Admin Console**, the internal web app the staff of *Nearby* (a hyperlocal second-hand marketplace for Vietnam) use to sign in with a password and an authenticator code (W01), read the dashboard (W02), clear the report queue (W03), find users and open User 360 (W05), sanction and review appeals (W06), decide disputes with Finance approval (W07), run payments, refunds and payouts (W08), read the audit log (W15) and manage staff accounts and roles (W16). The backend is a Spring Boot REST API that already exists; your job is the web client only.

Deliver a working, tested app, not a mock-up. The UI language is **Vietnamese**; code, identifiers and comments are English.

## Tech stack (fixed)

- React 18, TypeScript (strict), Vite.
- React Router v6 (data routers), TanStack Query v5 for server state.
- shadcn/ui on Tailwind CSS, `lucide-react` icons, `qrcode.react` for the enrollment QR code, `recharts` for the W02 charts.
- React Hook Form + Zod for forms.
- `date-fns` with the `vi` locale; show times in `Asia/Ho_Chi_Minh`.
- Vitest + React Testing Library + MSW for tests; ESLint + Prettier.
- No other UI kit and no global state library: auth state lives in a React context, server state in TanStack Query.

## Backend facts you must respect

The flow tables in the attached contracts are the source of truth for call order and error handling; each row is an acceptance test. Types come from `openapi.yml`.

- Base URL from `VITE_API_BASE_URL` (for example `http://localhost:8080`); every path below is under `/api/v1`.
- **CORS**: the backend allows the origins in `CORS_ALLOWED_ORIGINS` (default `http://localhost:5173`). No cookies (`credentials: 'omit'`); tokens go in the `Authorization` header. `Retry-After` is exposed. In production serve the console from the API's domain or ask for its origin to be added.
- JSON everywhere, timestamps ISO-8601 UTC. Every admin response has an `X-Request-Id` header: show it in error toasts ("Mã tra cứu: …") so support can find the audit row.
- Errors are RFC 9457 problem details with a stable `code`; validation errors add `errors: [{ field, message }]`; `429` carries `Retry-After` in seconds. Always branch on `code`, never on `detail`.

### Sign-in and session (W01, flow FA-W01)

| Call | Details |
|---|---|
| `POST /admin/auth/login` | `{ identifier: <email>, password, totpCode? }` → `200 { tokenType, accessToken, accessTokenExpiresAt, refreshToken, refreshTokenExpiresAt }`, or `403 TOTP_ENROLLMENT_REQUIRED { enrollmentToken, expiresAt }`, or `403 PASSWORD_CHANGE_REQUIRED { passwordChangeToken, expiresAt }` |
| `POST /admin/auth/totp/enrollment` | `{ enrollmentToken }` → `{ secret, otpauthUri, expiresAt }` |
| `POST /admin/auth/totp/enrollment/confirm` | `{ enrollmentToken, code }` → tokens, or `403 PASSWORD_CHANGE_REQUIRED` |
| `POST /admin/auth/password` | `{ passwordChangeToken, newPassword }` → tokens |
| `POST /admin/auth/refresh` | `{ refreshToken }` → a new pair (always store the new refresh token) |
| `POST /admin/auth/logout` | `{ refreshToken }` → `204` |

- Never use `/auth/login` (the Android sign-in): its tokens have no admin rights and get `403 ACCESS_DENIED` on admin calls.
- The access token is a JWT (15 minutes, never past the session end). Decode the payload (no verification client-side) for `sub`, `adminRoles` (array of `MODERATOR`, `FINANCE`, `SUPPORT`, `SUPER_ADMIN`), `client` (`ADMIN_WEB`) and `mfa` (`true`).
- Keep the access token **in memory only** and the refresh token in `sessionStorage`. Never put a token or the TOTP secret in a URL, a log or `localStorage`; drop the enrollment secret from memory once it is confirmed.
- **Session policy (FR-AD-01)**: the server refuses the refresh 8 hours after sign-in and after 30 minutes without a refresh (`401 ADMIN_SESSION_EXPIRED`). Refresh only on activity: track mouse and keyboard, and refresh when the access token has less than 60 s left **and** there was activity since the last refresh. After 30 minutes idle show "Phiên đã hết hạn do không hoạt động" and go to `/login`. Show a countdown banner 2 minutes before `refreshTokenExpiresAt` (the 8-hour end).
- One refresh in flight at a time; queue other requests behind it (rotation reuse ends the session with `401 REFRESH_TOKEN_REUSED`). On `401 UNAUTHENTICATED` refresh once and retry; on `403 ADMIN_SESSION_REQUIRED` go to `/login`.

Sign-in errors:

| Status | Code | Show |
|---|---|---|
| 401 | `INVALID_CREDENTIALS` | "Email, mật khẩu hoặc mã xác thực không đúng" (clear the code field) |
| 429 | `LOGIN_LOCKED` | "Đăng nhập sai quá nhiều lần. Thử lại sau N phút" (N from `Retry-After`) |
| 403 | `ACCOUNT_BANNED` | "Tài khoản quản trị đã bị vô hiệu hoá" |
| 403 | `ACCESS_DENIED` | "Tài khoản không có vai trò quản trị" |
| 401 | `ADMIN_STEP_TOKEN_INVALID` | "Bước đăng nhập đã hết hạn", back to step 1 |
| 400 | `WEAK_PASSWORD`, `PASSWORD_REUSED` | Under the password field (`violations` list) |
| 503 | `TOTP_UNAVAILABLE` | "Hệ thống quản trị chưa được cấu hình, liên hệ bộ phận kỹ thuật" |

### Permissions (FR-AD-02, `tab:perm-admin`)

Build the menu and the route guards from `adminRoles` with this matrix (the server checks every call anyway and answers `403 ACCESS_DENIED`):

| Screen | MODERATOR | FINANCE | SUPPORT | SUPER_ADMIN |
|---|---|---|---|---|
| W02 Bảng điều khiển | read | read | read | full |
| W03 Báo cáo, W05 Người dùng, W06 Xử phạt và kháng nghị | ✓ | | | ✓ |
| W07 Tranh chấp | decide | read + approve money | | ✓ |
| W08 Thanh toán, hoàn tiền, chi trả | | ✓ | | ✓ |
| W15 Audit log, W16 Tài khoản quản trị | | | | ✓ |

Several roles give the union. A route the roles do not allow shows a 403 page, never the screen.

### Endpoints per screen

| Screen | Calls (details in the attached contracts) |
|---|---|
| W02 | `GET /admin/statistics?from=&to=&granularity=DAY\|WEEK\|MONTH` |
| W05 | `GET /admin/users?query=&status=&cursor=&limit=`, `GET /admin/users/{id}` |
| W03 | `GET /admin/reports`, `GET /admin/reports/{id}`, `POST /admin/reports/{id}/claim\|reassign\|decision`, `POST /admin/reports/bulk-decision` ([moderation-api.md](../api/moderation-api.md) FW3) |
| W05 360 | `GET /admin/users/{id}/360` (FW5) |
| W06 | `POST /admin/sanctions`, `GET /admin/sanctions`, `POST /admin/sanctions/{id}/lift`, `GET /admin/appeals`, `GET /admin/appeals/{id}`, `POST /admin/appeals/{id}/claim\|decision` (FW6) |
| W07 | `GET /admin/disputes`, `GET /admin/disputes/{id}`, `GET .../transcript`, `POST .../claim\|evidence\|resolution`, Finance `POST .../approve\|reject-proposal` (FW7) |
| W08 | `GET /admin/payments?status=`, `GET /admin/refunds?status=REFUND_FAILED`, `POST /admin/refunds/{id}/retry`, `POST /admin/payouts/batches`, `GET /admin/payouts/batches/{ref}`, `GET /admin/payouts/batches/{ref}/csv`, `POST /admin/payouts/batches/{ref}/mark-paid`, `POST /admin/payouts/{id}/mark-failed {reason}`; every POST needs an `Idempotency-Key` header (a UUID created once per action, reused on retry) |
| W15 | `GET /admin/audit-log?actorId=&action=&targetType=&targetId=&from=&to=&cursor=&limit=` |
| W16 | `GET /admin/staff`, `POST /admin/staff`, `PUT /admin/staff/{id}/roles`, `POST /admin/staff/{id}/disable {reason}`, `POST /admin/staff/{id}/reset-totp {reason?}` |

## Screens (SRS screen codes)

### W01 - Đăng nhập quản trị (`/login`)

A stepper in one centered card:

1. Email, password and the 6-digit code (one input with `inputMode="numeric"` and `autocomplete="one-time-code"`, auto-submit on the sixth digit). On `TOTP_ENROLLMENT_REQUIRED` go to step 2; on `PASSWORD_CHANGE_REQUIRED` go to step 4.
2. "Thiết lập ứng dụng xác thực": call the enrollment, show `otpauthUri` as a QR code and `secret` in groups of 4 with a copy button, a short how-to (Google Authenticator, Microsoft Authenticator, 2FAS) and the expiry time of the step.
3. Type the first code → confirm. "Mã chưa đúng" on `401 INVALID_CREDENTIALS`.
4. "Đặt mật khẩu mới": the new password twice, with the rules (≥ 8 characters, letters and digits) shown live.

Then redirect to the requested route (default W02). Tell the user that a code works once and that the phone clock must be set automatically.

### Shell

- Sidebar with the allowed items only, collapsible to icons at `lg` and down, a drawer on mobile.
- Top bar: the email typed at sign-in, role chips from `adminRoles`, a light/dark toggle and "Đăng xuất".

### W02 - Bảng điều khiển (`/`)

- Range picker (presets 7 ngày, 30 ngày, tháng này; at most 366 days) and a DAY / WEEK / MONTH toggle, both in the URL.
- KPI tiles: người dùng hoạt động (the last bucket for DAY), người dùng mới, tin đăng mới, GMV (sum of `gmvByPaymentMethod`, formatted `1.234.567 ₫`), tỉ lệ xác minh khu vực (`verificationSuccessRate` as %), báo cáo.
- Charts: active users (line), new users and new listings (bars), transactions by status (stacked bars), GMV by payment method (stacked bars).
- A key missing from a map means 0. `reports` counts the reports created in the range.

### W05 - Tìm người dùng (`/users`) and User 360 (`/users/:userId`)

Follow flow F14 of identity-api: debounced search (phone, email, name) and status filter in the URL; table with name, phone (`+84 912 345 678`), email, status badge (colour **and** text), created time; "Tải thêm" with `nextCursor` (no page numbers). The detail page shows the account fields and the W06 action area. Badges: `ACTIVE` Hoạt động (green), `SUSPENDED` Tạm khoá đến <date> (amber), `BANNED` Bị cấm (red), `PENDING_DELETION` Chờ xoá (slate), `DELETED` Đã xoá (grey).

### W03, W06, W07 and User 360

Built by the moderation module (2026-12-06). The full screen design, routes, components and API integration are in [`../plans/admin-web-ui-plan.md`](../plans/admin-web-ui-plan.md); the endpoints and errors in [`../api/moderation-api.md`](../api/moderation-api.md) flows FW3, FW5, FW6 and FW7. The old `/admin/users/{id}/lock|suspend|unlock` endpoints are removed.

### W08 - Thanh toán, hoàn tiền, chi trả (`/finance`)

Three tabs: "Thanh toán" (payments with a status filter), "Hoàn tiền lỗi" (the `REFUND_FAILED` list with "Thử lại" per row), "Chi trả" ("Tạo lô chi trả" → batch view with masked accounts `•••• 6789` and the total, "Tải CSV", "Đánh dấu đã chuyển", and "Báo lỗi" with a reason per line). A double click must not create two batches: create the `Idempotency-Key` when the dialog opens and reuse it. `409 PAYMENT_STATUS_CONFLICT`: reload the row. Never show or log a full account number.

### W15 - Audit log (`/audit`)

Filters (actor id, action, target type + id, from/to with time), newest first, "Tải thêm". Columns: time, actor (id and `actorRoles`; empty = "Hệ thống"), action, target, reason, IP. A row expands to a before/after diff of the JSON fields with the user agent and request id. Read only: nothing can be edited or deleted.

### W16 - Tài khoản quản trị (`/staff`)

- Table: email, name, role chips, status, "Đã bật xác thực" (`totpEnrolled`), "Phải đổi mật khẩu" (`passwordChangeRequired`), created.
- "Thêm tài khoản": email, name, temporary password (with a generator), role checkboxes (at least one). After `201` show "Gửi mật khẩu tạm cho đồng nghiệp qua kênh an toàn; lần đăng nhập đầu sẽ yêu cầu thiết lập xác thực và đổi mật khẩu".
- Row actions: "Sửa vai trò", "Đặt lại xác thực" (optional reason), "Vô hiệu hoá" (required reason, destructive). Explain that the colleague is signed out at once.
- Errors: `409 LAST_SUPER_ADMIN` ("Phải còn ít nhất một Super Admin đang hoạt động"), `409 EMAIL_UNAVAILABLE`, `409 STAFF_STATUS_CONFLICT`, `404 STAFF_NOT_FOUND`, `400 WEAK_PASSWORD`.
- Changing **your own** roles signs you out: warn before saving.

## Design direction

- Calm, dense, data-first internal tool. Neutral palette with one accent colour. 14 px base text, 8 px spacing grid, tables with comfortable 44 px rows.
- Light and dark themes through shadcn CSS variables. Respect `prefers-color-scheme`, and let the admin override it (store only that choice in `localStorage`).
- Responsive from 360 px wide: below `md` tables become stacked cards.
- Accessibility, WCAG 2.2 AA: every control reachable by keyboard with a visible focus ring; dialogs trap focus and return it; status by text, not colour alone; form errors linked with `aria-describedby`; toasts announced politely.
- All copy in Vietnamese with proper diacritics, in one `src/i18n/vi.ts` module.

## Project structure

```
src/
  api/            http client (fetch wrapper, problem-detail parsing, single-flight refresh, Idempotency-Key helper);
                  schema.ts generated with `npx openapi-typescript docs/api/openapi.yml -o src/api/schema.ts` (never edit by hand)
  auth/           AuthProvider, sign-in steps (W01), idle tracker, permission matrix and route guards, JWT payload decoding
  features/       dashboard (W02), users (W05/W06), finance (W08), audit (W15), staff (W16)
  components/     shared UI (layout shell, empty/error states, data table, JSON diff)
  i18n/vi.ts
  lib/            formatting helpers (phone, VND, dates)
  test/           MSW handlers and fixtures
```

`ApiError` carries `status`, `code`, `detail`, `fieldErrors`, `retryAfterSeconds` and `requestId`. Every request goes through one client that adds the bearer token, parses problem details and runs the single-flight refresh.

Environment: `.env.example` with `VITE_API_BASE_URL=http://localhost:8080`. Run the dev server on port 5173 (`strictPort: true`) so it matches the backend's allowed origin.

## Tests (required)

- Unit tests:
  - JWT payload parsing and the permission matrix (table-driven: each role × each screen).
  - Idle tracker: refresh only after activity; 30 minutes without activity ends the session.
  - Mapping each error `code` to its message; phone and VND formatting.
  - W06 action availability per status.
- Component and integration tests with MSW:
  1. First sign-in: `TOTP_ENROLLMENT_REQUIRED` → QR shown → confirm → `PASSWORD_CHANGE_REQUIRED` → new password → W02.
  2. Wrong code `401`, `LOGIN_LOCKED` with `Retry-After`, `ACCOUNT_BANNED`.
  3. Three parallel requests with an expired access token trigger exactly one refresh; `ADMIN_SESSION_EXPIRED` leads to `/login` with the idle message.
  4. A FINANCE user sees W02 and W08 only; a direct visit to `/staff` shows the 403 page.
  5. W16: create staff, change roles, `409 LAST_SUPER_ADMIN`.
  6. W15: filters go to the query string, "Tải thêm" sends the cursor, the before/after diff renders.
  7. W08: two clicks in the same dialog send the same `Idempotency-Key`.
  8. W02: missing map keys render as 0; a 400-day range is blocked client-side and `INVALID_STATISTICS_RANGE` is shown if the server refuses.
- `npm run lint`, `npm run test` and `npm run build` must all pass.

## Acceptance criteria

- The bootstrap admin (`ADMIN_EMAIL` / `ADMIN_PASSWORD` of the backend, with `ADMIN_TOTP_AES_KEY` set) completes the first sign-in end to end with a phone authenticator, then creates a MODERATOR, a FINANCE and a SUPPORT account, and each of them sees exactly the screens of the matrix.
- Leaving the console untouched for 31 minutes ends the session; the 8-hour limit ends it even when busy.
- Every W06, W08 and W16 action appears in W15 with the right actor, action and request id.
- No token, TOTP secret or full account number ever appears in a URL, the console log or `localStorage`.
- Keyboard-only use works end to end, and both themes pass AA contrast.
- The README explains setup (including the TOTP key of the backend), the CORS origin, deployment and how to run the tests.

## Not in this prompt yet

W03 (reports), the appeals part of W06, W07 (disputes) and the full User 360 come with the moderation module: add them when `docs/api/moderation-api.md` exists, with the permissions `REPORTS_MANAGE`, `SANCTIONS_MANAGE`, `DISPUTES_DECIDE` and `DISPUTES_APPROVE_MONEY` (FINANCE). W04 and W09–W14 are R2. Do not add placeholder pages for them.

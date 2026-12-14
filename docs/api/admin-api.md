# Admin Console API contract

This is the contract of the R1 Admin Console backend (SRS "Admin Console và nền tảng": FR-AD-01, FR-AD-02, FR-AD-03, FR-AD-04 and the permission side of FR-AD-09; UC-AD-01, UC-AD-15, UC-AD-16, UC-AD-17; screens W01, W02, W08, W15, W16; NFR-30). The features live in the `identity` module (plan D3) with the permission matrix in `shared.security`. Plan, decisions D1–D18 and readings R1–R17: [`../plans/moderation-admin-plan.md`](../plans/moderation-admin-plan.md) section 9 and 13. Setup of the TOTP key and the manual test: [`../setup-local.md`](../setup-local.md) section 11. Postman: [`../postman/nearby-admin.postman_collection.json`](../postman/nearby-admin.postman_collection.json).

## Breaking changes

| Date | Change | What the client must do |
|---|---|---|
| 2026-12-09 | Additive (BG-1): W15 audit rows carry `actorName`, the acting account's display name; null for SYSTEM (`actorId = null`) and for an unknown account | Show the name in the "Người" column, the id on hover |
| 2026-12-07 | Additive: `GET /api/v1/admin/staff/assignees` (MODERATOR or SUPER_ADMIN) lists the active staff a report or dispute can be reassigned to, `[{id, displayName}]` sorted by name (UI-G2) | W03 / W07 reassign dialog: pick from this list |
| 2026-12-02 | Every `/api/v1/admin/**` endpoint outside `/api/v1/admin/auth/**` needs an **admin-web session**: a token from `POST /admin/auth/login` (claims `client = ADMIN_WEB`, `mfa = true`). An ADMIN token from `POST /auth/login` issued before this change gets `403 ADMIN_SESSION_REQUIRED`; tokens from `POST /auth/login` issued now carry only role `USER` and get `403 ACCESS_DENIED` (plan D16) | Sign in on W01 through `/admin/auth/login` with the TOTP code |
| 2026-12-02 | Permissions per screen group (`tab:perm-admin`): `/admin/payments`, `/admin/refunds/**`, `/admin/payouts/**` need FINANCE or SUPER_ADMIN (register PM-W2); `GET /admin/users`, `GET /admin/users/{id}` need MODERATOR or SUPER_ADMIN; `POST /admin/users/{id}/lock|suspend|unlock` need MODERATOR or SUPER_ADMIN. Every existing ADMIN account became SUPER_ADMIN (V21) | Show the menu from the `adminRoles` claim; hide what the roles do not allow; a `403 ACCESS_DENIED` means "no permission" |
| 2026-12-02 | Existing ADMIN accounts must enrol TOTP and choose a new password at their next sign-in (V21 sets `password_change_required`) | Follow flow FA-W01 |
| 2026-12-02 | The admin refresh token lives until the session ends (8 h after sign-in), not 30 days; `POST /auth/refresh` refuses admin-web refresh tokens (`401 INVALID_REFRESH_TOKEN`) and `/admin/auth/refresh` refuses Android ones | Refresh admin sessions only through `/admin/auth/refresh` |

## Scope

| Implemented (R1) | FR / UC |
|---|---|
| Sign-in with password and TOTP (RFC 6238, 6 digits, 30 s, ±1 step), forced TOTP enrollment, forced password change for accounts created by someone else, lockout 5 failures / 15 min (FR-ID-03), 8 h session with 30 min idle timeout | FR-AD-01, UC-AD-01, W01 |
| Roles MODERATOR, FINANCE, SUPPORT, SUPER_ADMIN in `user_roles`; permission matrix as code; staff accounts, role changes, disable, TOTP reset; the last active SUPER_ADMIN is kept | FR-AD-02, UC-AD-17, W16 |
| Append-only audit log (DB trigger), one row per admin command in the same transaction, 12 months, search by actor, action, target and time | FR-AD-03, UC-AD-16, W15 |
| Dashboard: DAU, new users, new listings, transactions by status, GMV by payment method, area verification success rate, reports; per day, week or month | FR-AD-04, UC-AD-15, W02 |
| Finance endpoints of the Payment module under the FINANCE permission, audited | FR-AD-09, W08 (see [payment-api.md](payment-api.md) FP10) |
| Optional IP allowlist of the admin API (`ADMIN_ALLOWED_CIDRS`) | NFR-30, D18 |

| Not implemented | Why |
|---|---|
| W03 reports, W05 User 360, W06 sanctions/appeals, W07 disputes | Built in the moderation module (2026-12-06): [moderation-api.md](moderation-api.md). The reports count on W02 comes from it (AD-W1 closed) |
| Stricter admin rate limits | NFR-30 "TBD tại Gate 4" (register AD-W2); only the login lockout applies |
| W04, W09–W14 | R2 |
| Base path `/api/admin/v1` of ADR-17 | Kept `/api/v1/admin` (plan D11) |

## Conventions

As [`identity-api.md`](identity-api.md): JSON, `Authorization: Bearer <accessToken>`, RFC 9457 problem bodies with a stable `code`, cursor pages `{items, nextCursor, hasMore}`, times ISO-8601 UTC. Every admin response carries `X-Request-Id` (yours when you send a valid one, else generated); it is stored in the audit row of the command.

The admin access token is a JWT with `roles: ["ADMIN"]`, `adminRoles` (for example `["FINANCE","MODERATOR"]`), `client: "ADMIN_WEB"`, `mfa: true` and `sid` (the session). It lives 15 minutes and never past the session end. Keep it in memory; keep the refresh token in `sessionStorage`.

| Code | HTTP | When | UI action |
|---|---|---|---|
| `INVALID_CREDENTIALS` | 401 | Unknown account, not an admin, wrong password, wrong / malformed / already used TOTP code (identical answers) | "Email, mật khẩu hoặc mã xác thực không đúng" |
| `LOGIN_LOCKED` | 429 | 5 failures for the account (or 20 from the IP) within 15 minutes; `Retry-After` | Show the wait time |
| `TOTP_ENROLLMENT_REQUIRED` | 403 | The account has no authenticator; body has `enrollmentToken`, `expiresAt` (10 min) | Go to the enrollment step |
| `PASSWORD_CHANGE_REQUIRED` | 403 | The account must choose its own password; body has `passwordChangeToken`, `expiresAt` | Go to the password step |
| `ADMIN_STEP_TOKEN_INVALID` | 401 | Step token unknown, used, expired or cancelled (5 wrong enrollment codes) | Back to sign-in |
| `TOTP_UNAVAILABLE` | 503 | The server has no `ADMIN_TOTP_AES_KEY` | "Hệ thống quản trị chưa được cấu hình" |
| `ADMIN_SESSION_EXPIRED` | 401 | Refresh after 30 min without activity, or 8 h after sign-in | Back to sign-in, "Phiên đã hết hạn" |
| `INVALID_REFRESH_TOKEN`, `REFRESH_TOKEN_REUSED` | 401 | Unknown refresh token; a rotated one reused (the session is revoked) | Back to sign-in |
| `ADMIN_SESSION_REQUIRED` | 403 | An ADMIN token that is not an admin-web session with TOTP | Back to sign-in |
| `ACCESS_DENIED` | 403 | The roles do not allow the endpoint (FR-AD-02; logged on the server), or the IP is not allowed | "Bạn không có quyền" |
| `UNAUTHENTICATED` | 401 | No or an invalid/ended access token | Refresh once, else sign-in |
| `ACCOUNT_BANNED` | 403 | The staff account was disabled | "Tài khoản đã bị vô hiệu hoá" |
| `LAST_SUPER_ADMIN` | 409 | Removing SUPER_ADMIN from, or disabling, the last active SUPER_ADMIN | Explain, keep the form |
| `STAFF_NOT_FOUND` | 404 | Unknown admin account | Reload the list |
| `STAFF_STATUS_CONFLICT` | 409 | Disable an account that is not ACTIVE | Reload |
| `EMAIL_UNAVAILABLE` | 409 | Another account uses the email | Error under the field |
| `WEAK_PASSWORD`, `PASSWORD_REUSED` | 400 | New password breaks the rules (`violations`) / equals the old one | Error under the field |
| `INVALID_STATISTICS_RANGE` | 400 | `from` after `to`, or more than 366 days | Error on the range picker |
| `INVALID_CURSOR`, `VALIDATION_FAILED` | 400 | Bad cursor; bad body or parameter (`errors[]`) | Reload / field errors |

## Endpoints

| # | Method and path | Permission | Success | FR / screen |
|---|---|---|---|---|
| 1 | `POST /api/v1/admin/auth/login` | public (allowlist) | 200 tokens or 403 step | FR-AD-01, W01 |
| 2 | `POST /api/v1/admin/auth/totp/enrollment` | public | 200 secret | FR-AD-01, W01 |
| 3 | `POST /api/v1/admin/auth/totp/enrollment/confirm` | public | 200 tokens or 403 step | FR-AD-01, W01 |
| 4 | `POST /api/v1/admin/auth/password` | public | 200 tokens | D15, W01 |
| 5 | `POST /api/v1/admin/auth/refresh` | public | 200 tokens | FR-AD-01 |
| 6 | `POST /api/v1/admin/auth/logout` | public | 204 | FR-AD-01 |
| 7 | `GET /api/v1/admin/staff` | STAFF_MANAGE | 200 list | FR-AD-02, W16 |
| 8 | `POST /api/v1/admin/staff` | STAFF_MANAGE | 201 | FR-AD-02, W16 |
| 9 | `PUT /api/v1/admin/staff/{staffId}/roles` | STAFF_MANAGE | 200 | FR-AD-02, W16 |
| 10 | `POST /api/v1/admin/staff/{staffId}/disable` | STAFF_MANAGE | 200 | FR-AD-02, W16 |
| 11 | `POST /api/v1/admin/staff/{staffId}/reset-totp` | STAFF_MANAGE | 200 | FR-AD-01, W16 |
| 11a | `GET /api/v1/admin/staff/assignees` | REPORTS_MANAGE or DISPUTES_DECIDE | 200 `[{id, displayName}]`: active MODERATOR / SUPER_ADMIN only, by name | UC-AD-02 A3, W03, W07 (UI-G2) |
| 12 | `GET /api/v1/admin/audit-log` | AUDIT_READ | 200 page | FR-AD-03, W15 |
| 13 | `GET /api/v1/admin/statistics` | STATISTICS_READ | 200 | FR-AD-04, W02 |
| — | `GET /api/v1/admin/users`, `/admin/users/{id}` | USER_360_VIEW | see [identity-api.md](identity-api.md) | W05 |
| — | `/admin/reports/**`, `/admin/sanctions/**`, `/admin/appeals/**`, `/admin/disputes/**`, `/admin/users/{id}/360` | REPORTS_MANAGE, SANCTIONS_MANAGE, DISPUTES_DECIDE, DISPUTES_APPROVE_MONEY, USER_360_VIEW | see [moderation-api.md](moderation-api.md) | W03, W05, W06, W07 |
| — | `/api/v1/admin/payments`, `/refunds/**`, `/payouts/**` | FINANCE_OPERATE | see [payment-api.md](payment-api.md) | W08 |

### Permission matrix (`tab:perm-admin`, R1 groups)

| Permission | Screens | MODERATOR | FINANCE | SUPPORT | SUPER_ADMIN |
|---|---|---|---|---|---|
| `STATISTICS_READ` | W02 | ✓ | ✓ | ✓ | ✓ |
| `REPORTS_MANAGE` | W03 | ✓ | | | ✓ |
| `USER_360_VIEW` | W05 | ✓ | | | ✓ |
| `SANCTIONS_MANAGE` | W06 | ✓ | | | ✓ |
| `DISPUTES_DECIDE` | W07 | ✓ | | | ✓ |
| `DISPUTES_APPROVE_MONEY` | W07 money actions | | ✓ | | ✓ |
| `FINANCE_OPERATE` | W08 | | ✓ | | ✓ |
| `AUDIT_READ` | W15 | | | | ✓ |
| `STAFF_MANAGE` | W16 | | | | ✓ |

The console derives the menu from `adminRoles` with this table; the server checks every call anyway.

## Business flows per screen

### FA-W01. Sign in, first-time enrollment and password change (UC-AD-01, W01)

| Step | Screen / action | API | Success | Errors and UI |
|---|---|---|---|---|
| 1 | W01: email, password, 6-digit code (code field may be empty on the very first sign-in) | `POST /admin/auth/login` `{identifier, password, totpCode}` | `200` tokens → open W02 | `401 INVALID_CREDENTIALS`: one generic message, clear the code. `429 LOGIN_LOCKED`: wait `Retry-After`. `403 TOTP_ENROLLMENT_REQUIRED`: keep `enrollmentToken` in memory, go to step 2. `403 PASSWORD_CHANGE_REQUIRED`: keep `passwordChangeToken`, go to step 4. `403 ACCOUNT_BANNED`: disabled. `503 TOTP_UNAVAILABLE` |
| 2 | "Thiết lập ứng dụng xác thực" | `POST /admin/auth/totp/enrollment` `{enrollmentToken}` | Show `otpauthUri` as a QR code and `secret` as text (grouped by 4) | `401 ADMIN_STEP_TOKEN_INVALID`: back to step 1 |
| 3 | Type the first code of the app | `POST /admin/auth/totp/enrollment/confirm` `{enrollmentToken, code}` | `200` tokens → W02, or `403 PASSWORD_CHANGE_REQUIRED` → step 4 | `401 INVALID_CREDENTIALS`: "Mã chưa đúng" (after 5 the token is cancelled → `401 ADMIN_STEP_TOKEN_INVALID`, back to step 1) |
| 4 | "Đặt mật khẩu mới" (twice, checked client-side) | `POST /admin/auth/password` `{passwordChangeToken, newPassword}` | `200` tokens → W02 | `400 WEAK_PASSWORD` (`violations`), `400 PASSWORD_REUSED`: under the field. `401 ADMIN_STEP_TOKEN_INVALID`: back to step 1 |
| 5 | Any user action while signed in | `POST /admin/auth/refresh` `{refreshToken}` when the access token is about to expire **and** the user is active | `200` new pair (always store the new refresh token) | `401 ADMIN_SESSION_EXPIRED` (30 min idle or 8 h): "Phiên đã hết hạn", sign-in. `401 REFRESH_TOKEN_REUSED`/`INVALID_REFRESH_TOKEN`: sign-in |
| 6 | "Đăng xuất" | `POST /admin/auth/logout` `{refreshToken}` | `204`; drop both tokens | — |

Notes: refresh only on user activity (mouse, keys) so the 30-minute idle timeout works (plan D17); allow one refresh in flight. A code can be used once: after a failed sign-in wait for the next code if the app shows the same one. Allowed clock drift is one 30-second step.

```mermaid
sequenceDiagram
  participant W as W01
  participant A as /admin/auth
  W->>A: login {email, password}
  A-->>W: 403 TOTP_ENROLLMENT_REQUIRED {enrollmentToken}
  W->>A: totp/enrollment {enrollmentToken}
  A-->>W: {secret, otpauthUri}
  Note over W: admin scans the QR code
  W->>A: totp/enrollment/confirm {enrollmentToken, code}
  A-->>W: 403 PASSWORD_CHANGE_REQUIRED {passwordChangeToken}
  W->>A: password {passwordChangeToken, newPassword}
  A-->>W: 200 {accessToken, refreshToken}
```

### FA-W16. Admin accounts and roles (UC-AD-17, W16; SUPER_ADMIN)

| Step | Screen / action | API | Success | Errors and UI |
|---|---|---|---|---|
| 1 | W16 list | `GET /admin/staff` | Rows `{id, email, displayName, roles[], status, totpEnrolled, passwordChangeRequired, createdAt}` | `403 ACCESS_DENIED`: hide W16 |
| 2 | "Thêm tài khoản": email, name, temporary password, roles | `POST /admin/staff` | `201`, add the row; give the temporary password to the colleague out of band | `409 EMAIL_UNAVAILABLE`, `400 WEAK_PASSWORD`, `400 VALIDATION_FAILED` (no role) |
| 3 | Edit roles (checkboxes, at least one) | `PUT /admin/staff/{id}/roles` `{roles}` | Replace the row; that colleague is signed out everywhere | `409 LAST_SUPER_ADMIN`, `404 STAFF_NOT_FOUND` |
| 4 | "Vô hiệu hoá" + reason | `POST /admin/staff/{id}/disable` `{reason}` | Row shows `BANNED`; sessions end | `409 STAFF_STATUS_CONFLICT`, `409 LAST_SUPER_ADMIN` |
| 5 | "Đặt lại xác thực" (+ optional reason) | `POST /admin/staff/{id}/reset-totp` `{reason}` | `totpEnrolled = false`; next sign-in enrols again | `404 STAFF_NOT_FOUND` |

Every command writes one audit row (`STAFF_CREATED`, `STAFF_ROLES_CHANGED`, `STAFF_DISABLED`, `STAFF_TOTP_RESET`).

### FA-W15. Audit log (UC-AD-16, W15; SUPER_ADMIN)

| Step | Screen / action | API | Success | Errors and UI |
|---|---|---|---|---|
| 1 | Filters: actor id, action, target type + id, from / to | `GET /admin/audit-log?actorId=&action=&targetType=&targetId=&from=&to=&limit=20` | Rows newest first `{id, createdAt, actorId, actorName, actorRoles, action, targetType, targetId, before, after, reason, ip, userAgent, requestId}`; `actorId = null` is SYSTEM | `400 VALIDATION_FAILED` (bad UUID/time) |
| 2 | "Tải thêm" | same with `cursor=nextCursor` | Append | `400 INVALID_CURSOR`: restart |

`from` is inclusive, `to` exclusive (ISO-8601 instants). Rows cannot be changed or deleted by anyone; they disappear after 12 months (`audit.retention_months`). Show `before`/`after` as a field diff.

### FA-W02. Dashboard (UC-AD-15, W02; every role)

| Step | Screen / action | API | Success | Errors and UI |
|---|---|---|---|---|
| 1 | Range picker (default last 30 days) and DAY / WEEK / MONTH | `GET /admin/statistics?from=2026-11-01&to=2026-11-30&granularity=DAY` | `{from, to, granularity, buckets[]}`; each bucket `{start, activeUsers, newUsers, newListings, transactionsByStatus{}, gmvByPaymentMethod{}, areaVerificationsByResult{}, verificationSuccessRate, reports}` | `400 INVALID_STATISTICS_RANGE` |

Dates are Vietnam calendar days, both inclusive, at most 366. A week starts on Monday and a month on the 1st, so the first and last bucket may start before `from`; only days inside the range are counted. A key missing from a map is 0; `reports` is 0 until the moderation module is merged. `activeUsers` is distinct end users active in the bucket (DAU for a day); admin accounts are not counted. GMV is the agreed price of transactions COMPLETED in the bucket, in VND.

### FA-W08. Finance (UC-AD-08, W08; FINANCE)

The calls are in [payment-api.md](payment-api.md) flow FP10. With the Admin Console they need the `FINANCE_OPERATE` permission (FINANCE or SUPER_ADMIN) and an admin-web session; every command (`retry`, create batch, mark paid, mark failed) writes one audit row (`REFUND_RETRIED`, `PAYOUT_BATCH_CREATED`, `PAYOUT_MARKED_PAID`, `PAYOUT_MARKED_FAILED`). A replay with the same `Idempotency-Key` returns the stored answer and writes no second row.

## Endpoint details

### `POST /admin/auth/login`

```json
{ "identifier": "admin@example.com", "password": "Secret123", "totpCode": "287082" }
```

| Field | Rules |
|---|---|
| `identifier` | Required, ≤ 254; the email of the admin account (a phone number is accepted if the account has one) |
| `password` | Required, ≤ 200 |
| `totpCode` | Optional; exactly 6 digits when present (`400 VALIDATION_FAILED` otherwise) |

`200`:

```json
{ "tokenType": "Bearer", "accessToken": "eyJ...", "accessTokenExpiresAt": "2026-12-02T03:15:00Z",
  "refreshToken": "q3nV7m...", "refreshTokenExpiresAt": "2026-12-02T11:00:00Z" }
```

`403 TOTP_ENROLLMENT_REQUIRED`:

```json
{ "type": "https://nearby.uit.edu.vn/problems/totp-enrollment-required", "title": "Forbidden", "status": 403,
  "detail": "Add an authenticator app before the first sign-in.", "code": "TOTP_ENROLLMENT_REQUIRED",
  "enrollmentToken": "kq3V...", "expiresAt": "2026-12-02T03:10:00Z" }
```

`refreshTokenExpiresAt` is the end of the 8-hour session.

### `POST /admin/auth/totp/enrollment`

Body `{ "enrollmentToken": "kq3V..." }` → `200 { "secret": "JBSWY3DPEHPK3PXPJBSWY3DPEHPK3PXP", "otpauthUri": "otpauth://totp/Nearby%20Admin:admin%40example.com?secret=...&issuer=Nearby%20Admin&algorithm=SHA1&digits=6&period=30", "expiresAt": "..." }`. Calling it again replaces the secret. The secret is never shown again and is stored encrypted (AES-256-GCM).

### `POST /admin/auth/totp/enrollment/confirm`

Body `{ "enrollmentToken": "kq3V...", "code": "123456" }` → `200` tokens, or `403 PASSWORD_CHANGE_REQUIRED` with `passwordChangeToken`, `expiresAt`.

### `POST /admin/auth/password`

Body `{ "passwordChangeToken": "Zx81...", "newPassword": "NewSecret456" }` → `200` tokens. Password rules as FR-ID-01 (≥ 8 characters, letters and digits, not the email).

### `POST /admin/auth/refresh`, `POST /admin/auth/logout`

Body `{ "refreshToken": "..." }`. Refresh answers `200` tokens (rotated); logout always `204` and ends the access token of that session at once.

### `POST /admin/staff`

```json
{ "email": "moderator@example.com", "displayName": "Moderator One", "temporaryPassword": "TempPass123", "roles": ["MODERATOR"] }
```

`201` with `Location: /api/v1/admin/staff/{id}`:

```json
{ "id": "6f1c...", "email": "moderator@example.com", "displayName": "Moderator One", "roles": ["MODERATOR"],
  "status": "ACTIVE", "totpEnrolled": false, "passwordChangeRequired": true, "createdAt": "2026-12-02T03:00:00Z" }
```

`roles`: a non-empty set of `MODERATOR`, `FINANCE`, `SUPPORT`, `SUPER_ADMIN`. `displayName` 2–30 characters.

### `PUT /admin/staff/{staffId}/roles`, `POST .../disable`, `POST .../reset-totp`

Bodies `{ "roles": ["FINANCE"] }`, `{ "reason": "Left the company" }` (required, ≤ 500), `{ "reason": "Lost phone" }` (optional). All answer `200` with the staff row. Side effects: the account's admin-web sessions end at once (its access tokens stop working); disable also ends its Android sessions.

### `GET /admin/audit-log`

Query: `actorId` (UUID), `action`, `targetType`, `targetId`, `from`, `to` (ISO-8601 instants), `cursor`, `limit` (default 20, max 100). Row example:

```json
{ "id": 1042, "createdAt": "2026-12-02T03:05:11.123Z", "actorId": "0b6e...", "actorName": "Trần Quản Trị",
  "actorRoles": "SUPER_ADMIN",
  "action": "STAFF_ROLES_CHANGED", "targetType": "STAFF", "targetId": "6f1c...",
  "before": { "roles": ["MODERATOR"] }, "after": { "roles": ["FINANCE"] }, "reason": null,
  "ip": "203.0.113.7", "userAgent": "Mozilla/5.0 ...", "requestId": "req-staff-1" }
```

### `GET /admin/statistics`

Query: `from`, `to` (`yyyy-MM-dd`, required), `granularity` (`DAY` default, `WEEK`, `MONTH`). Bucket example:

```json
{ "start": "2026-11-30", "activeUsers": 412, "newUsers": 37, "newListings": 95,
  "transactionsByStatus": { "OFFERED": 20, "ACCEPTED": 8, "COMPLETED": 5, "CANCELLED": 2 },
  "gmvByPaymentMethod": { "CASH": 2350000, "SAFE_PAYMENT": 510000 },
  "areaVerificationsByResult": { "ACCEPTED": 30, "REJECTED": 6 }, "verificationSuccessRate": 0.8333, "reports": 0 }
```

## Audit actions written by this backend

| Action | Target type | Writer |
|---|---|---|
| `USER_LOCKED`, `USER_SUSPENDED`, `USER_UNLOCKED` | `USER` | identity (W06, until Moderation retires these endpoints, D1) |
| `STAFF_CREATED`, `STAFF_ROLES_CHANGED`, `STAFF_DISABLED`, `STAFF_TOTP_RESET` | `STAFF` | identity (W16) |
| `REFUND_RETRIED` | `REFUND` | payment (W08) |
| `PAYOUT_BATCH_CREATED`, `PAYOUT_MARKED_PAID` | `PAYOUT_BATCH` | payment (W08) |
| `PAYOUT_MARKED_FAILED` | `PAYOUT` | payment (W08) |

Other modules write through the facade `identity.AdminAudit.record(AuditRecord)`, which joins the caller's transaction (`Propagation.MANDATORY`): if the row cannot be written the admin command rolls back (FR-AD-03).

## Module API for other modules

- **Facade `identity.AdminAudit`** with the record `identity.AuditRecord` (actor, action ≤ 50, target type ≤ 30, target id ≤ 40, before, after, reason ≤ 500). The writer adds time, actor roles, IP, user agent, request id.
- **SPI `identity.StatisticsSource`** (`collect(StatisticsWindow) → List<StatisticValue>`) with `StatisticMetric`, `StatisticsGranularity`; implemented by identity, areaverification, listing and transaction (register AD-W1; moderation adds `REPORTS`).
- **`shared.security.AdminRole`, `AdminPermission`, `AdminPermissions`**: the matrix and the `@PreAuthorize` expressions every admin controller uses.

## Runtime parameters and configuration

| Key | Value | Use |
|---|---|---|
| `audit.retention_months` (`app_parameters`) | 12 | Audit rows older than this are deleted daily at 03:15 Vietnam time |
| `auth.login_max_failed_attempts`, `auth.login_lockout_minutes`, `auth.login_max_failed_per_ip` | 5, 15, 20 | Shared lockout of FR-ID-03 |
| `ADMIN_TOTP_AES_KEY` | base64 of 32 bytes | Encrypts the TOTP seeds; empty → `503 TOTP_UNAVAILABLE` |
| `ADMIN_IDLE_TIMEOUT`, `ADMIN_SESSION_MAX_DURATION` | 30m, 8h | FR-AD-01 session policy (change only for a manual test) |
| `ADMIN_ALLOWED_CIDRS` | empty | Optional allowlist of the admin API |

## Waits for other modules

| ID | What the client sees today | Closed by |
|---|---|---|
| AD-W1 | `reports` is always 0 on W02 | Moderation (implements `StatisticsSource`) |
| AD-W2 | No stricter admin rate limits; allowlist empty by default | Platform task (NFR-30 Gate 4) |

# Admin Console (web): UI design and API integration plan

Version 1, 2026-12-06. Scope: the R1 staff screens of the SRS (`ch5.tex` `tab:screens-w`; `ch3_features.tex` "Màn hình R1: W01, W02, W03, W05, W06, W07, W08, W15, W16") on top of the backend that exists today. W04, W09–W14 are R2 and out of scope. The coding brief for an AI tool stays in [`../prompts/admin-web.md`](../prompts/admin-web.md); this plan is the design, the architecture, the order of work and the acceptance tests. Environment variables: [`../env-config.md`](../env-config.md) section 3.

Contracts (source of truth for calls and errors; each flow row is an acceptance test): [`admin-api.md`](../api/admin-api.md) (FA-W01, FA-W02, FA-W15, FA-W16), [`moderation-api.md`](../api/moderation-api.md) (FW3, FW5, FW6, FW7), [`identity-api.md`](../api/identity-api.md) F14 (user search), [`payment-api.md`](../api/payment-api.md) FP10 (W08), types from [`openapi.yml`](../api/openapi.yml).

## 1. Goals and non-goals

| # | Goal | SRS |
|---|---|---|
| G1 | Staff sign in with password + TOTP, sessions end after 30 min idle / 8 h | FR-AD-01, NFR-30 |
| G2 | Menu and routes follow the role matrix; the server stays the guard | FR-AD-02, `tab:perm-admin` |
| G3 | Moderators clear the report queue, sanction, review appeals, decide disputes; Finance approves money actions and runs payouts | FR-MD-02..07, FR-AD-09, UC-AD-02..08 |
| G4 | Every staff action is traceable: reasons required, `X-Request-Id` shown on errors | FR-AD-03 |
| G5 | Usable from 360 px, designed for ≥ 1280 px; current and previous Chrome, Edge, Firefox, Safari | `ch2.tex` Admin Console row, NFR-04 |
| G6 | Vietnamese UI, `Asia/Ho_Chi_Minh` times, `1.234.567 ₫` money | `ch5` |

Non-goals: R2 screens; editing system parameters; any endpoint not in the contracts (no invented API: missing data is raised in §11).

## 2. Stack (fixed by the prompt, best current practice)

React 18 + TypeScript strict + Vite; React Router v6 data routers; TanStack Query v5; shadcn/ui on Tailwind CSS; React Hook Form + Zod; `date-fns` (`vi`); `recharts`; `qrcode.react`; Vitest + React Testing Library + MSW; Playwright for end-to-end; ESLint + Prettier. Types generated from `openapi.yml` with `openapi-typescript`, calls through `openapi-fetch` (typed paths, no hand-written DTOs). No global state library: auth in a React context, server state in TanStack Query, URL state in search params.

## 3. Information architecture

```
/login                       W01  (stepper: credentials → enrol TOTP → confirm → new password)
/                            W02  Bảng điều khiển                      every role
/reports                     W03  Hàng đợi báo cáo                       MODERATOR, SUPER_ADMIN
/reports/:reportId           W03  Chi tiết báo cáo
/users                       W05  Tìm người dùng                         MODERATOR, SUPER_ADMIN
/users/:userId               W05  User 360 (+ W06 actions)
/sanctions                   W06  Xử phạt (list)                         MODERATOR, SUPER_ADMIN
/appeals                     W06  Kháng nghị (queue)
/appeals/:appealId           W06  Chi tiết kháng nghị
/disputes                    W07  Tranh chấp (queue; "Chờ duyệt" tab)    MODERATOR, FINANCE, SUPER_ADMIN
/disputes/:disputeId         W07  Chi tiết tranh chấp
/finance                     W08  Thanh toán · Hoàn tiền lỗi · Chi trả   FINANCE, SUPER_ADMIN
/finance/batches/:ref        W08  Lô chi trả
/audit                       W15  Audit log                              SUPER_ADMIN
/staff                       W16  Tài khoản quản trị                     SUPER_ADMIN
/403, *                      Không có quyền / Không tìm thấy
```

Role → menu (from `AdminRole` in code; the server answers `403 ACCESS_DENIED` anyway):

| Permission (JWT `adminRoles` → client map) | MODERATOR | FINANCE | SUPPORT | SUPER_ADMIN | Screens |
|---|---|---|---|---|---|
| STATISTICS_READ | ✓ | ✓ | ✓ | ✓ | W02 |
| REPORTS_MANAGE | ✓ | | | ✓ | W03 |
| USER_360_VIEW | ✓ | | | ✓ | W05 |
| SANCTIONS_MANAGE | ✓ | | | ✓ | W06 |
| DISPUTES_DECIDE | ✓ | | | ✓ | W07 decide, transcript, evidence |
| DISPUTES_APPROVE_MONEY | | ✓ | | ✓ | W07 read, approve, reject proposal |
| FINANCE_OPERATE | | ✓ | | ✓ | W08 |
| AUDIT_READ | | | | ✓ | W15 |
| STAFF_MANAGE | | | | ✓ | W16 |

Keep this table in one file (`src/auth/permissions.ts`) with a unit test that compares it to the matrix in `admin-api.md`.

## 4. Visual design

### 4.1 Principles

Dense but calm: staff work through queues for hours. Tables first, details in a right-hand panel or page; the next action is always in the same place (sticky action bar at the bottom of a detail). Colour carries meaning only together with text or an icon (WCAG 2.2 AA, 4.5:1 contrast, visible focus ring, full keyboard use). Destructive and money actions need an explicit confirmation that repeats the effect ("Hoàn 510.000 ₫ cho người mua").

### 4.2 Tokens (Tailwind theme, light and dark)

| Token | Light | Use |
|---|---|---|
| `--primary` | teal 600 | Primary buttons, links, active menu |
| `--danger` | red 600 | Ban, reject, failed |
| `--warning` | amber 500 | Suspension, waiting approval, held money |
| `--success` | green 600 | Resolved, paid, active |
| `--muted` | slate 500 | Secondary text, timestamps |
| Radius / spacing | 8 px / 4-px grid | — |
| Font | Inter (Vietnamese subset), tabular numbers for money and counts | — |
| Environment banner | `VITE_APP_ENV`: LOCAL grey, STAGING amber, production none | Prevents acting on the wrong system |

### 4.3 Shared components (build once, in Phase 1)

`AppShell` (sidebar from the permission map, top bar with email, role chips, theme toggle, session countdown), `DataTable` (server cursor paging with "Tải thêm", column visibility, sticky header, row keyboard navigation), `FilterBar` (bound to URL search params), `StatusBadge` (one map per enum: report, sanction, appeal, dispute, payment, refund, payout), `Money`, `DateTime` (relative + absolute tooltip), `UserChip` (name/phone masked, link to W05), `ReasonDialog` (textarea ≤ 500, required, counter), `ConfirmDialog` (typed confirmation for ban and payouts), `EvidenceGallery` (lightbox; presigned URLs expire after 10 min → refetch on 403 from MinIO), `ProblemAlert` (maps `code` → Vietnamese text, shows `X-Request-Id` "Mã tra cứu"), `EmptyState`, `ErrorBoundary`, `Skeleton`.

### 4.4 Screen designs

**W01 Đăng nhập** — one centred card, 4-step stepper exactly as flow FA-W01: (1) email, password, 6-digit code (`inputMode="numeric"`, `autocomplete="one-time-code"`, auto-submit at 6 digits); (2) enrol: QR from `otpauthUri`, secret in groups of 4 with copy, expiry countdown; (3) first code; (4) new password with live rules. Error table of the prompt.

**W02 Bảng điều khiển** — range picker (7 ngày, 30 ngày, tháng này, custom ≤ 366 days) and DAY/WEEK/MONTH toggle in the URL; KPI tiles (DAU of the last bucket, người dùng mới, tin mới, GMV, tỉ lệ xác minh, báo cáo); charts: active users (line), new users and listings (bars), transactions by status (stacked), GMV by method (stacked), verifications by result. A key missing from a map is 0.

**W03 Hàng đợi báo cáo** — split view:
```
┌ Filters: Trạng thái [OPEN▾] Loại [Tất cả▾] Lý do [▾] Người xử lý [Tôi/Tất cả] ┐
│ ☐ Tuổi  Loại     Lý do        Đối tượng         Người báo cáo   Trạng thái     │
│ ☐ 3 ngày LISTING  Lừa đảo      Xe đạp cũ…        0912 *** 678    OPEN  [Nhận]   │
│ …                                                         [Tải thêm]           │
└ Bulk bar (A1, same target only): 2 đã chọn → [Quyết định chung]                ┘
Detail /reports/:id: snapshot at report time (listing card / profile / message with
20 previous, reported one highlighted / review), photos, other reports on the target,
target's sanctions and reputation, link "Mở User 360".
Sticky bar: [Nhận xử lý] · [Chuyển người khác] · [Bác bỏ] · [Xác nhận vi phạm ▾ hành động]
```
Decision dialog: outcome, action limited by target type (R5: REMOVE_LISTING only listings, HIDE_REVIEW only reviews), `durationDays` select 1/7/30 only for SUSPEND, reason required. After success: next OPEN item opens (keyboard `J`/`K` to move).

**W05 Tìm người dùng / User 360** — debounced search (phone, email, name), status filter, table; 360 page with tabs: Hồ sơ, Uy tín, Xử phạt, Báo cáo (do / về người dùng), Giao dịch, Tranh chấp, Xác minh khu vực (map pin only when coordinates are present; "Đã xoá sau 90 ngày" otherwise; signals list). Banner "Lượt xem này được ghi audit". Action area (W06): "Cảnh cáo", "Tạm khoá" (1/7/30 + reason), "Cấm vĩnh viễn" (reason + type the display name), hidden for staff accounts and oneself (server: `403 ADMIN_TARGET_FORBIDDEN`).

**W06 Xử phạt và kháng nghị** — tabs "Xử phạt" (filters status, user; row action "Gỡ xử phạt" with reason) and "Kháng nghị" (queue oldest first; detail shows the sanction, the statement, the issuer; "Nhận xem xét" disabled with a tooltip when I am the issuer; decide SANCTION_UPHELD / SANCTION_LIFTED with a note).

**W07 Tranh chấp** — queue with a pinned group "Có tiền đang giữ" (server order R30), filters type/status; FINANCE sees the tab "Chờ duyệt" (`awaitingApproval=true`) first. Detail: header (type, parties, amount held, age, assignee), timeline (opened, evidence, proposal, decision), two evidence columns (raiser / other party), trade and payment cards, chat transcript in a drawer ("Mở hội thoại — được ghi audit"), moderator's own evidence (upload through `/evidence-images`). Decision form: outcome, actions as checkboxes with rules (REFUND ⟂ RELEASE; money actions only on TRANSACTION, PAYMENT, NO_SHOW; HIDE_REVIEW only REVIEW), note. With REFUND/RELEASE the result reads "Đã gửi đề xuất, chờ Finance duyệt". Finance view: proposal card with the money effect in words and amount, buttons "Duyệt" / "Từ chối" (reason); both disabled with an explanation when I proposed it or am a party.

**W08 Thanh toán, hoàn tiền, chi trả** — three tabs per the prompt; `Idempotency-Key` created when the dialog opens and reused on retry; account numbers masked `•••• 6789` everywhere, never logged.

**W15 Audit log** — filters actor, action, target type, target id, date range; rows expand to a before/after JSON diff (two columns, changed keys highlighted); IP, user agent, request id.

**W16 Tài khoản quản trị** — staff table; create (email, display name, roles), change roles, disable (reason), reset TOTP; the last SUPER_ADMIN cannot be removed (`409`), shown inline.

## 5. Architecture of the web app

```
src/
  app/            router.tsx, providers.tsx, AppShell, error pages
  auth/           AuthProvider (tokens in memory, refresh token in sessionStorage),
                  session.ts (single-flight refresh, idle tracker), permissions.ts, RequirePermission
  api/            schema.d.ts (generated), client.ts (openapi-fetch + middleware), problem.ts,
                  queryKeys.ts, idempotency.ts
  features/
    login/ dashboard/ reports/ users/ sanctions/ appeals/ disputes/ finance/ audit/ staff/
      each: routes.tsx, api.ts (query/mutation hooks), components/, schemas.ts (Zod), *.test.tsx
  components/     shared components of §4.3 (shadcn/ui based)
  lib/            format (money, phone mask, dates), i18n strings (vi.ts), env.ts (validated VITE_*)
e2e/              Playwright specs per flow
```

### 5.1 API client and session

- `client.ts`: `openapi-fetch` with middleware that adds `Authorization`, reads `X-Request-Id`, parses RFC 9457 bodies into a typed `ProblemError { status, code, detail, requestId, errors?, violations?, currentVersion?, retryAfter? }`.
- **Refresh**: one in-flight refresh promise; on `401 UNAUTHENTICATED` wait for it and retry once; `401 ADMIN_SESSION_EXPIRED` / `REFRESH_TOKEN_REUSED` / `403 ADMIN_SESSION_REQUIRED` → clear and go to `/login?reason=…`. Refresh only when the access token has < 60 s left **and** there was user activity since the last refresh (FR-AD-01 idle rule is enforced by the server; the client mirrors it to warn 2 minutes before).
- Access token in memory only; refresh token in `sessionStorage` (survives reload, not a new tab); nothing in `localStorage`, URLs or logs. Enrollment secret dropped after confirmation.

### 5.2 Server state rules

| Concern | Rule |
|---|---|
| Query keys | `['reports', filters]`, `['report', id]`, … from `queryKeys.ts` only |
| Lists | `useInfiniteQuery` on `nextCursor`; filters in the URL; `staleTime` 15 s for queues, 60 s elsewhere; refetch on window focus |
| Commands with `version` | Send the `version` shown; on `409 VERSION_CONFLICT` (body `currentVersion`) or `*_STATUS_CONFLICT`: toast "Mục đã thay đổi, đã tải lại", invalidate the item and the queue, keep the form values |
| After a command | Invalidate the item, its queue and W02 counts; no optimistic updates on moderation or money (the server decides) |
| Idempotency (W08) | `crypto.randomUUID()` when the dialog opens, reused on retry, dropped on success |
| Rate limits | `429` → disable the button for `Retry-After` seconds with a countdown |
| Audited reads (360, transcript) | Load only on explicit user action (open page / open drawer), never prefetch: every load writes an audit row |
| Images | Presigned URLs used as-is; on load error refetch the detail once |

### 5.3 Error code → UI map

One table in `problem.ts`, covering every code in the attached contracts' error tables (`admin-api.md`, `moderation-api.md`, `identity-api.md` F14, `payment-api.md` FP10). Unknown code → generic message + "Mã tra cứu". Field errors (`errors[]`) go under their fields via React Hook Form `setError`.

## 6. Phases (each ends green: lint, type check, unit tests, the phase's e2e)

| Phase | Content | Exit criteria | Size |
|---|---|---|---|
| UI-0 | Repo, Vite, Tailwind/shadcn theme tokens, ESLint/Prettier, `openapi-typescript` script (`npm run api:types` from the backend's `openapi.yml`), env validation (`env.ts` with Zod), MSW setup, Playwright setup, CI (lint, typecheck, test, build) | `npm run build` and CI green; env banner shows | S |
| UI-1 | Auth + shell: W01 stepper, AuthProvider, refresh single-flight, idle tracker, permission map, RequirePermission, AppShell, 403/404 | FA-W01 rows as tests (MSW) + e2e against `bootRun` with a TOTP generated in the test | M |
| UI-2 | Shared components §4.3, formatters, `problem.ts` map | Component tests incl. keyboard and a11y (`axe`) | M |
| UI-3 | W02 dashboard | FA-W02 rows; empty range = zeros | S |
| UI-4 | W05 search + User 360, W06 sanction dialogs | FW5, FW6 steps 1–3; audit banner; staff/self hidden | M |
| UI-5 | W03 queue, detail, decide, bulk, reassign | FW3 rows incl. stale version and `INVALID_REPORT_ACTION` | M |
| UI-6 | W06 appeals | FW6 steps 4–6 incl. `SAME_OPERATOR_FORBIDDEN` | S |
| UI-7 | W07 disputes: moderator flow, transcript, evidence upload, Finance approval | FW7 rows; two-person rule e2e with two browser contexts (MODERATOR, FINANCE) | L |
| UI-8 | W08 finance | FP10 rows; double-click creates one batch (e2e) | M |
| UI-9 | W15 audit, W16 staff | FA-W15, FA-W16 rows | M |
| UI-10 | Hardening: a11y audit, responsive 360 px, error and empty states, bundle budget (< 300 kB gzip initial), CSP, release build served by Nginx | Lighthouse a11y ≥ 95; ZAP baseline no High; release checklist | M |

Order matters: UI-1 and UI-2 unblock all; UI-4 before UI-5 (W03 links to W05 and reuses the sanction dialog).

## 7. Testing strategy

| Level | Tool | What |
|---|---|---|
| Unit | Vitest | formatters, permission map vs matrix, `problem.ts`, session timer logic (fake timers: 29:59 refresh allowed, 30:01 logged out) |
| Component | RTL + MSW | each flow row: request sent (body asserted), success state, each error code's UI |
| Contract | `openapi-typescript` in CI | regenerate types from the backend's `openapi.yml`; type errors fail the build when the API changes |
| End-to-end | Playwright against a local `bootRun` (SANDBOX payments, `SMS_PROVIDER=log`) | Sign-in with TOTP (seed read from the enrollment response), FW3 decide, FW6 appeal with the user-side appeal from the API, FW7 with two contexts, W08 batch idempotency. Test data created through the public API (same approach as `docs/postman/nearby-moderation.postman_collection.json` setup folder) |
| A11y | `@axe-core/playwright` | no serious violations per screen |

## 8. Security checklist (NFR-30, OWASP ASVS L2 where it applies to a SPA)

Tokens never in `localStorage`, URLs or logs; strict CSP (`default-src 'self'; connect-src <API> <STORAGE>; img-src 'self' <STORAGE> data:`), `frame-ancestors 'none'`; no `dangerouslySetInnerHTML` (user content — report descriptions, chat — rendered as text); TOTP and passwords never in analytics; phone numbers masked in lists; account numbers masked always; logout on tab close is not required (sessionStorage dies with the tab).

## 9. Deployment

Static build (`npm run build`) served by the existing Nginx as a separate server name (`admin.<domain>`) or path, with `try_files $uri /index.html`, long cache for hashed assets, no cache for `index.html`. Backend: `CORS_ALLOWED_ORIGINS=https://admin.<domain>`, `ADMIN_ALLOWED_CIDRS` = staff networks (`env-config.md`). Build-time variables: `VITE_API_BASE_URL`, `VITE_APP_ENV`, `VITE_IDLE_TIMEOUT_MINUTES`.

## 10. Traceability

| Screen | UC | FR | Endpoints (contract flow) | Phase |
|---|---|---|---|---|
| W01 | UC-AD-01 | FR-AD-01 | `/admin/auth/*` (FA-W01) | UI-1 |
| W02 | UC-AD-15 | FR-AD-04 | `GET /admin/statistics` (FA-W02) | UI-3 |
| W03 | UC-AD-02 | FR-MD-02, FR-MD-03 | `/admin/reports*` (FW3) | UI-5 |
| W05 | UC-AD-07, UC-AD-04 | FR-MD-09 | `GET /admin/users`, `/admin/users/{id}`, `/admin/users/{id}/360` (F14, FW5) | UI-4 |
| W06 | UC-AD-04, UC-AD-05 | FR-MD-05, FR-MD-06 | `/admin/sanctions*`, `/admin/appeals*` (FW6) | UI-4, UI-6 |
| W07 | UC-AD-06 | FR-MD-04, FR-MD-07 | `/admin/disputes*`, `/evidence-images*` (FW7) | UI-7 |
| W08 | UC-AD-08 | FR-AD-09, FR-PM-07/08 | `/admin/payments`, `/admin/refunds*`, `/admin/payouts*` (FP10) | UI-8 |
| W15 | UC-AD-16 | FR-AD-03 | `GET /admin/audit-log` (FA-W15) | UI-9 |
| W16 | UC-AD-17 | FR-AD-02 | `/admin/staff*` (FA-W16) | UI-9 |

## 11. Gaps between the SRS, the backend and this UI (decided by the product owner 2026-12-07)

| # | Gap | Evidence | Recommendation |
|---|---|---|---|
| UI-G1 | W02 "phân bố hạng uy tín" is in `tab:reports` (`ch4_tail.tex` W02 row) but not in FR-AD-04's mandatory clause; the statistics API has no such metric | `StatisticMetric` has 7 metrics, no tiers | Follow FR-AD-04 (binding clause) for R1; add `REPUTATION_TIERS` (snapshot, not a time series) only if wanted — a small reputation `StatisticsSource` **Decided 2026-12-07:** FR-AD-04 only in R1; W02 shows no tier chart. |
| UI-G2 | Reassign (UC-AD-02 A3) needs a list of moderators, but `GET /admin/staff` requires STAFF_MANAGE (SUPER_ADMIN only) | `StaffController` `@PreAuthorize(STAFF_MANAGE)` | Add `GET /admin/staff/assignees?role=MODERATOR` (REPORTS_MANAGE or DISPUTES_DECIDE; id + display name only). Until then the dialog takes an email typed by hand and is hidden for non-SUPER_ADMIN **Done 2026-12-07:** `GET /api/v1/admin/staff/assignees` returns `[{id, displayName}]` of active MODERATOR / SUPER_ADMIN staff, by name, for REPORTS_MANAGE or DISPUTES_DECIDE (`AdminConsoleApiIntegrationTests`, permission matrix row). The reassign dialog is a select over it, shown to every moderator. |
| UI-G3 | Queue rows carry user ids only (`QueueItem.reporterId`, `targetUserId`), no names or masked phones; one `GET /admin/users/{id}` per row would be N+1 | `moderation-api.md` Response shapes | Add `targetUserName`, `reporterName` (and masked phone) to `QueueItem` and to the dispute row; UI shows ids shortened until then **Done 2026-12-07:** `QueueItem.targetUserName`, `reporterName`; `AdminDisputeView.raisedByName`, `againstUserName`, resolved in one batch per page. Masked phones are left out on purpose: a list needs no phone (data minimisation); W05 shows it (`ModerationApiIntegrationTests` UI-G3 tests). |
| UI-G4 | Staff evidence upload in W07 uses the user endpoints `/evidence-images/*`; allowed by the security rules for an admin-web token but not covered by a backend test | `SecurityConfig` `anyRequest` = signed-in full session | Add an API test (staff uploads, attaches to a dispute) before UI-7 **Done 2026-12-07:** `ModerationApiIntegrationTests` "UI-G4": a moderator token requests the upload URL, completes it, and attaches it with `POST /admin/disputes/{id}/evidence`. |
| UI-G5 | ADR-17 / `ch5` name the admin base path `/api/admin/v1`; the backend uses `/api/v1/admin` (decision D11, contract published) | `ch5.tex` `tab:sw` | Keep `/api/v1/admin` (already decided); note it in the console README **Decided 2026-12-07:** `/api/v1/admin` stays; the admin web reads it from `VITE_API_BASE_URL` + `/api/v1/admin` and its README states it (UI-0). |

## 12. Definition of done (per screen)

Every row of its contract flow is a passing component test; its e2e passes against `bootRun`; keyboard-only use works; `axe` clean; empty, loading, error and 403 states designed; strings in `vi.ts`; no token or personal number in logs; the screen's permission matches §3.

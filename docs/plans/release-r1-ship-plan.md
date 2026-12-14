# Release R1 ship plan (all remaining modules)

Status: **v1, 2026-12-01, approved** (S-1 local WIP commits, S-2 approval per module; S-3..S-5 open). Deadline: **2026-12-12**, every R1 feature shipped with a green build, tests, contract, OpenAPI, Postman and frontend prompts. SOT: `docs-local/SRS_Hyperlocal_Marketplace_LaTeX/`. Re-read the exact passages at the start of every phase (skill `nearby-feature-delivery`, golden rule 1).

## 1. Gap matrix: SRS R1 scope against the code (2026-12-01)

The FR and UC lists come from `ch3_features.tex` (`^FR-xx-nn &` rows) and `appC.tex` (`^UC-xx-nn &` rows). Status comes from the code, the migrations and `references/01-project-status.md`.

| Group | R1 FRs | Built | Gap |
|---|---|---|---|
| Identity (FR-ID) | 01–05, 07, 08, 11–16, 18–20 | All, plus 09 early | 12/13: score, tier, reviews, response rate (ID-W2, Reputation); `locality_name` source (X-W1) |
| Area (FR-AR) | 01–10 | All | NFR-07 load test; `IP_MISMATCH` soft signal (no GeoIP) |
| Listing + Discovery (FR-LS, FR-DC) | LS-01..04, 06..14; DC-01..08, 12 | All | LS-W7 seller score/tier (Reputation); LS-W8 Report button, seller card; LS-W9 moderator removal (Moderation); NFR-05 load test |
| Chat + Notification (FR-CH, FR-NT) | CH-01..08, 11, 12; NT-01..06 | All | CH-W1 payment system messages; CH-W2/W3 report and transcript (Moderation); NT-W2/W3/W4 payment, review and moderation notifications; NT-W5 worker role |
| Transaction (FR-TX) | 01, 03–15 | T0–T5 done (**not committed**) | **T6**: `docs/api/transaction-api.md`, OpenAPI, Postman, checklist 07, report. TX-W1..W3 disputes (Moderation); TX-W4/W5 penalties and review window (Reputation) |
| Payment (FR-PM) | 01–10, 12 | **Nothing** (plan v1.1 approved) | Whole module: V18, ledger, VietQR, Safe Payment with VNPAY, IPN, release, payout, refund, history, limits; UC-PM-01..07, UC-SY-13; screens A22–A25; ID-W3 payment part, CH-W1 payment part, NT-W2 |
| Reputation (FR-RP) | 01–09, 11 | **Nothing** (empty package, stale V6 tables) | Whole module: plan, migration, calculator (appD "Điểm uy tín"), reviews, publication job UC-SY-04, recompute UC-SY-01 (events + nightly 03:00), tiers (OI-05), A26; closes ID-W2, LS-W7, LS-W8 seller card, TX-W4, TX-W5, NT-W3 |
| Moderation (FR-MD) | 01, 02, 03, 05, 06, 07, 09 | Sanctions only (suspend/ban in identity) | Plan, `moderation` module, reports (UC-SP-01), queue (UC-AD-02), penalties, appeals (UC-SP-04, UC-AD-05), disputes (UC-SP-02/03, UC-AD-06), User 360 (UC-AD-07); closes CH-W2, CH-W3, LS-W8 Report, LS-W9, TX-W1..W3, PM-W1, NT-W4; OI-07 |
| Admin console (FR-AD) | 01 TOTP, 02 RBAC, 03 audit log, 04 statistics (C), 09 finance | Admin user search and sanctions; `audit_log` writes | TOTP login (UC-AD-01), `user_roles` RBAC with Moderator / Finance Operator / Support Agent / Super Admin (UC-AD-17), audit log read API (UC-AD-16), statistics (UC-AD-15), finance operations W08 (UC-AD-08, PM-W2) |
| Platform | NFR-12, NFR-20, ADR-12 | Per-feature limits; jobs idempotent | X-W2 ShedLock; X-W3 global public-read limit; NT-W5 / PM-W5 worker role |

Out of R1 and not built unless asked: TX-02, PM-11, PM-13, RP-10/12/13, MD-04/08/10, AD-05..08/10, ID-06/10/17, CH-09/10, LS-05/15, DC-09..11/13, UC-SY-07/08/09/14/17.

## 2. Dependency order

```
transaction (T6) ──► payment (P0–P6) ──┐
        │                              ├──► moderation + admin (M0–M6) ──► release hardening
        └──────► reputation (R0–R6) ───┘
```

- Payment and Reputation both depend only on `transaction` and earlier modules, so they can be **built in parallel**.
- Moderation closes rows of Payment (`payment.RefundRequests`, PM-W1), Reputation (hide/overturn reviews, FR-RP-11) and Transaction (`TransactionHold`), so it comes after both.
- **Cycle check (to settle in the Moderation plan):** Reputation must react to `ReportUpheld`, `ReviewHidden` and `DisputeResolved` from Moderation, and Moderation must read and hide reviews. Recommended: Reputation owns the SPI `reputation.ReviewModeration` (hide, restore, read for the W03 report view) that Moderation calls; Reputation never listens to Moderation. Moderation passes outcomes through that facade, the same way Reputation pushes scores into listing (`SellerScores`).

## 3. Schedule (11 working days)

| Day | Date | Track A (main tree) | Track B (parallel agent) |
|---|---|---|---|
| 1 | Tue 12-01 | Gap analysis, this plan; verify the build of T0–T5; **T6 contract** | Reputation plan (read-only SRS work) |
| 2 | Wed 12-02 | Payment P0 (V18, params, error codes, AES key, banks) + P1 domain (ledger property test) | Moderation + Admin plan (read-only) |
| 3 | Thu 12-03 | Payment P2 (methods, payout account, VietQR, Safe Payment, VNPAY adapter, IPN, refund, payout jobs) | Reputation R0 + R1 (V19, calculator pure function with the appD table) |
| 4 | Fri 12-04 | Payment P2 cont., P3 (facades, ID-W3 payment part) | Reputation R2 (reviews, publication UC-SY-04, recompute UC-SY-01) |
| 5 | Sat 12-05 | Payment P4 web, P5 chat rows (CH-W1, NT-W2) | Reputation R3–R4 (SPIs: `ProfileReputation`, `SellerScores`; web A26) |
| 6 | Sun 12-06 | Payment P6 contract, VNPAY sandbox manual test (needs your account) | Reputation R5 contract; close ID-W2, LS-W7, TX-W4/W5, NT-W3 |
| 7 | Mon 12-07 | Moderation M0–M1 (V20, reports, appeals, disputes domain) | Admin A0–A1 (`user_roles`, TOTP enrolment and login, audit log read) |
| 8 | Tue 12-08 | Moderation M2 (queue, penalties, sanctions, disputes with hold/refund) | Admin A2 (statistics, finance W08 on `payment.FinanceOperations`) |
| 9 | Wed 12-09 | Moderation M3–M4 (facades, web, close CH-W2/W3, LS-W8/W9, TX-W1..W3, PM-W1, NT-W4) | Admin A3 web + contract |
| 10 | Thu 12-10 | Platform: ShedLock (X-W2), global read limit (X-W3), `locality_name` (X-W1, if decided) | Full contract pass: `openapi.yml`, Postman for every module, frontend prompts updated |
| 11 | Fri 12-11 | Release regression: `./gradlew build`, checklist 07 on all new code, Postman runs against `bootRun`, register: every row Closed or explicitly R2 | Release report and acceptance traceability (appI) |
| — | Sat 12-12 | **Ship.** Buffer only | |

Each phase ends with a green `./gradlew build`, the dependency gate (skill step 13), and a stop for your go-ahead (memory: ask between phases). To keep to the dates, you can approve a module's phases as one block.

## 4. How the parallel work runs

- **Planning agents** (Reputation, Moderation + Admin) only read the SRS and the code and write `docs/plans/*.md`. They do not touch the tree otherwise, so they are safe to run in parallel now.
- **Implementation agents** need isolation: two Gradle builds with Testcontainers in one working tree collide (build dir, file locks, Docker ports). Git worktrees start from a commit, and the T0–T5 work is **not committed**, so a worktree would not see it. Pick one (decision S-1).
- **Shared files** that every track edits (`ErrorCodes`, `ApiPaths`, `NearbyBackendApplicationTests`, `openapi.yml`, the status register) are merged by the main session only. Migration numbers are reserved up front: **V18 payment, V19 reputation, V20 moderation, V21 admin (`user_roles`, TOTP), V22 platform (ShedLock)**.

## 5. Decisions to confirm

| # | Question | Recommendation |
|---|---|---|
| S-1 | Parallel implementation needs worktrees, which need a commit of T0–T5 | Let me make a local WIP commit on `feature/payment` (no push) so worktrees can branch from it; otherwise everything runs one module at a time and the schedule has no slack |
| S-2 | Phase approvals | Approve each module's plan once, then I run its phases back to back and stop only at the module's end or on an SRS question |
| S-3 | Admin console scope | Backend APIs for W01–W08/W15/W16 R1 parts plus an updated `docs/prompts/admin-web.md`; the admin web UI itself is built from that prompt |
| S-4 | X-W1 `locality_name` source | Reverse geocoding is not in the SRS; keep NULL in R1 and let the app show the range label, or name a source (Nominatim / Goong / VN admin boundaries) |
| S-5 | VNPAY sandbox account (PM-W4) | Needed by day 6 for the real manual test; until then `SandboxPaymentGateway` plus signed-callback tests |

## 6. Definition of done for the release

- Every R1 FR in section 1 has its acceptance criteria traced to a test (as in `chat-plan.md`).
- The register in `references/01-project-status.md` has no row in Planned or Open except R2 items and platform items you accept as deferred.
- `./gradlew build` is green with Docker (coverage gates hold), `ApplicationModules.verify()` passes, `openapi.yml` is regenerated from the running app, and there is one Postman collection per module.
- `docs/prompts/android-user-app.md` and `docs/prompts/admin-web.md` cover every endpoint and screen flow.
- Manual setup guides exist for every new technology (AES key, VNPAY sandbox and tunnel, TOTP, ShedLock). The report says what was run by hand and what was not.

## 7. Remaining work plan (2026-12-06)

Status: **draft, waiting for approval** (rows P-1..P-6 below). Written after PR #7 (`feature/payment` → `master`) failed CI. SOT re-read for this section: `appB.tex` l. 65, 83, 85 (ADR-12, ADR-14), `appA.tex` l. 38, `appI.tex` l. 13, 29, `ch2.tex` l. 60, `ch5.tex` l. 156, `appF.tex` l. 20 (OI-13); the moderation passages are listed in `moderation-admin-plan.md`.

### 7.1 Where we are

Section 1 is a snapshot from 2026-12-01. Since then Transaction T6, Payment P0–P6, Reputation R0–R6, Admin A0–A4 and Moderation M0–M1 are done and merged on `feature/payment` (`653ad29`, `bfea74a`). By R1 FR count: 104 of 111 done (93.7 %); the 7 left are FR-MD-01, 02, 03, 05, 06, 07, 09.

**CI fix (done in the working tree, 2026-12-06).** `NotificationFlowIntegrationTests$Listing.pagesNewestFirstWithACursor` failed on Linux only: the shared keyset cursors (`shared.web.CursorPage.Cursor`, `identity…AuditCursor`, `listing.domain.SearchCursor`) kept the row time in **milliseconds** while `timestamptz` stores **microseconds**, so the next page's `(created_at, id) < cursor` skipped rows written in the same millisecond (Linux clocks give sub-millisecond times; Windows clocks are coarse, so it passed locally). Fix: `shared.web.CursorInstant` (format `<epoch s>.<6-digit µs>`, legacy millisecond tokens still decode), used by the three cursors; the first search page truncates `rankedAt` to µs so later pages rank identically. Tests: `CursorInstantTests`, `CursorPageTests.cursorKeepsTheMicrosecondsOfTheRow`. No API change (cursors are opaque strings).

### 7.2 Work packages, in order

Each package follows SKILL.md steps 4–13 (step 14 where a technology is new), ends with `./gradlew format` + `./gradlew build` green with Docker, the dependency gate (§8a of the playbook) and a status-file update. Shared files (`ErrorCodes`, `ApiPaths`, `NearbyBackendApplicationTests`, `openapi.yml`, the register) are edited only in the main tree.

| # | Package | Skill steps | SRS (re-read at start) | Closes / opens | Size |
|---|---|---|---|---|---|
| WP-1 | **Moderation M2: application + infrastructure.** `ReportService` (UC-SP-01), `ReportQueue` (UC-AD-02 incl. A1 bulk, A2 auto-dismiss listeners R6), `SanctionService` (UC-AD-04) on identity facade `AccountSanctions` (D1, identity side added in this package because M2 needs it), `SanctionExpiryJob`, `AppealService` (UC-SP-04, UC-AD-05), `DisputeService` (UC-SP-02/03, UC-AD-06 incl. two-person rule D7, R13), `User360Service` (UC-AD-07), `EvidenceImageService` + hourly orphan job; one `AdminAudit` row per command (R15) | 6, 7, 13 | FR-MD-01..03, 05..07, 09; UC specs `appC.tex` l. 385, 403, 421; `tab:sm-moderation`; `tab:params` (report/dispute/appeal keys) | Closes **LS-W9** (REMOVE_LISTING → `ListingModeration.remove`). Calls MD-W1 facades (−5 per upheld report, freeze/reverse) | Largest |
| WP-2 | **Moderation M3: public API and cross-module edits.** Moderation events; SPIs `moderation.ReportedMessages`, `moderation.TradeTranscripts` implemented in chat (D2; delete `chat.ReportableMessages`); identity `SanctionDetails` SPI + appeal token (D4), retire `/admin/users/{id}/lock|suspend|unlock`; transaction `TransactionHold.settle`, `settleNoShow`, `TradeActions.REPORT_PROBLEM`, remove `contest-no-show` (D5); listing REPORT action; area `VerificationHistory`; chat NT-W4 listeners + `SANCTION_WARNING`; moderation `StatisticsSource` for REPORTS | 8, 13 | FR-CH-12, FR-TX-09/11, FR-MD-09, appB l. 16, 36–39 | Closes **CH-W2, CH-W3, LS-W8 (Report), TX-W1, TX-W2, TX-W3, PM-W1, NT-W4, RP-W1..W4, MD-W1, MD-W2, MD-W3, AD-W1** | Large |
| WP-3 | **Moderation M4: web.** User and admin controllers of plan §7, `@PreAuthorize(AdminPermissions.*)` (`AdminEndpointCoverageTests`), explicit `operationId`s (DEC-TX-23), API tests: 2xx/400/401/403/404, every business error, RFC 9457, no reporter id or exact coordinate leaks (R3, R14) | 9 | `ch5.tex` A34–A36, W03, W05–W07; `sec:errors` | — | Medium |
| WP-4 | **Moderation M5–M6: contract and done.** `docs/api/moderation-api.md` (FM1–FM3, FW3, FW5–FW7 with Mermaid), breaking notes in `identity-api.md`, `transaction-api.md`, `chat-api.md`; `openapi.yml` regenerated from `bootRun`; Postman `nearby-moderation`; prompts A34–A36 and W03/W05–W07; checklist 07; acceptance traceability (plan §10) | 10, 11, 12 | — | — | Medium |
| WP-5 | **Platform: ShedLock (X-W2, ADR-14, NFR-20).** V22 `shedlock` table; `net.javacrumbs.shedlock` JDBC provider; `@SchedulerLock` on every `@Scheduled` job (area, listing, chat, transaction, payment, reputation, admin, moderation); test: two application contexts, one run per schedule (`appI.tex` l. 29). **New technology → step 14:** `docs/setup-local.md` section 12 (what, setup, manual test with two `bootRun` and `SELECT * FROM shedlock`, troubleshooting, Verified) | 4, 7, 14 | `appB.tex` l. 65, 85; `appA.tex` l. 38; `appI.tex` l. 29 | Closes **X-W2** | Small |
| WP-6 | **Platform: runtime roles (ADR-12), decision P-3.** `app.runtime.role` = `all` (default, dev) / `api` / `worker`: scheduling (and therefore every job) only on `worker`/`all`; `deploy/docker-compose.yml` gets 2 `api` + 1 `worker`; push stays in the after-commit listener of the instance that commits (true event externalisation to a worker is R2) | 4, 14 | ADR-12, `ch2.tex` l. 60, `appI.tex` l. 13 | Closes **PM-W5**; **NT-W5** stays Open (push not moved) | Small |
| WP-7 | **Release regression.** Full build; checklist 07 over everything since `942012a`; `openapi.yml` regenerated; Postman collections run against `bootRun` (Newman) where possible; register: every row Closed, R2, or deferred with a reason; status file, roadmap, release report (playbook §9) with "Manual setup" lines | 11, 12 | `appI.tex` | — | Medium |

**Not in today's packages (deferred with a reason, recorded in the register):**
- **X-W3** global public-read limit and **AD-W2** admin API limits: the SRS leaves the thresholds open until the first load test (`ch5.tex` l. 156 "TBD tại Gate 4", `appF.tex` OI-13). Decision P-4.
- **PM-W4** real VNPAY sandbox test, a real FCM push, two `bootRun` instances with the relay: need your accounts or devices.
- **X-W1** `locality_name`: after R1 (DEC-REL-2). R2 rows (LS-W10, LS-W11, PM-W3, RP-W5..W7).

**Cut line.** If time runs out today, ship in this order: WP-1 → WP-2 → WP-3 → WP-4 are one unit (Moderation is R1 Should; a half-built module is not merged). WP-5 and WP-6 are independent and small, so they can run first in a parallel worktree (S-1 rule: local WIP commits, never pushed). WP-7 runs last and is never skipped.

### 7.3 Decisions to confirm

| # | Question | Recommendation |
|---|---|---|
| P-1 | Push the CI fix to PR #7 now (your memory rule says never push) | Commit locally now; push only on your go-ahead, so PR #7 goes green before more work lands on it |
| P-2 | Where Moderation M2–M6 lands | Keep working on `feature/payment` (PR #7 grows), or merge PR #7 first and open `feature/moderation` from `master`. Recommended: merge #7 once green, then a new branch, so the review stays reviewable |
| P-3 | Runtime roles (WP-6) | Do the scheduling split only (jobs on `worker`); keep pushes where they are (NT-W5 Open) |
| P-4 | X-W3 / AD-W2 thresholds | Defer per OI-13 (SRS says "after the first load test"); keep the rows Open with that reason |
| P-5 | Reading R20 (reason code → target types), still unconfirmed | Accept as written in `moderation-admin-plan.md` §13 |
| P-6 | Approval mode | Approve WP-1..WP-4 as one block (S-2) and WP-5..WP-7 as another; I stop only on an SRS question or at a block end |

## 8. Progress (2026-12-06)

| WP | Status | Evidence |
|---|---|---|
| WP-1..WP-4 Moderation M2–M6 | **Done** | `moderation-admin-plan.md` §14; full build 2498 tests green; Postman `nearby-moderation` 41/41 against `bootRun` |
| WP-5 ShedLock | **Done** | V22, 20 locked jobs; `ScheduledJobLockTests`, `SchedulerLockIntegrationTests`; two-instance manual test `setup-local.md` §12. X-W2 closed |
| WP-6 Runtime roles | **Done** (P-3 scope) | `APP_RUNTIME_ROLES` = api / realtime / worker (the SRS's three names, not `all`/`api`/`worker`: default = all three); scheduling only with `worker`; Spring Modulith Moments switched off (it enabled scheduling by itself); compose `app-1`, `app-2`, `worker`; `RuntimeRoleTests`, `ApiRoleContextIntegrationTests`, manual test `setup-local.md` §13. PM-W5 closed for jobs; NT-W5 open (R2) |
| WP-7 Release regression | **Done for the backend** | `./gradlew build` green; `openapi.yml` regenerated from the running app; moderation collection run. Not run by me: the other Postman collections end-to-end (Newman not installed), real VNPAY sandbox, FCM, production VM |
| Extra | Admin web UI plan, env guide | `docs/plans/admin-web-ui-plan.md`, `docs/env-config.md` |
| R1 gap fixes (2026-12-08) | **Done** | Admin web gaps UI-G2 (`GET /admin/staff/assignees`), UI-G3 (names on W03/W07 rows), UI-G4 (staff evidence upload test), `admin-web-ui-plan.md` §11; RP-W5 response rate. `./gradlew build` green (2 514 tests), `openapi.yml` regenerated from `bootRun` (1 path, 1 schema, 4 fields added; nothing removed). Postman `nearby-admin` request added, not run (needs a TOTP admin session) |
| OpenAPI success responses (2026-12-09) | **Done** | Found by the admin web contract sync (frontend DEC-16): 98 of 173 operations had no 2xx response because springdoc drops the return-type response of a method with an `@ApiResponse` and no `@ResponseStatus`. Added `@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)` to those 98 methods (documentation only, no runtime change) and `springdoc.default-produces-media-type: application/json` (bodies were `*/*`). Guards in `OpenApiDocumentIntegrationTests`: every operation has a 2xx response; no `*/*` success body. `./gradlew build` green (2 516 tests); `openapi.yml` regenerated: response types added, nothing removed |
| Admin list names and batch list (2026-12-09) | **Done** | `./gradlew build` green (2 518 tests); `openapi.yml` regenerated from `bootRun` (additive: 1 operation, 3 schemas, 6 fields). Postman requests added, not run (need a TOTP admin session).  Found by the admin web contract review (frontend S0, BG-1/BG-3). BG-1: names through `identity.UserSummaries.displayNamesOf`, one query per page: W06 `AdminSanctionView.userName/issuedByName` (admin only; the user's `SanctionView` is unchanged), `AppealView.userName`, W08 `FinancePayment.buyerName/sellerName`, `FinanceRefund.buyerId/buyerName`, W15 `AuditEntryView.actorName`. BG-3: V23 `payouts.batched_at` (backfilled from the ref, CHECK with `batch_ref`), `GET /admin/payouts/batches` keyset newest first (`PayoutBatchSummary`, counts by status). Additive only. Contracts `payment-api.md`, `moderation-api.md`, `admin-api.md`, Postman and `openapi.yml` updated. BG-2 (listing titles on rows) deferred |

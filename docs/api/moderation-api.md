# Moderation API contract

This is the contract of the R1 `moderation` module (SRS "Kiểm duyệt và tranh chấp": FR-MD-01 … FR-MD-07, FR-MD-09; UC-SP-01 … UC-SP-04, UC-AD-02, UC-AD-04 … UC-AD-07; screens A34, A35, A36, W03, W05, W06, W07; state machines of `tab:sm-moderation`; BR-14, BR-15). Plan, decisions D1–D18 and readings R1–R30: [`../plans/moderation-admin-plan.md`](../plans/moderation-admin-plan.md). Admin sign-in, roles and audit log: [`admin-api.md`](admin-api.md). Postman: [`../postman/nearby-moderation.postman_collection.json`](../postman/nearby-moderation.postman_collection.json).

## Breaking changes

| Date | Change | What the client must do |
|---|---|---|
| 2026-12-09 | Additive (BG-1): `GET /admin/sanctions` rows are `AdminSanctionView`, the `SanctionView` fields plus `userName` and `issuedByName`; `AppealView` carries `userName` (the appellant). Absent for an unknown account, "Người dùng đã xoá" for a deleted one. The user's own `SanctionView` is unchanged and never names the moderator | W06 shows the names instead of shortened ids |
| 2026-12-07 | Additive: W03 rows (`QueueItem`) carry `targetUserName` and `reporterName`; W07 views (`AdminDisputeView`) carry `raisedByName` and `againstUserName` (UI-G3). Each is absent for an unknown account and "Người dùng đã xoá" for a deleted one | Show the names instead of shortened ids; open W05 by id as before |
| 2026-12-07 | Additive: a moderator's admin-web token may upload evidence photos through `/api/v1/evidence-images/*` and attach them with `POST /admin/disputes/{id}/evidence` (UI-G4, now covered by a test) | W07 "Thêm bằng chứng" uses the same two-step upload as A35 |
| 2026-12-06 | `POST /api/v1/admin/users/{id}/lock`, `/suspend` and `/unlock` are **removed** (plan D1). Sanctions are `POST /api/v1/admin/sanctions` and `POST /api/v1/admin/sanctions/{id}/lift`; every sanction has an id, a reason, an appeal window and a history | W06 uses the endpoints of flow FW6 |
| 2026-12-06 | `POST /api/v1/appointments/{id}/contest-no-show` is **removed** (plan D5). The absent party contests with `POST /api/v1/disputes` `{type: "NO_SHOW", appointmentId}` | A22 "Tôi không vắng mặt" opens A35 with type NO_SHOW |
| 2026-12-06 | `403 ACCOUNT_SUSPENDED` / `ACCOUNT_BANNED` of `POST /auth/login` now carry `sanctionId`, `appealDeadline` and, while the window is open, `appealToken` + `appealTokenExpiresAt` (plan D4) | Open A36 with the appeal token instead of a dead end |
| 2026-12-06 | Transaction detail `actions` may contain `REPORT_PROBLEM` (ACCEPTED and not held, or ≤ `dispute.window_days` after COMPLETED/CANCELLED) | Show "Báo cáo vấn đề" on A22, opening A35 |
| 2026-12-06 | `GET /admin/users/{id}/360` is new; `GET /admin/users` and `/admin/users/{id}` are unchanged | W05 |

## Scope

| Implemented (R1) | FR / UC / screen |
|---|---|
| Report a listing, a user, a chat message or a review with a reason of the catalogue, a description ≤ 500 and ≤ 3 photos; 24 h duplicate check; 10 reports per rolling 24 h; the reporter sees the status only | FR-MD-01, UC-SP-01, A34 |
| Report queue oldest first, claim, reassign, decide (UPHELD with an action, DISMISSED), bulk decision for one target, immutable target snapshot, one audit row per report; reports on a deleted target are dismissed by the system | FR-MD-02, UC-AD-02, W03 |
| Disputes of a trade (TRANSACTION, PAYMENT), a review (REVIEW) and a no-show (NO_SHOW); hold of the ACCEPTED trade; reputation freeze; evidence (text and ≤ 3 photos); withdrawal | FR-MD-03, FR-MD-04, UC-SP-02, UC-SP-03, A35 |
| Sanctions WARNING, SUSPENSION 1/7/30 days, PERMANENT_BAN; lift; expiry; sessions end at once; staff accounts cannot be sanctioned | FR-MD-05, UC-AD-04, W06, BR-14, BR-15 |
| One appeal per sanction within 14 days, reviewed by another moderator; appeal token for the locked account | FR-MD-06, UC-SP-04, UC-AD-05, A36, W06 |
| Dispute resolution with actions; REFUND / RELEASE need a second person with Finance permission | FR-MD-07, UC-AD-06, W07 |
| User 360 (profile, reputation, sanctions, reports by and about, trades, disputes, area verifications and device signals), audited | FR-MD-09, UC-AD-07, W05 |
| Notifications REPORT_RESULT, SANCTION_WARNING, APPEAL_RESULT, DISPUTE_UPDATE, SANCTION_LIFTED | FR-NT-01 (register NT-W4) |

| Not implemented | Why |
|---|---|
| FR-MD-08 keyword rules, W04 listing review queue, W11 | R2 |
| FR-MD-10 editing the reason catalogue | R2; the eight reasons are seeded (R20) |
| Idempotency-Key on these commands | Not required by the SRS (ch5); reports and disputes refuse duplicates with 409 |

## Conventions

As [`identity-api.md`](identity-api.md): JSON, `Authorization: Bearer <accessToken>`, RFC 9457 problem bodies with a stable `code` (extra fields at the top level), cursor pages `{items, nextCursor, hasMore}`, times ISO-8601 UTC. Admin endpoints need an admin-web session (see [`admin-api.md`](admin-api.md)). Commands on queue items carry the `version` shown on the screen; a stale one answers `409 VERSION_CONFLICT`.

| Code | HTTP | When | UI action |
|---|---|---|---|
| `REPORT_DUPLICATE` | 409 | Same reporter, same target within `report.duplicate_window_hours` = 24 (UC-SP-01 E1) | "Bạn đã báo cáo nội dung này" |
| `RATE_LIMITED` | 429 | More than `report.max_per_day` = 10 reports in 24 h; `Retry-After` (E2) | Show the wait time |
| `SELF_REPORT_NOT_ALLOWED` | 422 | One's own listing, account, message or a review one wrote (E3) | Hide the button; if shown, explain |
| `LISTING_NOT_FOUND`, `USER_NOT_FOUND`, `CONVERSATION_NOT_FOUND`, `REVIEW_NOT_FOUND` | 404 | The target does not exist or the caller may not see it | "Nội dung không còn tồn tại" |
| `INVALID_IMAGE` | 400 | Evidence photo: not JPEG/PNG/WebP, over `image.max_bytes`, not an image | Error on the photo, retry |
| `IMAGE_INVALID` | 422 | A photo id that is not the caller's READY photo | Re-upload |
| `IMAGE_NOT_FOUND` | 404 | Not one of the caller's photos | Re-upload |
| `DISPUTE_OPEN` | 409 | A dispute is already open on the trade / review / appointment (R11) | Open the existing one |
| `DISPUTE_WINDOW_CLOSED` | 409 | Past `dispute.window_days` = 7 (D6), or the trade is not ACCEPTED/COMPLETED/CANCELLED | "Đã quá hạn khiếu nại" |
| `DISPUTE_STATUS_CONFLICT` | 409 | The step does not fit the dispute status (withdraw not OPEN, evidence after resolution, a proposal waits) | Reload |
| `DISPUTE_NOT_FOUND` | 404 | Unknown, or the caller is not a party | Back to the list |
| `INVALID_DISPUTE_ACTION` | 422 | REFUND with RELEASE, or an action that does not fit the type (R19) | Fix the choice |
| `PAYMENT_ALREADY_RELEASED` | 409 | REFUND after the money was released (UC-AD-06 E3) | Explain; choose another action |
| `SANCTION_NOT_FOUND` | 404 | Unknown, someone else's, or not the sanction the appeal token names | — |
| `SANCTION_ALREADY_ACTIVE` | 409 | The user already has an ACTIVE suspension or ban (R8) | Lift it first or keep it |
| `SANCTION_STATUS_CONFLICT` | 409 | Lift or appeal a sanction that is not ACTIVE (R23) | Reload |
| `ADMIN_TARGET_FORBIDDEN` | 403 | Sanctioning a staff account or oneself (BR-15) | Explain |
| `APPEAL_EXISTS` | 409 | A second appeal of the same sanction | Show the first appeal's status |
| `APPEAL_WINDOW_CLOSED` | 409 | After `appeal.window_days` = 14 | "Đã quá hạn kháng nghị" |
| `APPEAL_STATUS_CONFLICT`, `REPORT_STATUS_CONFLICT` | 409 | The step does not fit the status (claim a taken item, decide one not mine) | Reload the queue |
| `SAME_OPERATOR_FORBIDDEN` | 403 | The issuer reviews the appeal; the proposer or a party approves money; a moderator who is a party claims a dispute | Hand over to someone else |
| `REASON_REQUIRED` | 400 | A decision, lift or rejection without a reason | Error under the field |
| `INVALID_REPORT_ACTION` | 422 | The action does not fit the target (R5: REMOVE_LISTING only on listings, HIDE_REVIEW only on reviews) | Fix the choice |
| `VALIDATION_FAILED` | 400 | Bad body; `errors[durationDays]` for a length other than 1/7/30 or a misplaced one (R24) | Field errors |
| `VERSION_CONFLICT` | 409 | Stale `version`; body has `currentVersion` | Reload, decide again |

## Endpoints

| # | Method and path | Who | Success | FR / screen |
|---|---|---|---|---|
| 1 | `GET /api/v1/report-reasons?targetType=` | user | 200 list | FR-MD-01, A34 |
| 2 | `POST /api/v1/reports` | user | 201 | FR-MD-01, A34 |
| 3 | `GET /api/v1/reports/mine` | user | 200 page | FR-MD-01 |
| 4 | `POST /api/v1/evidence-images/upload-url` | user | 200 ticket | FR-MD-01, D9 |
| 5 | `POST /api/v1/evidence-images/{imageId}/complete` | user | 200 READY | D9, NFR-31 |
| 6 | `GET /api/v1/evidence-images/{imageId}` | user | 200 | D9 |
| 7 | `POST /api/v1/disputes` | user | 201 | FR-MD-03, A35 |
| 8 | `GET /api/v1/disputes` | user | 200 page | FR-MD-03 |
| 9 | `GET /api/v1/disputes/{disputeId}` | party | 200 | FR-MD-03 |
| 10 | `POST /api/v1/disputes/{disputeId}/evidence` | party | 201 | FR-MD-03 |
| 11 | `POST /api/v1/disputes/{disputeId}/withdraw` | raiser | 200 | tab:sm-moderation |
| 12 | `GET /api/v1/sanctions/mine` | user | 200 list | FR-MD-05, A36 |
| 13 | `GET /api/v1/sanctions/{sanctionId}` | user **or appeal token** | 200 | FR-MD-06, A36 |
| 14 | `POST /api/v1/sanctions/{sanctionId}/appeal` | user **or appeal token** | 201 | FR-MD-06, A36 |
| 15 | `GET /api/v1/admin/reports` | REPORTS_MANAGE | 200 page | FR-MD-02, W03 |
| 16 | `GET /api/v1/admin/reports/{reportId}` | REPORTS_MANAGE | 200 | W03 |
| 17 | `POST /api/v1/admin/reports/{reportId}/claim` | REPORTS_MANAGE | 200 | W03 |
| 18 | `POST /api/v1/admin/reports/{reportId}/reassign` | REPORTS_MANAGE | 200 | W03 |
| 19 | `POST /api/v1/admin/reports/{reportId}/decision` | REPORTS_MANAGE | 200 | W03 |
| 20 | `POST /api/v1/admin/reports/bulk-decision` | REPORTS_MANAGE | 200 list | UC-AD-02 A1 |
| 21 | `POST /api/v1/admin/sanctions` | SANCTIONS_MANAGE | 201 | FR-MD-05, W06 |
| 22 | `GET /api/v1/admin/sanctions` | SANCTIONS_MANAGE | 200 page | W06 |
| 23 | `POST /api/v1/admin/sanctions/{sanctionId}/lift` | SANCTIONS_MANAGE | 200 | W06 |
| 24 | `GET /api/v1/admin/appeals` | SANCTIONS_MANAGE | 200 page | FR-MD-06, W06 |
| 25 | `GET /api/v1/admin/appeals/{appealId}` | SANCTIONS_MANAGE | 200 | W06 |
| 26 | `POST /api/v1/admin/appeals/{appealId}/claim` | SANCTIONS_MANAGE | 200 | UC-AD-05 |
| 27 | `POST /api/v1/admin/appeals/{appealId}/decision` | SANCTIONS_MANAGE | 200 | UC-AD-05 |
| 28 | `GET /api/v1/admin/disputes` | DISPUTES_DECIDE or DISPUTES_APPROVE_MONEY | 200 page | FR-MD-04, W07 |
| 29 | `GET /api/v1/admin/disputes/{disputeId}` | DISPUTES_DECIDE or DISPUTES_APPROVE_MONEY | 200 | W07 |
| 30 | `GET /api/v1/admin/disputes/{disputeId}/transcript` | DISPUTES_DECIDE | 200 list (audited) | UC-AD-06 |
| 31 | `POST /api/v1/admin/disputes/{disputeId}/claim` | DISPUTES_DECIDE | 200 | W07 |
| 32 | `POST /api/v1/admin/disputes/{disputeId}/evidence` | DISPUTES_DECIDE | 200 | W07 |
| 33 | `POST /api/v1/admin/disputes/{disputeId}/resolution` | DISPUTES_DECIDE | 200 | FR-MD-07 |
| 34 | `POST /api/v1/admin/disputes/{disputeId}/approve` | DISPUTES_APPROVE_MONEY | 200 | D7 |
| 35 | `POST /api/v1/admin/disputes/{disputeId}/reject-proposal` | DISPUTES_APPROVE_MONEY | 200 | UC-AD-06 A4 |
| 36 | `GET /api/v1/admin/users/{userId}/360` | USER_360_VIEW | 200 (audited) | FR-MD-09, W05 |

Permissions follow `tab:perm-admin`: MODERATOR and SUPER_ADMIN have W03, W05, W06 and W07; FINANCE has the W07 money actions and reads W07 to take them; SUPPORT has none of these.

## Business flows per screen

### FM1. Report something (UC-SP-01, A34, from A10 / A11 / A18 / A31)

| Step | Screen / action | API | Success | Errors and UI |
|---|---|---|---|---|
| 1 | "Báo cáo" on a listing (A10 `actions.report`), a profile (A11), a message (A18 long press) or a review | `GET /report-reasons?targetType=LISTING\|USER\|MESSAGE\|REVIEW` | Radio list of `{id, code, label}` | — |
| 2 | Optional photos (≤ 3): pick, then for each | `POST /evidence-images/upload-url` `{contentType, sizeBytes}` → `PUT uploadUrl` with `Content-Type` → `POST /evidence-images/{imageId}/complete` | `status: READY` | `400 INVALID_IMAGE`: "Ảnh không hợp lệ", retry |
| 3 | Reason, description ≤ 500, "Gửi" | `POST /reports` `{targetType, targetId, reasonId, description?, evidenceImageIds?}` | `201` `{id, status: OPEN, …}` → toast "Đã gửi báo cáo" | `409 REPORT_DUPLICATE`, `429 RATE_LIMITED` (`Retry-After`), `422 SELF_REPORT_NOT_ALLOWED`, `404 *_NOT_FOUND`, `422 IMAGE_INVALID` |
| 4 | "Báo cáo của tôi" | `GET /reports/mine` | Status OPEN / IN_REVIEW / UPHELD / DISMISSED only | — |
| 5 | Later | push `REPORT_RESULT` | "Báo cáo của bạn đã được xử lý: …" | — |

`targetId` is the listing, user or review UUID, or the **number** of the chat message (`messageId`). The reported user is never told who reported (R3).

### FM2. Report a problem with a trade, a review or a no-show (UC-SP-02, UC-SP-03, A35)

| Step | Screen / action | API | Success | Errors and UI |
|---|---|---|---|---|
| 1 | A22 shows "Báo cáo vấn đề" when `actions` has `REPORT_PROBLEM`; A26/A31 "Khiếu nại đánh giá" on a review about me; A22 "Tôi không vắng mặt" on a no-show reported against me | — | Open A35 with the type | — |
| 2 | Reason code, description ≤ 1000, ≤ 3 photos (FM1 step 2) | `POST /disputes` `{type, transactionId \| reviewId \| appointmentId, reasonCode, description, evidenceImageIds?}` | `201` OPEN. TRANSACTION/PAYMENT on an ACCEPTED trade: the trade is **held** (no confirm, cancel or release) | `409 DISPUTE_OPEN`, `409 DISPUTE_WINDOW_CLOSED`, `404` not a party, `400 VALIDATION_FAILED` (PAYMENT without a payment) |
| 3 | Dispute detail | `GET /disputes/{id}` | Status, my evidence, the result when resolved | `404 DISPUTE_NOT_FOUND` |
| 4 | "Bổ sung bằng chứng" | `POST /disputes/{id}/evidence` `{text?, imageIds?}` | `201` | `409 DISPUTE_STATUS_CONFLICT` |
| 5 | "Rút khiếu nại" (only the one who raised it, only OPEN) | `POST /disputes/{id}/withdraw` | `WITHDRAWN`; the trade resumes. A withdrawn NO_SHOW dispute confirms the no-show | `409 DISPUTE_STATUS_CONFLICT` |
| 6 | Updates | push `DISPUTE_UPDATE` (other party on open/withdraw, both on resolve) | Opens the dispute | — |

Who may open: TRANSACTION/PAYMENT a party of the trade; REVIEW the person reviewed, against the reviewer, within 7 days of publication; NO_SHOW the person reported absent, before the contest deadline (D5).

### FM3. Sanction notice and appeal (UC-SP-04, A36)

| Step | Screen / action | API | Success | Errors and UI |
|---|---|---|---|---|
| 1 | Sign-in | `POST /auth/login` | — | `403 ACCOUNT_SUSPENDED` / `ACCOUNT_BANNED` with `reason`, `sanctionId`, `suspendedUntil` (suspension), `appealDeadline`, and while before the deadline `appealToken`, `appealTokenExpiresAt` (30 min) |
| 2 | A36 "Tài khoản bị hạn chế" | `GET /sanctions/{sanctionId}` with `Authorization: Bearer <appealToken>` | Type, reason, start/end, `appealDeadline`, `appealStatus` | `404 SANCTION_NOT_FOUND` |
| 3 | "Kháng nghị", statement ≤ 1000 | `POST /sanctions/{sanctionId}/appeal` `{statement}` | `201` SUBMITTED; "Chúng tôi sẽ xem xét" | `409 APPEAL_EXISTS`, `409 APPEAL_WINDOW_CLOSED`, `409 SANCTION_STATUS_CONFLICT` |
| 4 | Result | push `APPEAL_RESULT`, and `SANCTION_LIFTED` when lifted | Sign in again | — |

The appeal token opens **only** steps 2–3 for the named sanction; any other endpoint answers 403. A signed-in user (WARNING) uses the normal token and `GET /sanctions/mine`; a warning is also pushed as `SANCTION_WARNING`.

```mermaid
sequenceDiagram
  participant App as A02/A36
  participant Auth as /auth
  participant S as /sanctions
  App->>Auth: login
  Auth-->>App: 403 ACCOUNT_SUSPENDED {sanctionId, appealDeadline, appealToken}
  App->>S: GET /sanctions/{id} (appeal token)
  S-->>App: 200 sanction
  App->>S: POST /sanctions/{id}/appeal {statement}
  S-->>App: 201 SUBMITTED
```

### FW3. Report queue (UC-AD-02, W03; MODERATOR)

| Step | Screen / action | API | Success | Errors and UI |
|---|---|---|---|---|
| 1 | Queue, oldest first; filters status, target type, reason, assignee | `GET /admin/reports?status=OPEN` | Rows with reporter, target user, reason, `version` | — |
| 2 | "Nhận xử lý" | `POST /admin/reports/{id}/claim` `{version}` | IN_REVIEW, assigned to me | `409 REPORT_STATUS_CONFLICT` (someone took it), `409 VERSION_CONFLICT` |
| 3 | Detail | `GET /admin/reports/{id}` | Snapshot at report time, photos, other reports on the target, the target user's sanctions and reputation; link to W05 | — |
| 4 | Decide: UPHELD + action (NONE, REMOVE_LISTING, HIDE_REVIEW, WARN, SUSPEND `durationDays` 1/7/30, BAN) or DISMISSED, with a reason | `POST /admin/reports/{id}/decision` `{version, outcome, action?, durationDays?, reason}` | UPHELD/DISMISSED; the action is applied, the reporter notified, one audit row | `400 VALIDATION_FAILED`/`REASON_REQUIRED`, `403 ADMIN_TARGET_FORBIDDEN`, `409 SANCTION_ALREADY_ACTIVE`, `422 INVALID_REPORT_ACTION` |
| 5 | Several reports of one target (A1) | `POST /admin/reports/bulk-decision` `{reports:[{id, version}], outcome, action?, durationDays?, reason}` | The action runs once; one audit row per report | as step 4 |
| — | Hand over (A3) | `POST /admin/reports/{id}/reassign` `{version, assigneeId, reason?}` | — | — |

### FW5. User 360 (UC-AD-07, W05; MODERATOR)

`GET /admin/users?query=` finds the account (see [`identity-api.md`](identity-api.md)); `GET /admin/users/{id}/360` returns `{profile, reputation, sanctions, reportsFiled, reportsAbout, transactions, disputes, areaVerifications[{…, latitude, longitude, signals[]}]}`. Coordinates are null after the 90-day purge (BR-05). Each opening writes `USER_360_VIEWED`.

### FW6. Sanctions and appeals (UC-AD-04, UC-AD-05, W06; MODERATOR)

| Step | Screen / action | API | Success | Errors and UI |
|---|---|---|---|---|
| 1 | "Xử phạt" from W05 or W03 | `POST /admin/sanctions` `{userId, type, durationDays?, reason, reportId?}` | `201`; SUSPENSION/BAN end every session at once | `403 ADMIN_TARGET_FORBIDDEN`, `409 SANCTION_ALREADY_ACTIVE`, `400 VALIDATION_FAILED` |
| 2 | List | `GET /admin/sanctions?status=&userId=` | Newest first | — |
| 3 | "Gỡ xử phạt" | `POST /admin/sanctions/{id}/lift` `{reason}` | LIFTED; the account is ACTIVE | `409 SANCTION_STATUS_CONFLICT` |
| 4 | Appeals queue | `GET /admin/appeals?status=SUBMITTED` | Oldest first | — |
| 5 | "Nhận xem xét" (not the issuer) | `POST /admin/appeals/{id}/claim` `{version}` | IN_REVIEW | `403 SAME_OPERATOR_FORBIDDEN` |
| 6 | Decide | `POST /admin/appeals/{id}/decision` `{version, outcome: SANCTION_UPHELD \| SANCTION_LIFTED, note}` | LIFTED restores the account; the user is notified | `400 REASON_REQUIRED` |

### FW7. Disputes with two-person approval (UC-AD-06, W07; MODERATOR, FINANCE)

| Step | Screen / action | API | Success | Errors and UI |
|---|---|---|---|---|
| 1 | Queue: undecided PAYMENT disputes with held money first, then oldest (R30) | `GET /admin/disputes?status=&type=` | Rows with `version` | — |
| 2 | "Nhận xử lý" | `POST /admin/disputes/{id}/claim` `{version}` | IN_REVIEW | `403 SAME_OPERATOR_FORBIDDEN` (a party) |
| 3 | Detail and chat | `GET /admin/disputes/{id}`, `GET /admin/disputes/{id}/transcript` (audited) | Both parties' evidence, trade, payment, proposal | — |
| 4 | Own evidence | `POST /admin/disputes/{id}/evidence` `{text?, imageIds?}` | — | — |
| 5 | Decide UPHELD/REJECTED with actions (REFUND, RELEASE, RESTORE_SCORE, HIDE_REVIEW, APPLY_PENALTY) and a note | `POST /admin/disputes/{id}/resolution` `{version, outcome, actions, note}` | Without REFUND/RELEASE: RESOLVED_* now. With one: stays IN_REVIEW with `proposal` | `422 INVALID_DISPUTE_ACTION`, `409 PAYMENT_ALREADY_RELEASED` |
| 6 | Finance queue | `GET /admin/disputes?awaitingApproval=true` (FINANCE) | Proposals waiting | — |
| 7 | "Duyệt" / "Từ chối" | `POST /admin/disputes/{id}/approve` `{version}` / `reject-proposal` `{version, reason}` | Approve: the money action runs, RESOLVED_*. Reject: back to IN_REVIEW without proposal | `403 SAME_OPERATOR_FORBIDDEN` (proposer or party), `409 PAYMENT_ALREADY_RELEASED` |

```mermaid
sequenceDiagram
  participant M as Moderator (W07)
  participant F as Finance (W07)
  participant D as /admin/disputes
  M->>D: claim {version}
  M->>D: resolution {UPHELD, [REFUND], note}
  D-->>M: IN_REVIEW + proposal
  F->>D: GET ?awaitingApproval=true
  F->>D: approve {version}
  D-->>F: RESOLVED_UPHELD (trade cancelled / refund requested)
```

Effects of the actions: REFUND on an ACCEPTED trade cancels it (Payment refunds a held payment); after completion it asks Payment for a `DISPUTE_UPHELD` refund. RELEASE on an ACCEPTED trade completes it. Without a money action an ACCEPTED trade resumes. RESTORE_SCORE reverses the no-show or late-cancel penalty; HIDE_REVIEW hides the review; APPLY_PENALTY gives the other party a WARNING (R29). Reputation is unfrozen in every case.

## Response shapes

| Name | Fields |
|---|---|
| `MyReportView` | `id, targetType, targetId, reasonCode, status, createdAt, handledAt` |
| `QueueItem` (W03 row) | `id, targetType, targetId, targetUserId, targetUserName, reporterId, reporterName, reasonCode, reasonLabel, description, status, assignedTo, createdAt, version` |
| `ReportDetail` | `report, targetSnapshot, evidenceUrls[], handledBy, actionTaken, resolutionNote, handledAt, penaltyApplied, otherReportsOnTarget[], targetUserSanctions[], targetUserReputation` |
| `SanctionView` | `id, userId, type, durationDays, reason, reportId, issuedBy, status, startsAt, endsAt, liftedAt, liftReason, appealDeadline, appealStatus` |
| `AdminSanctionView` (W06 row) | `id, userId, userName, type, durationDays, reason, reportId, issuedBy, issuedByName, status, startsAt, endsAt, liftedAt, liftReason, appealDeadline, appealStatus` |
| `AppealView` / `AppealDetail` | `id, sanctionId, userId, userName, statement, status, reviewedBy, decisionNote, createdAt, decidedAt, version` / `{appeal, sanction}` |
| `PartyDisputeView` | `id, type, transactionId, reviewId, appointmentId, raisedBy, againstUserId, reasonCode, description, status, resolutionActions[], resolutionNote, createdAt, resolvedAt, withdrawnAt, myEvidence[]` |
| `AdminDisputeView` | the above plus `raisedByName, againstUserName, paymentId, assignedTo, proposal{outcome, actions, note, proposedBy, proposedAt}, resolvedBy, approvedBy, reputationReversed, version, transaction, payment, evidence[]` |
| `UploadTicket` / `EvidenceImageView` | `imageId, uploadUrl, uploadMethod (PUT), contentType, expiresAt, maxSizeBytes` / `imageId, status, rejectReason, url` |

## Audit actions written by this module

`REPORT_CLAIMED`, `REPORT_REASSIGNED`, `REPORT_UPHELD`, `REPORT_DISMISSED`, `USER_WARNED`, `USER_SUSPENDED`, `USER_BANNED`, `SANCTION_LIFTED`, `APPEAL_CLAIMED`, `APPEAL_DECIDED`, `DISPUTE_CLAIMED`, `DISPUTE_EVIDENCE_ADDED`, `DISPUTE_PROPOSED`, `DISPUTE_RESOLVED`, `DISPUTE_PROPOSAL_APPROVED`, `DISPUTE_PROPOSAL_REJECTED`, `USER_360_VIEWED`, `DISPUTE_TRANSCRIPT_VIEWED`. Search them on W15 (`GET /admin/audit-log?action=`).

## Module API for other modules

| Kind | Name | Used by |
|---|---|---|
| Events | `ReportCreated`, `ReportUpheld`, `ReportDismissed`, `SanctionIssued`, `AppealDecided`, `DisputeOpened`, `DisputeResolved`, `DisputeWithdrawn` | chat notifications (NT-W4), reputation |
| SPI implemented by chat | `moderation.ReportedMessages`, `moderation.TradeTranscripts` | report snapshots, W07 transcript |
| Implements | `identity.SanctionDetails` (sign-in refusal), `identity.StatisticsSource` (REPORTS on W02) | identity |
| Uses | `identity.AccountSanctions`, `listing.ListingModeration`, `reputation.ReviewModeration`, `reputation.ModerationPenalties`, `transaction.TransactionHold`, `payment.RefundRequests`, `areaverification.VerificationHistory` | — |

## Runtime parameters

| Key (`app_parameters`) | Default | Meaning |
|---|---|---|
| `report.max_per_day` | 10 | Reports per user per rolling 24 h |
| `report.duplicate_window_hours` | 24 | Same reporter, same target |
| `appeal.window_days` | 14 | From the sanction start |
| `dispute.window_days` | 7 | After COMPLETED / CANCELLED, or a review's publication |
| `image.max_bytes` | 5 242 880 | Evidence photo size |
| `upload.orphan_ttl_hours` | 24 | Unattached evidence photos are deleted by the hourly job |

Jobs: sanction expiry every 5 minutes; orphan evidence photos hourly at minute 17.

## Waits for other modules

None open. Rows closed by this module: CH-W2, CH-W3, LS-W8 (Report), LS-W9, MD-W2, MD-W3, NT-W4, TX-W1, TX-W2, TX-W3, PM-W1, AD-W1 (see the register in the project status).

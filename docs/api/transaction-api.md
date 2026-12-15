# Transaction API contract

This is the contract of the `transaction` module (SRS 3.6, FR-TX; UC-TX-01..11, UC-LS-05; jobs UC-SY-02/03/06). There is no money in this module; payments are in the `payment` module (`docs/plans/payment-plan.md`). The plan, SRS readings and decisions (DEC-TX-1..22) are in [`../plans/transaction-plan.md`](../plans/transaction-plan.md).

## Scope

| Implemented (R1) | FR / UC |
|---|---|
| Offer, or ask for a free item at price 0 | FR-TX-01, UC-TX-01 |
| Accept or reject; at most one ACCEPTED per listing; the other offers are rejected | FR-TX-03, FR-TX-06, UC-TX-03 |
| Withdraw an offer | FR-TX-04, UC-TX-04 |
| Reserve the listing for a chat partner | FR-TX-05, UC-TX-05 |
| Mark sold to a chat partner, and the buyer's 72-hour deny window | FR-LS-09 (a), UC-LS-05 |
| Meetings: propose, confirm, decline, reschedule, cancel, reminder | FR-TX-07, UC-TX-06, UC-SY-06 |
| Two-sided confirmation, auto-completion 72 hours after the first one | FR-TX-08, UC-TX-07, UC-TX-08, UC-SY-03 |
| Cancel an ACCEPTED transaction, late cancellation within 2 hours of a confirmed meeting | FR-TX-10, UC-TX-09 |
| No-show report, 48-hour contest, confirmation | FR-TX-11, UC-TX-10 |
| Expiry of offers (48 h) and of ACCEPTED transactions (7 days) | FR-TX-12, UC-SY-02 |
| One transition point with `version` and `Idempotency-Key`; append-only history | FR-TX-13 |
| Purchases and sales history | FR-TX-14, UC-TX-11 |
| A sanction cancels the user's open transactions without penalising the partner | FR-TX-15 |

| Not implemented | Why |
|---|---|
| Counter-offer (FR-TX-02) | W / R2 |
| Report a problem with the item (FR-TX-09) | Opens a dispute, which belongs to Moderation (TX-W1). The transaction already has `onHold` |
| Choosing the payment method, Safe Payment | Payment module. `paymentMethod` is `CASH` and `paymentStatus` `NONE` until then |

## Conventions

| Topic | Rule |
|---|---|
| Base path | `/api/v1` |
| Authentication | Every endpoint needs `Authorization: Bearer <accessToken>` (role USER). See [`identity-api.md`](identity-api.md#conventions) |
| Errors | RFC 9457 `application/problem+json`; branch on `code`, never on `detail` |
| Idempotency | Every `POST` command needs `Idempotency-Key: <UUID>`. The same key and body replay the stored answer (`Idempotent-Replayed: true`); the same key with another body is `409 IDEMPOTENCY_CONFLICT` |
| Optimistic lock | Transaction commands carry the `version` from the last A22 read. A stale one is `409 VERSION_CONFLICT`: read the detail again and show the new state |
| Trading gate | Offer, reserve and mark sold need an open gate (`403 TRADING_GATE_FAILED` with `reasons[]`; see `GET /users/me/trading-gate`) and the listing within the user's range (`403 OUT_OF_RANGE`) |
| Unknown or foreign resources | A transaction or appointment that is not yours is `404` |
| Pagination | `GET /transactions` uses `?cursor=&limit=` (default 20, at most 100) and answers `{items, nextCursor, hasMore}` |
| Time | ISO-8601 UTC instants. Money is a whole number of VND |
| Concurrency | Two sellers' devices accepting at once: one wins, the other gets `409 LISTING_ALREADY_RESERVED` at once (DEC-TX-22) |

## State machines

Transaction (`tab:sm-tx`): `OFFERED → ACCEPTED | REJECTED | WITHDRAWN | EXPIRED`; `ACCEPTED → COMPLETED | CANCELLED | EXPIRED`. COMPLETED, REJECTED, WITHDRAWN, EXPIRED and CANCELLED are final. `onHold = true` (contested no-show, later a dispute) freezes every command on an ACCEPTED transaction (`409 DISPUTE_OPEN`).

Appointment (`tab:sm-appt`, C-15) has these transitions. Only one appointment per transaction can be live (`PROPOSED` or `CONFIRMED`).

- `PROPOSED → CONFIRMED | DECLINED | SUPERSEDED | CANCELLED`
- `CONFIRMED → SUPERSEDED | DONE | CANCELLED | NO_SHOW_REPORTED`
- `NO_SHOW_REPORTED → NO_SHOW_CONFIRMED | DISPUTED`

The `actions` array of the detail lists what the caller may send now: `ACCEPT`, `REJECT`, `WITHDRAW`, `CONFIRM_HANDOVER`, `CONFIRM_RECEIPT`, `MARK_SOLD`, `DENY_SALE`, `CANCEL`, `PROPOSE_APPOINTMENT`. Show only these buttons; the server still checks every command.

## Endpoint summary

| # | Method and path | Success | FR / UC / screen |
|---|---|---|---|
| 1 | `POST /transactions` | 201 | FR-TX-01, UC-TX-01, A20 |
| 2 | `GET /transactions?role=&status=&cursor=&limit=` | 200 | FR-TX-14, UC-TX-11, A21 |
| 3 | `GET /transactions/{id}` | 200 | A22 |
| 4 | `POST /transactions/{id}/accept` `{version}` | 200 | FR-TX-03, FR-TX-06 |
| 5 | `POST /transactions/{id}/reject` `{version, reason?}` | 200 | FR-TX-03 |
| 6 | `POST /transactions/{id}/withdraw` `{version}` | 200 | FR-TX-04 |
| 7 | `POST /transactions/reservations` `{listingId, buyerId, price?}` | 201 | FR-TX-05, A18 |
| 8 | `POST /transactions/mark-sold` `{listingId, buyerId?, price?}` | 201 new, 200 existing ACCEPTED | UC-LS-05, A15/A18 |
| 9 | `POST /transactions/{id}/deny-sale` `{version}` | 200 | UC-LS-05 A3 |
| 10 | `POST /transactions/{id}/confirm-handover` `{version}` | 200 | FR-TX-08, UC-TX-07 |
| 11 | `POST /transactions/{id}/confirm-receipt` `{version}` | 200 | FR-TX-08, UC-TX-08 |
| 12 | `POST /transactions/{id}/cancel` `{version, reasonCode, note?}` | 200 | FR-TX-10, UC-TX-09 |
| 13 | `POST /transactions/{id}/appointments` `{meetAt, placeName, point?, note?}` | 201 | FR-TX-07, UC-TX-06, A19 |
| 14 | `POST /appointments/{id}/confirm` | 200 | FR-TX-07 |
| 15 | `POST /appointments/{id}/decline` | 200 | FR-TX-07 |
| 16 | `POST /appointments/{id}/reschedule` `{meetAt, placeName, point?, note?}` | 201 | FR-TX-07 |
| 17 | `POST /appointments/{id}/cancel` | 200 | FR-TX-07 |
| 18 | `POST /appointments/{id}/report-no-show` | 200 | FR-TX-11, UC-TX-10 |
| 19 | *removed 2026-12-06*: contest with `POST /disputes` `{type: "NO_SHOW", appointmentId}` ([moderation-api.md](moderation-api.md) FM2) | — | FR-TX-11 |

## Business flows per screen

### FT1. Make an offer (UC-TX-01; A10 "Đề nghị" → A20)

1. A10 shows the Offer button when `actions` of the listing detail allows it (listing ACTIVE, not own, gate open, in range).
2. A20: price field. If the listing does not accept offers the price must equal the list price; a free item (price 0) sends 0 ("Xin nhận"). Optional note, at most 300 characters.
3. `POST /transactions` with a new `Idempotency-Key`. `201` returns the A22 detail; the transaction is OFFERED for 48 hours (`expiresAt`).
4. The server opens the (listing, buyer) conversation if needed and posts a SYSTEM message; the seller gets an `OFFER_RECEIVED` notification.
5. Errors: `409 OFFER_ALREADY_OPEN` (carries `transactionId`: open that A22 instead), `409 LISTING_NOT_AVAILABLE`, `422 INVALID_OFFER_PRICE` (carries `listPrice`), `422 SELF_ACTION_NOT_ALLOWED`, `403 TRADING_GATE_FAILED`, `403 OUT_OF_RANGE`, `403 CONTACT_NOT_ALLOWED`.

### FT2. Seller answers offers (UC-TX-03, UC-TX-04; A22 from a notification, A15 "Đề nghị")

1. `GET /transactions?role=SELLER&status=OFFERED` lists open offers; A15 shows the count from the listing.
2. Accept: `POST /transactions/{id}/accept {version}`. The listing becomes RESERVED, every other open offer REJECTED (their buyers are notified).
3. Reject: `POST .../reject {version, reason?}`. The buyer may withdraw with `POST .../withdraw` while it is OFFERED.
4. Errors: `409 LISTING_ALREADY_RESERVED`, `409 TRANSACTION_NOT_OFFERED` (expired or answered meanwhile), `409 VERSION_CONFLICT`.

### FT3. Reserve or mark sold from the chat (UC-TX-05, UC-LS-05; A18 menu, A15)

1. Reserve: `POST /transactions/reservations {listingId, buyerId}` (the buyer must be a chat partner on this listing: `422 NOT_A_CHAT_PARTNER`). Answer 201: ACCEPTED, listing RESERVED.
2. Mark sold: `POST /transactions/mark-sold {listingId, buyerId?}`. With an ACCEPTED transaction (branch A) `buyerId` may be omitted and the answer is 200. Without one (branch B) the answer is 201, the listing is SOLD and the buyer may deny for 72 hours.
3. The buyer sees `DENY_SALE` in `actions` and may `POST /transactions/{id}/deny-sale`: the transaction is CANCELLED (`BUYER_DENIED`) and the listing back to ACTIVE. After 72 hours: `409 SALE_DENY_WINDOW_CLOSED`.

### FT4. Meeting (UC-TX-06; A19, A22)

1. Either party can call `POST /transactions/{id}/appointments {meetAt, placeName, point?, note?}` for an ACCEPTED trade. Choose a future time and a place name of at most 100 characters. This replaces any live appointment.
2. The other party can call `POST /appointments/{id}/confirm` or `/decline`. The proposer gets `403 ACCESS_DENIED` for these.
3. To change a specific PROPOSED or CONFIRMED appointment, send the same fields to `POST /appointments/{id}/reschedule`. Both replacement paths mark the old appointment SUPERSEDED and return a new PROPOSED appointment (201). Use the new ID for confirmation by the other party. Rescheduling a non-live ID returns `409 INVALID_APPOINTMENT_STATE`. Refresh `GET /transactions/{id}` to show both parties the updated time and place.
4. Both parties get a reminder 60 minutes before a CONFIRMED meeting (UC-SY-06).
5. The point is shown only to the two parties (BR-05).

### FT5. Complete (UC-TX-07, UC-TX-08; A22)

1. Seller: `POST .../confirm-handover`; buyer: `POST .../confirm-receipt`. Repeating one changes nothing.
2. The second confirmation completes the transaction; the listing becomes SOLD.
3. After the first confirmation, `autoCompleteAt` shows when the system completes it (72 hours, UC-SY-03, `autoConfirmed: true`).
4. Errors: `409 TRANSACTION_NOT_ACCEPTED`, `409 DISPUTE_OPEN` (on hold), `403 ACCESS_DENIED` (wrong side).

### FT6. Cancel (UC-TX-09; A22)

1. Allowed while ACCEPTED and nobody has confirmed (`CANCEL` in `actions`). After a confirmation: `409 CONFIRMATION_RECORDED`; the other side reports a problem instead (Moderation, R1 later).
2. `POST .../cancel {version, reasonCode, note?}` with `reasonCode` one of `CHANGED_MIND`, `ITEM_UNAVAILABLE`, `PRICE_DISAGREEMENT`, `COUNTERPART_NO_SHOW`, `OTHER` (`BUYER_DENIED` is reserved for FT3: 400).
3. The listing goes back to ACTIVE. Within 2 hours of a CONFIRMED meeting the detail shows `lateCancellation: true` (a reputation penalty when Reputation ships, TX-W4).

### FT7. No-show (UC-TX-10; A22)

1. From 30 minutes after a CONFIRMED meeting either party may `POST /appointments/{id}/report-no-show`. Before that: `409 INVALID_APPOINTMENT_STATE`.
2. The other party has 48 hours (`contestDeadlineAt`) to contest by opening a NO_SHOW dispute: `POST /disputes` `{type: "NO_SHOW", appointmentId, reasonCode, description}` ([moderation-api.md](moderation-api.md) FM2). The appointment becomes DISPUTED and the transaction is held (`onHold: true`) until Moderation decides: REJECTED confirms the no-show, UPHELD (or RESTORE_SCORE) keeps the absent party's score; withdrawing the dispute confirms it.
3. If nobody contests, the job confirms the no-show (NO_SHOW_CONFIRMED, event `NoShowConfirmed`).

### FT8. History (UC-TX-11; A21)

`GET /transactions?role=BUYER|SELLER&status=...&cursor=` lists the caller's transactions newest first with the listing title and cover, the counterpart, status, price and payment fields. Tabs "Đang mua" / "Đang bán" use `role`; filters use repeated `status`.

### FT9. Detail (A22)

`GET /transactions/{id}` returns `summary`, `listPrice`, the confirmation timestamps, `autoCompleteAt`, cancellation fields, `onHold`, `version`, `appointments` (newest first), `timeline` (history, oldest first: `fromStatus`, `toStatus`, `action`, `price`, `actorId`, `actorType` USER/SYSTEM/ADMIN, `reason`, `createdAt`) and `actions`.

## Check-in GPS (W09-A and W09-C)

1. With a confirmed appointment on an accepted, unheld trade, call `POST /appointments/{id}/check-ins/nonce` to receive `{nonce, expiresAt}`. Both calls require the usual authentication and idempotency header, plus active precise-location consent. A new nonce replaces the previous one for the same person and appointment. It expires after two minutes or when the check-in window closes, whichever comes first.
2. Capture a fresh fix and call `POST /appointments/{id}/check-ins` with `{nonce, point: {latitude, longitude}, accuracyMeters, fixTime}`. Use an ISO-8601 instant for `fixTime` and an accuracy greater than zero and at most 100 m.
3. The response is `200 {appointmentId, recordedAt}`. Keep the same idempotency key and identical body when retrying the same request after a timeout. A successful check-in consumes its nonce atomically with storage. For a new check-in, issue a new nonce and use new idempotency keys.

The server opens check-in 30 minutes before `meetAt` and closes it at the no-show grace deadline (30 minutes after `meetAt` by default). The opening instant is included and the deadline is excluded. The server timestamp and the device fix timestamp must both be within the window. The device fix may be at most 60 seconds old and at most 5 seconds ahead of server time.

| HTTP | Code | Client action |
|---|---|---|
| 400 | `VALIDATION_FAILED` | Supply a complete request. Ask for a more accurate fix if the reported accuracy exceeds 100 m. |
| 403 | `LOCATION_CONSENT_REQUIRED` | Show location consent before collecting a fix. |
| 404 | `APPOINTMENT_NOT_FOUND` | Refresh the user's appointment. Only the two trading parties may check in. |
| 409 | `INVALID_APPOINTMENT_STATE`, `TRANSACTION_NOT_ACCEPTED` | Refresh the transaction and appointment states. |
| 409 | `CHECK_IN_WINDOW_CLOSED` | Use `opensAt` and `closesAt` to show the allowed window. |
| 409 | `CHECK_IN_NONCE_INVALID` | Request a new nonce. The code covers expired, replaced, already used and unmatched nonces. |
| 422 | `CHECK_IN_FIX_STALE` | Obtain a new fix and send a new idempotency key. The rejected fix does not consume a still-valid nonce. |

Flyway V24 stores at most one accepted fix per participant and appointment. The row contains IDs, the exact point, accuracy, fix time and server receipt time. Backend processing can use these fields. App responses expose the receipt to the submitting participant and omit precise GPS fixes. A scheduled job clears expired nonces and deletes fixes at the `location.retention_days` cutoff (90 days by default). Account deletion removes that account's check-in rows and nonces.

The receipt confirms a fresh location submission. To see the latest combined result, use the status endpoint below.

## Check-in near the meeting point (W10-A)

Either trading party can call `GET /appointments/{id}/check-ins/status` with their access token. The appointment must be confirmed and the transaction must be accepted and free of holds. The response is `200 {appointmentId, status}`.

| Status | Meaning |
| --- | --- |
| `WAITING` | The latest accepted fixes do not yet provide two check-ins within the meeting window. Both the capture time and server receipt time must be in that window. |
| `OUTSIDE_RANGE` | Both parties checked in during the window, but at least one of the three required distances is greater than 100 m. A newer check-in can update this result. |
| `BOTH_NEAR_MEETING` | Each party's latest accepted fix is within 100 m of the scheduled point, and the two fixes are within 100 m of one another. Display “Đã check-in gần điểm hẹn”. |
| `NO_MEETING_POINT` | The appointment has a place name only, so proximity cannot be checked. |

The window uses the same inclusive opening and exclusive closing times as W09. The app can refresh this status after check-in or when it returns to the appointment. The API returns the same result to both parties, without coordinates or distances. It returns `404 APPOINTMENT_NOT_FOUND` to other users and `409` when the appointment or transaction state prevents checking the result. A successful proximity check records attendance near the point only. Completing a trade is a separate action.

## Domain events and module public API

| Name | Kind | Published when | Consumed by |
|---|---|---|---|
| `OfferCreated`, `OfferRejected`, `OfferWithdrawn`, `OfferExpired` | event | Offer transitions | Chat (system message, notification) |
| `TransactionAccepted`, `SaleMarked`, `SaleDenied` | event | Accept, reserve, mark sold, deny | Chat; Payment (offer the methods) |
| `AppointmentProposed`, `AppointmentConfirmed`, `AppointmentCancelled`, `AppointmentReminderDue` | event | Meeting changes, UC-SY-06 | Chat |
| `HandoverConfirmed`, `ReceiptConfirmed`, `TransactionCompleted` | event | Confirmations, completion | Chat; Payment (release); Reputation (review window, TX-W5) |
| `TransactionCancelled`, `TransactionExpired` | event | Cancel, expiry, sanction | Chat; Payment (void or refund) |
| `LateCancellationRecorded`, `NoShowReported`, `NoShowConfirmed` | event | FR-TX-10, FR-TX-11 | Chat; Reputation (penalties, TX-W4) |
| `TransactionLookup` | facade | — | Payment, Reputation, Moderation (parties, price, status, `onHold`, completed count) |
| `TransactionHold` | facade | — | Moderation (hold and resume, TX-W1..W3) |
| `TransactionPaymentStatus` | facade | — | Payment writes the `paymentStatus` copy |
| `ChatPartners` | SPI | — | Implemented by Chat |

The module implements the SPIs `listing.OpenTransactionCheck`, `listing.SellerTradeHistory`, `listing.OpenOfferCounts`, `areaverification.AreaRemovalBlocker` and `identity.AccountDeletionBlocker` (`OPEN_OFFERS`, `ACCEPTED_TRANSACTIONS`). It listens to `ListingStatusChanged` (SOLD, REMOVED, DELETED reject open offers) and `UserSanctioned` (cancel open transactions, partner not penalised).

## Waits for other modules

| ID | What waits | Waits for | Today | Hook |
|---|---|---|---|---|
| TX-W1 | Report a problem with the item opens a dispute (FR-TX-09) | Moderation | **Closed 2026-12-06**: `REPORT_PROBLEM` action, `POST /disputes` | `TransactionHold`, `onHold` |
| TX-W2 | Dispute outcome resumes, cancels with refund, or releases | Moderation | **Closed 2026-12-06**: `TransactionHold.settle` RESUME / CANCEL / COMPLETE | `TransactionHold` |
| TX-W3 | A contested no-show opens a NO_SHOW dispute | Moderation | **Closed 2026-12-06**: NO_SHOW dispute, `settleNoShow` | `TransactionHold` |
| TX-W4 | Late cancellation and no-show penalties (BR-13) | Reputation | Events only | The events |
| TX-W5 | Review invitation after completion; completed count on profiles | Reputation | No review | `TransactionCompleted`, `TransactionLookup` |

What the app should do about them today: hide "Báo có vấn đề"; show `onHold` as "Đang chờ xử lý"; do not show reviews yet.

## Runtime parameters

| Key | Default | Used for |
|---|---|---|
| `offer.ttl_hours` | 48 | Offer lifetime |
| `trade.accepted_ttl_days` | 7 | ACCEPTED without confirmation before expiry |
| `trade.auto_confirm_hours` | 72 | Auto-completion after the first confirmation |
| `trade.sale_deny_hours` | 72 | Buyer's deny window after a marked sale |
| `trade.late_cancel_hours` | 2 | Late cancellation window before a confirmed meeting |
| `trade.noshow_contest_hours` | 48 | No-show contest window |
| `appointment.reminder_minutes` | 60 | Reminder lead time |
| `appointment.noshow_grace_minutes` | 30 | Wait after the meeting before a no-show report |

## Background jobs

| Job | When | What |
|---|---|---|
| `TradeJobs.runAll` (UC-SY-02, UC-SY-03, UC-SY-06, FR-TX-11) | Every 5 minutes (Asia/Ho_Chi_Minh) | Expires offers and ACCEPTED transactions; auto-completes; sends meeting reminders once; confirms uncontested no-shows. Each row changes in its own short transaction; safe to run twice |

## Breaking changes

| Date | Change | What the client must do |
|---|---|---|
| 2026-12-06 | `POST /appointments/{id}/contest-no-show` is **removed** (moderation plan D5); contesting is a NO_SHOW dispute | "Tôi không vắng mặt" opens A35 with type NO_SHOW |
| 2026-12-06 | `actions` may contain `REPORT_PROBLEM`: ACCEPTED and not held, or COMPLETED/CANCELLED within `dispute.window_days` = 7 (FR-TX-09, D6) | Show "Báo cáo vấn đề" opening A35 |

V17 rebuilt the unused V4 `transactions` tables.

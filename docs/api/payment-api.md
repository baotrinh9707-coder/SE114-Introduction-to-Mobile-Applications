# Payment API contract

This is the contract of the `payment` module (SRS 3.7, FR-PM; UC-PM-01..07, UC-SY-13; screens A22–A25, W08). The plan, SRS readings and decisions (PD-1..14, DEC-PM-1..17) are in [`../plans/payment-plan.md`](../plans/payment-plan.md). Setup of the account key, VNPAY and the local callbacks: [`../setup-local.md`](../setup-local.md) section 10.

**Breaking changes:** 2026-12-09 (additive, BG-1 and BG-3): W08 payment rows carry `buyerName` and `sellerName`; refund rows carry `buyerId` and `buyerName` (the payer, who receives the refund); each name is null for an unknown account and "Người dùng đã xoá" for a deleted one. New `GET /api/v1/admin/payouts/batches?cursor=&limit=` lists the batches newest first (`PayoutBatchSummary`), so a batch can be found again after its page is closed. 2026-12-02 (Admin Console, register PM-W2): the Finance endpoints (`/api/v1/admin/payments`, `/admin/refunds/**`, `/admin/payouts/**`) need the `FINANCE_OPERATE` permission (FINANCE or SUPER_ADMIN) **and** an admin-web session from `POST /api/v1/admin/auth/login` (password + TOTP); an ADMIN token from `/auth/login` gets `403 ADMIN_SESSION_REQUIRED` (old tokens) or `403 ACCESS_DENIED` (new ones), MODERATOR and SUPPORT get `403 ACCESS_DENIED`. Each Finance command now writes one `audit_log` row. See [admin-api.md](admin-api.md). Earlier: none. New: 20 endpoints, error codes, the `PAYOUT_ACCOUNT_REQUIRED` notification type and three payment system-message kinds in chat (`PAYMENT_HELD`, `TRANSFER_CONFIRMED`, `PAYMENT_REFUNDED`). `transactions.paymentMethod` and `paymentStatus` (transaction API) are now written by this module.

## Scope

| Implemented (R1) | FR / UC |
|---|---|
| Choose CASH (default), BANK_TRANSFER_QR or SAFE_PAYMENT, with the reason a method is off; a change voids an issued QR; fixed once a Safe Payment is PENDING or held | FR-PM-01, UC-PM-01 |
| Payout account: NAPAS bank, AES-256-GCM number shown as `•••• 6789`, password re-authentication, 24-hour payout lock after each save | FR-PM-02, UC-PM-02 |
| Dynamic VietQR (EMVCo, memo `HL-<code>`) built locally; the seller confirms "Đã nhận tiền" | FR-PM-03, UC-PM-03, UC-PM-04 |
| Safe Payment through VNPAY (or SANDBOX locally): price + 2 % fee, 15-minute link | FR-PM-04, FR-PM-12, UC-PM-05 |
| Provider callbacks: raw payload stored, signature, dedup, amount check, status query after 5 minutes | FR-PM-05, UC-PM-07, NFR-32 |
| Double-entry ledger, append-only, balanced per journal (database triggers) | FR-PM-06, NFR-27 |
| Release on COMPLETED, never while a dispute holds the transaction; one payout per release; manual batches | FR-PM-07, FR-PM-09, UC-SY-13 |
| Full refund (price + fee) on cancellation, expiry, sanction, upheld dispute; 6 attempts with back-off; REFUND_FAILED for Finance | FR-PM-08 |
| History and receipts | FR-PM-10, UC-PM-06 |
| Finance endpoints for the FINANCE permission (admin-web session): payments, refunds, refund retry, payout batches, CSV, mark paid / failed; every command audited | FR-AD-09 (PD-10, PM-W2) |

| Not implemented | Why |
|---|---|
| Daily reconciliation (FR-PM-11) | C / R2 (PM-W3) |
| Tax withholding (FR-PM-13) | W / R2 |
| ZaloPay, MoMo | R1 ships VNPAY only (DEC-PM-8); the gateway port leaves room (PM-W4) |
| Gateway disbursement | No provider of `tab:providers` has a payout API; payouts are manual batches (PD-9) |
| W08 screens | Admin Console web client ([admin-web prompt](../prompts/admin-web.md)) |

## Conventions

Same as [`identity-api.md`](identity-api.md): JSON, `Authorization: Bearer`, RFC 9457 problem bodies with a stable `code`, cursor pages `{items, nextCursor, hasMore}`, times in ISO-8601 UTC, amounts in whole VND (`long`). `Idempotency-Key` (UUID) is required on `POST .../payments/vietqr`, `POST .../payments/safe` and every Finance command; the same key and body replay the stored response (24 h). Someone else's transaction or payment is `404`. The callback endpoint is public and answers in the provider's format, never with a problem body.

| Code | HTTP | When | UI action |
|---|---|---|---|
| `TRANSACTION_NOT_FOUND` | 404 | Unknown transaction or not a party | Back to the list |
| `TRANSACTION_NOT_ACCEPTED` | 409 | The transaction is not ACCEPTED (`status`) | Reload A22 |
| `VERSION_CONFLICT` | 409 | Stale `version` on the method change (`currentVersion`) | Reload A22, retry |
| `ACCESS_DENIED` | 403 | The seller chooses or pays; the buyer confirms a transfer | Hide the button |
| `PAYMENT_METHOD_UNAVAILABLE` | 409 | `reason`: `FREE_ITEM`, `SELLER_HAS_NO_PAYOUT_ACCOUNT`, `NO_PROVIDER_AVAILABLE`, `METHOD_NOT_CHOSEN` | Show the reason, offer CASH |
| `SAFE_PAYMENT_LIMIT` | 422 | Price outside 10 000–50 000 000 VND (`minVnd`, `maxVnd`) | Offer CASH or VietQR |
| `PAYMENT_ALREADY_INITIATED` | 409 | A payment is QR_ISSUED, PENDING or held (`paymentId`, `status`) | Open that payment |
| `GATEWAY_UNAVAILABLE` | 503 | The provider failed when creating the order | "Thử lại sau", offer CASH/VietQR |
| `PAYMENT_NOT_FOUND` | 404 | Unknown payment or not a party | Back |
| `PAYMENT_STATUS_CONFLICT` | 409 | The payment, refund or payout is not in the state the command needs (`status`) | Reload |
| `CURRENT_PASSWORD_INVALID` | 400 | Wrong password when saving the payout account | Ask again |
| `INVALID_BANK`, `INVALID_ACCOUNT_NUMBER` | 400 | Unknown BIN; not 6–19 digits | Highlight the field |
| `VALIDATION_FAILED` | 400 | Holder name with digits or punctuation (`errors[].field = accountHolderName`), bad body | Highlight the field |
| `PAYOUT_ACCOUNT_UNAVAILABLE` | 503 | The server has no `PAYMENT_AES_KEY` | "Tạm thời chưa hỗ trợ" |
| `PAYMENT_ALREADY_RELEASED` | 409 | Moderation asked for a refund after the release (FR-MD-07; facade only) | — |
| `REFUND_NOT_FOUND`, `PAYOUT_BATCH_NOT_FOUND` | 404 | W08 | — |
| `IDEMPOTENCY_KEY_REQUIRED` | 400 | Missing header | Client bug |

## State machines

Payment (`tab:sm-payment`): VietQR `QR_ISSUED → CONFIRMED_BY_SELLER | VOIDED`; Safe Payment `PENDING → SUCCEEDED_HELD | FAILED | EXPIRED`, `SUCCEEDED_HELD → RELEASED | REFUND_PENDING`, `REFUND_PENDING → REFUNDED | REFUND_FAILED`, and `REFUND_FAILED → REFUND_PENDING` when Finance retries. A success that arrives after EXPIRED or FAILED keeps that state and is refunded automatically (the receipt shows `refund`).

Payout (`tab:sm-payout`): `PENDING → PROCESSING` (manual batch, seller account past its 24 h lock) `→ PAID | FAILED`; `FAILED → PENDING` when the seller saves a payout account.

The transaction's `paymentStatus` (transaction API, A22) is a copy of the newest payment's status, `NONE` without one.

## Endpoint summary

| Method and path | Success | FR / UC / screen |
|---|---|---|
| `GET /api/v1/transactions/{id}/payment-options` | 200 `PaymentOptions` | FR-PM-01, A22/A23 |
| `PUT /api/v1/transactions/{id}/payment-method` `{method, version}` | 200 `PaymentOptions` | FR-PM-01 |
| `POST /api/v1/transactions/{id}/payments/vietqr` (Idempotency-Key) | 201 `VietQrIssuedResponse` | FR-PM-03, UC-PM-03 |
| `POST /api/v1/payments/{paymentId}/confirm-received` | 200 `PaymentDetail` | UC-PM-04 (seller) |
| `POST /api/v1/transactions/{id}/payments/safe` (Idempotency-Key) | 201 `SafePaymentStartedResponse` | FR-PM-04, UC-PM-05 |
| `GET /api/v1/payments?role=PAYER|PAYEE&cursor=&limit=` | 200 page of `PaymentHistoryItem` | FR-PM-10, A25 |
| `GET /api/v1/payments/{paymentId}` | 200 `PaymentDetail` | FR-PM-10, A25 |
| `GET /api/v1/users/me/payout-account` | 200 `PayoutAccount`, 204 none | FR-PM-02, A24 |
| `PUT /api/v1/users/me/payout-account` | 200 `PayoutAccount` | FR-PM-02, UC-PM-02 |
| `GET /api/v1/banks` | 200 `BankResponse[]` | A24 picker |
| `GET` / `POST /api/v1/payments/webhooks/{provider}` | provider format | FR-PM-05 (public) |
| `GET /api/v1/admin/payments?status=&cursor=` | 200 page | W08 |
| `GET /api/v1/admin/refunds?status=REFUND_FAILED` | 200 page | W08, FR-PM-08 |
| `POST /api/v1/admin/refunds/{refundId}/retry` (Idempotency-Key) | 200 | W08 |
| `GET /api/v1/admin/payouts/batches?cursor=&limit=` | 200 page of `PayoutBatchSummary` | W08, FR-AD-09 (BG-3) |
| `POST /api/v1/admin/payouts/batches` (Idempotency-Key) | 201 `PayoutBatch` | W08, FR-PM-07 |
| `GET /api/v1/admin/payouts/batches/{batchRef}` | 200 `PayoutBatch` | W08 |
| `GET /api/v1/admin/payouts/batches/{batchRef}/csv` | 200 `text/csv` | W08 |
| `POST /api/v1/admin/payouts/batches/{batchRef}/mark-paid` (Idempotency-Key) | 200 `PayoutBatch` | W08 |
| `POST /api/v1/admin/payouts/{payoutId}/mark-failed` `{reason}` (Idempotency-Key) | 204 | W08 |

## Business flows per screen

### FP1. Choose the method (UC-PM-01; A22 "Thanh toán" → A23)

| Step | Screen | API | Success | Errors and UI action |
|---|---|---|---|---|
| 1 | A22 after ACCEPTED (or `paymentStatus` FAILED/EXPIRED) | `GET /transactions/{id}/payment-options` | `options[]` with `enabled`, `disabledReason`, `fee`, `total`, `provider`; `chosenMethod`, `methodLocked`, `livePaymentId`, `transactionVersion` | 404: back |
| 2 | A23 radio list; a disabled option shows its reason (`FREE_ITEM`: "Món tặng không cần thanh toán"; `SELLER_HAS_NO_PAYOUT_ACCOUNT`; `OUTSIDE_SAFE_PAYMENT_LIMITS`; `NO_PROVIDER_AVAILABLE`) | — | — | — |
| 3 | Buyer picks | `PUT /transactions/{id}/payment-method` `{method, version: transactionVersion}` | New `PaymentOptions` | 409 `VERSION_CONFLICT`: reload step 1; 409 `PAYMENT_ALREADY_INITIATED`: open `livePaymentId`; 422 `SAFE_PAYMENT_LIMIT` |

Keep `transactionVersion`: the transaction's `version` changes whenever the payment status copy changes, so reload A22 before other transaction commands. A transaction nobody chose completes as CASH.

### FP2. Payout account (UC-PM-02; A24 from the profile or a reminder)

| Step | API | Success | Errors |
|---|---|---|---|
| 1 | `GET /users/me/payout-account` | 200 masked account, or 204 (show the empty form) | — |
| 2 | `GET /banks` | `[{bin, code, shortName, name}]` for the picker | — |
| 3 | `PUT /users/me/payout-account` `{bankBin, accountNumber, accountHolderName, password}` | 200 `{bankBin, bankName, maskedAccountNumber: "•••• 6789", accountHolderName: "NGUYEN VAN A", payoutLockedUntil, updatedAt}` | 400 `CURRENT_PASSWORD_INVALID`, `INVALID_BANK`, `INVALID_ACCOUNT_NUMBER`, `VALIDATION_FAILED`; 503 `PAYOUT_ACCOUNT_UNAVAILABLE` |

Tell the seller that payouts wait until `payoutLockedUntil` (24 h after every save). Never keep the typed number after the call.

### FP3. VietQR (UC-PM-03/04; A23, then A22 for the seller)

| Step | Who | API | Success | Errors |
|---|---|---|---|---|
| 1 | Buyer | FP1 with `BANK_TRANSFER_QR` | — | — |
| 2 | Buyer | `POST /transactions/{id}/payments/vietqr` (Idempotency-Key) | 201 `{paymentId, qrPayload, memo, amount, bankName, bankBin, maskedAccountNumber, accountHolderName}` | 409 `PAYMENT_METHOD_UNAVAILABLE` (`METHOD_NOT_CHOSEN`, `SELLER_HAS_NO_PAYOUT_ACCOUNT`), `PAYMENT_ALREADY_INITIATED` (open it) |
| 3 | Buyer | Render `qrPayload` as a QR code; the buyer scans it in a banking app (amount and memo are filled) | — | — |
| 4 | Seller | Chat shows nothing until the seller acts; on A22 the seller taps "Đã nhận tiền": `POST /payments/{paymentId}/confirm-received` | 200 `PaymentDetail` CONFIRMED_BY_SELLER; chat message "Người bán xác nhận đã nhận tiền…" | 403 buyer; 409 `PAYMENT_STATUS_CONFLICT` (voided) |

If the seller never confirms, the transaction still completes (FR-TX-08); the buyer may open a PAYMENT dispute (Moderation).

### FP4. Safe Payment (UC-PM-05; A23)

```mermaid
sequenceDiagram
  participant App
  participant API
  participant VNPAY
  App->>API: PUT payment-method SAFE_PAYMENT
  App->>API: POST payments/safe (Idempotency-Key)
  API-->>App: 201 paymentUrl, total 510000, expiresAt
  App->>VNPAY: open paymentUrl (browser / web view)
  VNPAY->>API: GET webhooks/vnpay (IPN, signed)
  API-->>VNPAY: {"RspCode":"00"}
  API-->>App: push PAYMENT_SUCCEEDED + chat "Đã thanh toán (đang giữ hộ)"
  VNPAY-->>App: redirect to nearby://payment-result
  App->>API: GET payments/{id} until SUCCEEDED_HELD / FAILED / EXPIRED
```

| Step | API | Success | Errors |
|---|---|---|---|
| 1 | FP1 with `SAFE_PAYMENT` (A23 shows price P, fee F = round(P × 0,02), total P + F) | — | 422 `SAFE_PAYMENT_LIMIT` |
| 2 | `POST /transactions/{id}/payments/safe` (Idempotency-Key) | 201 `{paymentId, provider, paymentUrl, amount, fee, total, expiresAt}` | 409 `PAYMENT_ALREADY_INITIATED` (reuse the existing link from `GET /payments/{paymentId}` while PENDING); 503 `GATEWAY_UNAVAILABLE` |
| 3 | Open `paymentUrl` in a browser or web view. The buyer types card or wallet data only there (FR-PM-12) | — | — |
| 4 | Back on the deep link (`VNPAY_RETURN_URL`, which only shows a result and changes nothing): show "Đang xác nhận thanh toán" and poll `GET /payments/{paymentId}` every 3–5 s for up to 2 minutes, or wait for the notification | `summary.status` SUCCEEDED_HELD: "Đã thanh toán (đang giữ hộ)" | FAILED (`failureCode`): offer a new attempt (step 2) or another method; EXPIRED: same |

No IPN within 5 minutes: the backend asks the provider itself (FP6); after the link plus 5 minutes the payment is EXPIRED.

### FP5. Callback (UC-PM-07; providers only)

Every callback is stored first (`payment_webhook_events`), then checked by the provider's adapter (HMAC-SHA512 for VNPAY), matched to the payment by its order id, amount-checked and applied under a row lock. Replies (VNPAY): `00` applied, `02` already confirmed (replay or final state), `01` unknown order, `04` wrong amount, `97` bad signature, `99` error. A success for an EXPIRED or FAILED payment is recorded with `LATE_SUCCESS` and refunded automatically.

### FP6. No callback

From 5 minutes after creation, every minute until 5 minutes after `expiresAt`: status query; PAID applies like a callback; then EXPIRED (`PaymentExpired`).

### FP7. Release and payout (UC-SY-13; A22, A25 for the seller)

On COMPLETED the held money is RELEASED unless a dispute holds the transaction (it waits and is released after the dispute ends). One payout of the price (the fee stays with the platform) is created PENDING; without a payout account the seller gets the notification `PAYOUT_ACCOUNT_REQUIRED` (open A24). Finance pays it in a manual batch; the seller gets `PAYOUT_SENT`. The seller's receipt shows `payout {status, scheduledAt, paidAt}`.

### FP8. Refund (FR-PM-08; A22, A25 for the buyer)

When the transaction is cancelled or expires, or a sanction or an upheld dispute ends it: an issued QR becomes VOIDED, a PENDING Safe Payment EXPIRED, a held one REFUND_PENDING and then REFUNDED (price + fee) with the notification `PAYMENT_REFUNDED` and the chat message "Đã hoàn tiền…". After 6 failed attempts it is REFUND_FAILED and Finance takes over; show "Đang hoàn tiền, bộ phận tài chính đang xử lý".

### FP9. History and receipt (UC-PM-06; A25)

`GET /payments?role=` (PAYER: what I paid, PAYEE: what I received) → rows `{paymentId, transactionId, role, method, status, provider, amount, fee, total, counterpartId, counterpartName, createdAt}`; tap → `GET /payments/{paymentId}` adds `paymentCode`, `transferMemo`, `qrPayload`, `paymentUrl` (PENDING only), the times, `failureCode`, `sellerBankName`, `sellerMaskedAccount`, `refund`, `payout` (seller only). Empty list: "Chưa có thanh toán".

### FP10. Finance (FR-AD-09; W08, FINANCE or SUPER_ADMIN, admin-web session)

`GET /admin/refunds?status=REFUND_FAILED` → `POST /admin/refunds/{id}/retry`. Payouts: `GET /admin/payouts/batches` (history, newest first) → `POST /admin/payouts/batches` → `GET /admin/payouts/batches/{ref}/csv` (masked account numbers; the transfer itself is made in the bank's portal) → `POST .../mark-paid`, or `POST /admin/payouts/{payoutId}/mark-failed {reason}` for a refused line.

Row shapes:

| Name | Fields |
|---|---|
| `FinancePayment` | `paymentId, transactionId, buyerId, buyerName, sellerId, sellerName, method, status, provider, amount, fee, total, gatewayOrderId, gatewayTxnId, createdAt` |
| `FinanceRefund` | `refundId, paymentId, transactionId, buyerId, buyerName, amount, reason, status, attemptCount, nextRetryAt, lastError, requestedBy, createdAt` |
| `PayoutBatchSummary` | `batchRef, createdAt, payoutCount, totalAmount, processingCount, paidCount, failedCount`; the counts cover the payouts still in the batch (a retried payout leaves it), so the batch is settled when `processingCount = 0` |
| `PayoutBatch` | `batchRef, payoutCount, totalAmount, lines[]` |

## Endpoint details

### PaymentOptions

```json
{"transactionId": "…", "transactionVersion": 3, "chosenMethod": "SAFE_PAYMENT", "price": 500000,
 "methodLocked": false, "livePaymentId": null, "paymentStatus": "NONE",
 "options": [
  {"method": "CASH", "enabled": true, "price": 500000, "fee": 0, "total": 500000},
  {"method": "BANK_TRANSFER_QR", "enabled": false, "disabledReason": "SELLER_HAS_NO_PAYOUT_ACCOUNT", "price": 500000, "fee": 0, "total": 500000},
  {"method": "SAFE_PAYMENT", "enabled": true, "price": 500000, "fee": 10000, "total": 510000, "provider": "VNPAY"}]}
```

### SafePaymentStartedResponse

```json
{"paymentId": "…", "provider": "VNPAY", "paymentUrl": "https://sandbox.vnpayment.vn/paymentv2/vpcpay.html?…",
 "amount": 500000, "fee": 10000, "total": 510000, "expiresAt": "2026-12-01T03:15:00Z"}
```

### VietQrIssuedResponse

```json
{"paymentId": "…", "qrPayload": "00020101021238540010A000000727…6304ABCD", "memo": "HL-ABCDEFGH23",
 "amount": 500000, "bankName": "Vietcombank", "bankBin": "970436", "maskedAccountNumber": "•••• 6789",
 "accountHolderName": "NGUYEN VAN A"}
```

### PaymentDetail

```json
{"summary": {"paymentId": "…", "transactionId": "…", "role": "PAYER", "method": "SAFE_PAYMENT",
  "status": "REFUNDED", "provider": "VNPAY", "amount": 500000, "fee": 10000, "total": 510000,
  "counterpartId": "…", "counterpartName": "Lan", "createdAt": "…"},
 "paymentCode": "ABCDEFGH23", "expiresAt": "…", "succeededAt": "…", "refundedAt": "…",
 "refund": {"refundId": "…", "amount": 510000, "reason": "TRANSACTION_CANCELLED", "status": "REFUNDED", "completedAt": "…"}}
```

### Callback examples

VNPAY: `GET /api/v1/payments/webhooks/vnpay?vnp_Amount=51000000&vnp_ResponseCode=00&vnp_TmnCode=…&vnp_TransactionNo=14000001&vnp_TransactionStatus=00&vnp_TxnRef=ABCDEFGH23&…&vnp_SecureHash=…` → `{"RspCode":"00","Message":"Confirm Success"}`.
SANDBOX (local only): `POST /api/v1/payments/webhooks/sandbox` with header `X-Sandbox-Signature` (hex HMAC-SHA256 of the body) and `{"orderId","transactionNo","amount","status":"PAID|FAILED"}` → `{"result":"APPLIED|DUPLICATE|IGNORED|REJECTED|…"}`.

## Domain events and module public API

| Event | When | Consumers |
|---|---|---|
| `PaymentSucceeded` | SUCCEEDED_HELD | chat (message "Đã thanh toán (đang giữ hộ)"), notification `PAYMENT_SUCCEEDED` to both |
| `PaymentFailed`, `PaymentExpired` | FAILED, EXPIRED | — (the app polls) |
| `PaymentReleased` | RELEASED | — |
| `RefundCompleted` | REFUNDED | chat message, notification `PAYMENT_REFUNDED` to the buyer |
| `RefundFailed` | REFUND_FAILED | Finance list (W08) |
| `PayoutPaid` | PAID | notification `PAYOUT_SENT` to the seller |
| `PayoutFailed` | FAILED | — (requeued on the next account save) |
| `TransferConfirmed` | CONFIRMED_BY_SELLER | chat message |
| `PayoutAccountRequired` | released without a payout account | notification `PAYOUT_ACCOUNT_REQUIRED` |

Consumed: `TransactionCompleted` (release), `TransactionCancelled` (cause `SANCTION` → reason SANCTION), `TransactionExpired` (void, close, refund), `AccountDeleted` (payout accounts shredded). Facades: `PaymentLookup` (latest payment of a transaction), `RefundRequests` (Moderation, PM-W1), `FinanceOperations` (Admin Console, PM-W2); SPI implemented: `identity.AccountDeletionBlocker` (`PAYMENT_HELD`, `PAYOUT_PENDING`). Uses `transaction.TransactionLookup`, `TransactionPaymentStatus` (`record`, `recordMethod`) and `identity.PasswordConfirmation`.

## Waits for other modules

| ID | What the client sees today | Closed by |
|---|---|---|
| PM-W1 | No refund for an upheld dispute yet (facade ready) | Moderation |
| PM-W2 | Closed 2026-12-02: FINANCE permission and audit rows (`PaymentApiIntegrationTests` Finance) | Admin Console |
| PM-W3 | No reconciliation, no tax | R2 |
| PM-W4 | Only VNPAY (and local SANDBOX); VNPAY not yet tested against the real sandbox | VNPAY account; ZaloPay/MoMo later |
| PM-W5 | Jobs run in the API instance | Platform (worker role) |

## Runtime parameters

| Key | Value | Use |
|---|---|---|
| `payment.safe_fee_rate` | 0.02 | Fee, rounded half up to whole VND |
| `payment.safe_min_vnd` / `safe_max_vnd` | 10000 / 50000000 | Safe Payment limits |
| `payment.link_ttl_minutes` | 15 | `expiresAt` |
| `payment.payout_lock_hours_after_change` | 24 | `payoutLockedUntil` |
| `payment.webhook_retention_months` | 24 | Callback retention job |
| `payment.record_retention_years` | 10 | Nothing deletes payment records in R1 |

Configuration (not runtime): `PAYMENT_AES_KEY`, `PAYMENT_ENABLED_PROVIDERS`, `PAYMENT_DEFAULT_PROVIDER`, `VNPAY_*` (setup-local section 10).

## Background jobs

| Job | Schedule (Asia/Ho_Chi_Minh) | What |
|---|---|---|
| Status query and expiry | every minute | FP6 |
| Refund retries | every minute | 6 attempts: now, +1 min, +5 min, +30 min, +2 h, +6 h |
| Release sweep | every 5 minutes | Held payments of COMPLETED, unheld transactions |
| Callback retention | daily 03:00 | Deletes callbacks older than 24 months |

All are safe to run twice; ShedLock waits for X-W2.

## Breaking changes

None.

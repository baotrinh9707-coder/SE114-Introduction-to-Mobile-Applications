# Plan: Payment (`payment` module)

Status: **v1.1, 2026-11-24, approved** (PD-1 to PD-14 answered by the user on 2026-11-24; PD-11 automatic refund, recommended and taken). No production code yet. This is Part B of the Transaction + Payment work: `docs/plans/transaction-plan.md` is Part A and **must reach its Phase T3** (facades and events) before Phase P2 here can start; P0 and P1 can run earlier. Decisions PD-1 to PD-14 below are answered.

Provider order (user, 2026-11-24, recorded in the SOT as `tab:providers`, SRS v1.1): **VNPAY first** (self-service sandbox, full refund API in the public docs), **ZaloPay second** (keys on request), **MoMo third** (docs not readable at planning time). Several providers live behind one port; each payment remembers its provider.

Sources (SOT = `docs-local/SRS_Hyperlocal_Marketplace_LaTeX/`; re-read the exact passages at the start of every phase):

| What | Where |
|---|---|
| Payment description, payment and payout state machines, FR-PM-01..13, **provider table `tab:providers`** | `tex/ch3_features.tex` from line 2439 (the table follows the first paragraph) |
| UC-PM-05 full spec; UC-PM-01..07 index; UC-TX-09 step 6 (refund on cancel); UC-TX-08 step 6 (release) | `tex/appC.tex` lines 62–68, 313–360 |
| Data dictionary: `payout_accounts`, `payments`, `ledger_entries`, `refunds`, `payouts`, `payment_webhook_events`; `transactions.payment_method`, `payment_status` | `tex/ch4_dd.tex` lines 398–600 |
| Ledger example and its invariant (NFR-27) | `tex/appD.tex` lines 67–80 |
| Parameters `payment.*` | `tex/ch4_tail.tex` `tab:params` |
| Retention: payment records 10 years (LG-06, `payment.record_retention_years`), payout account deleted when changed or with the account if no payout is waiting, webhooks 24 months | `tex/ch4_tail.tex` retention table |
| Gateway interface, VietQR, Idempotency-Key, webhook security | `tex/ch5.tex` lines 118–140 |
| NFR-14 secrets, NFR-27 payment correctness, NFR-32 webhook security | `tex/ch6.tex` |
| ADR-15 (updated in v1.1), events and jobs (UC-SY-13, UC-SY-14 R2) | `tex/appB.tex` |
| Business rules BR-09 (free items have no payment), BR-10 (the platform holds money only through Safe Payment), BR-11 (release only when COMPLETED, never during a dispute), BR-12 (balanced, immutable ledger) | `tex/appG.tex` |
| Finance console (FR-AD-09, W08), reconciliation (FR-PM-11, W09, R2) | `tex/ch3_features.tex` from line 3652 |
| Provider documentation read on 2026-11-24 | VNPAY: `sandbox.vnpayment.vn/apis/` (pay, querydr and refund pages), `pay.vnpaytest.vn/dev-registration`. ZaloPay: `docs.zalopay.vn/docs/specs/` (create, query, refund, query refund, callback). MoMo: `developers.momo.vn` returned 403 |

## Scope

### Functional requirements

| FR | Name | Priority / release | In this plan |
|---|---|---|---|
| FR-PM-01 | Choose a payment method | M (CASH), S | Yes. CASH default; BANK_TRANSFER_QR only with a seller payout account; SAFE_PAYMENT only inside the limits; free items have no payment (BR-09); changing the method voids an issued QR; a change after a Safe Payment started is 409 |
| FR-PM-02 | Payout account | S / R1 | Yes. NAPAS bank, AES-256-GCM number, masked display, re-authentication, 24 h payout lock after a change |
| FR-PM-03 | VietQR transfer | S / R1 | Yes. Local EMVCo QR (no outside call), memo `HL-<code>`, seller confirms "đã nhận" |
| FR-PM-04 | Safe Payment | S / R1 | Yes. Order at the provider for price + 2 %, 15-minute link, money held by the provider |
| FR-PM-05 | IPN callback | S / R1 | Yes. Raw payload stored first, signature, dedup by the provider transaction id, amount check, status query when no IPN |
| FR-PM-06 | Double-entry ledger | S / R1 | Yes. Five accounts, append-only, every journal balanced, UPDATE and DELETE refused |
| FR-PM-07 | Release and payout | S / R1 | Yes. Release on `TransactionCompleted`; payout by manual batch (no provider here has a payout API, `tab:providers`) |
| FR-PM-08 | Refund | S / R1 | Yes. Full refund incl. fee on cancel, expiry, sanction; retries with back-off; REFUND_FAILED for Finance |
| FR-PM-09 | No release during a dispute | S / R1 | Yes. Reads `on_hold` from Transaction |
| FR-PM-10 | Payment history and receipts | S / R1 | Yes |
| FR-PM-11 | Daily reconciliation | C / R2 | No (PM-W3) |
| FR-PM-12 | Limits and no card data | S / R1 | Yes. 10 000 to 50 000 000 VND; card data only on the provider's page |
| FR-PM-13 | Tax withholding | W / R2 | No; the ledger and payouts leave room |
| FR-AD-09 (part) | Finance operations: list, refund retry, payout batches, mark paid, CSV | S / R1 (Admin Console) | Backend endpoints only (PD-10); the W08 screens belong to the Admin Console |

### Use cases, screens, events, jobs

- **UC:** PM-01 choose method, PM-02 payout account, PM-03 VietQR, PM-04 seller confirms the transfer, PM-05 Safe Payment, PM-06 history, PM-07 callback; SY-13 release and payout scheduling.
- **Screens:** A22 transaction detail (payment block), A23 payment (method, QR, Safe Payment), A24 payout account, A25 history and receipts; W08 Finance (Admin Console).
- **Events produced:** `PaymentSucceeded`, `PaymentFailed`, `PaymentExpired`, `PaymentReleased`, `RefundCompleted`, `RefundFailed`, `PayoutPaid`, `PayoutFailed` (consumers: chat system messages and notifications NT-W2; Transaction's status copy goes through a facade, not these events, PD-1).
- **Events consumed:** `TransactionAccepted` (nothing to create; the options become available), `TransactionCompleted` (release), `TransactionCancelled`, `TransactionExpired` (void a QR, refund a held payment; sanctions arrive as cancellations, FR-TX-15), `AccountDeleted` (payout account), later `DisputeResolved` through Transaction (PM-W1).
- **Jobs:** expire PENDING Safe Payments after `payment.link_ttl_minutes` and query the provider before giving up (every minute); status query for PENDING payments older than 5 minutes without IPN (every minute, FR-PM-05); refund retries (every minute); payout scheduling (every 5 minutes: PENDING payouts whose lock passed and that have an account move to PROCESSING in a batch); webhook retention after `payment.webhook_retention_months` (daily). Every job `@Transactional run()`, safe to run twice, ShedLock later (X-W2).

### Tables (V18, from the dictionary)

| Table | Key points |
|---|---|
| `payout_accounts` | `bank_bin`, `bank_name`, `account_number_enc` bytea, `account_last4`, `account_holder_name` (upper case, no accents), `active` (a change deactivates the old row and inserts a new one), `payout_locked_until`; partial unique index: one active row per user |
| `payments` | `method` QR or SAFE; `status` (11 values); `amount`, `fee`, `total_amount` generated; `provider` NOT NULL for SAFE_PAYMENT; UK `gateway_order_id`, UK `gateway_txn_id`; `payment_url`, `qr_payload`, `transfer_memo`, `payout_account_id`, `expires_at`, the time columns, `failure_code`, `last_status_query_at`, `version`; partial unique index: at most one PENDING, SUCCEEDED_HELD or QR_ISSUED payment per transaction |
| `ledger_entries` | `journal_id`, `journal_type` (6), `account_code` (5), `owner_user_id`, links to payment, refund, payout, transaction; `debit`, `credit` (CHECK one of them is 0); `reverses_entry_id`; triggers of PD-5 |
| `refunds` | `reason` (4), `status` (3), UK `gateway_refund_id`, `attempt_count`, `next_retry_at`, `last_error`, `requested_by` |
| `payouts` | UK `payment_id` (one payout per payment), `channel` MANUAL_BATCH or GATEWAY_DISBURSEMENT, `batch_ref`, `scheduled_at` ≥ `payout_locked_until`, `marked_paid_by`, `paid_at` |
| `payment_webhook_events` | `provider`, `gateway_event_id`, `event_type`, `raw_payload` text, `headers` jsonb, `signature_valid`, `source_ip` inet, `received_at`, `processed_at`, `processing_result` (APPLIED, DUPLICATE, IGNORED, REJECTED, ERROR), `error_message`; UK (`provider`, `gateway_event_id`) |

### Parameters (`tab:params`)

`payment.safe_fee_rate` = 0.02, `payment.safe_min_vnd` = 10000, `payment.safe_max_vnd` = 50000000, `payment.link_ttl_minutes` = 15, `payment.payout_lock_hours_after_change` = 24, `payment.webhook_retention_months` = 24, `payment.record_retention_years` = 10 (waiting for confirmation, LG-06; nothing deletes payment records in R1). Configuration, not runtime parameters: the enabled providers, the default provider, the provider settings and secrets, `PAYMENT_AES_KEY`.

### Error codes

| Code | HTTP | When |
|---|---|---|
| `SAFE_PAYMENT_LIMIT` | 422 | Safe Payment for a price outside 10 000 to 50 000 000 (FR-PM-12) |
| `PAYMENT_ALREADY_INITIATED` | 409 | A payment is PENDING or HELD; a method change after initiation (FR-PM-01, FR-PM-04) |
| `GATEWAY_UNAVAILABLE` | 502/503 | The provider fails or times out when creating an order; the other methods still work |
| `PAYMENT_ALREADY_RELEASED` | 409 | A refund asked after release (FR-MD-07, for Moderation) |
| `PAYMENT_METHOD_UNAVAILABLE` | 409 | BANK_TRANSFER_QR without a seller payout account, any method on a free item, a disabled provider (name chosen, PD-12) |
| `INVALID_BANK`, `INVALID_ACCOUNT_NUMBER` | 400 | Payout account (FR-PM-02 "400"; names chosen) |
| `REAUTHENTICATION_FAILED` | 401 | Wrong password when saving the payout account (identity's code if one exists) |
| `PAYMENT_NOT_FOUND` | 404 | Unknown or not the caller's payment |
| `TRANSACTION_NOT_ACCEPTED`, `VERSION_CONFLICT`, `IDEMPOTENCY_KEY_REQUIRED` | 409, 409, 400 | From Part A and the shared support |
| Provider replies | per provider | Not our error body: the webhook answers in the provider's format (VNPAY `RspCode`, ZaloPay `return_code`) |

## Providers

### Order and why

| Priority | Code | Why | Status |
|---|---|---|---|
| 1 | `VNPAY` | Self-service sandbox (website name, website address, email, password; no company papers); the public docs show the payment URL, IPN, querydr and **full refund** (`vnp_TransactionType = 02`) | Build in P2; manual test in P6 with your own sandbox account |
| 2 | `ZALOPAY` | Create, query, refund and refund query documented; keys come from ZaloPay on request | Build in P2 with the same contract tests; manual test when the keys arrive (PM-W4) |
| 3 | `MOMO` | Popular wallet; documentation could not be read (HTTP 403) | Not built; a later adapter after the docs are confirmed |
| test only | `SANDBOX` | In-process provider for tests and local runs; never enabled in production | P2 |
| later | payOS | Has a payout API, no refund API, no sandbox (real money) | Candidate for `GATEWAY_DISBURSEMENT` after R1, not for Safe Payment |

### One port, many providers

| Piece | What it does |
|---|---|
| `payment.PaymentGateway` (port) | `provider()`; `createOrder(OrderRequest)` → `OrderCreated(paymentUrl, gatewayOrderId, extra)`; `queryOrder(payment)` → PAID, PENDING, FAILED, EXPIRED, NOT_FOUND; `refund(RefundRequest)` → ACCEPTED, DONE, FAILED, RETRY; `queryRefund(refund)`; `parseCallback(CallbackRequest)` → `Verified(event)` or `Rejected(reason)` (the adapter checks its own signature); `reply(CallbackOutcome)` → status, headers, body in the provider's format; `capabilities()` |
| `CallbackRequest` | HTTP method, raw query string, raw body bytes, headers, source IP (VNPAY sends a GET with parameters, ZaloPay a JSON POST) |
| `PaymentGatewayRegistry` | Adapters by code; only `app.payment.enabled-providers` exist; `app.payment.default-provider` for a new Safe Payment in R1 |
| `payments.provider` | Set once at creation; queries, refunds and callbacks always use the payment's own provider, so turning a provider off never strands its payments (it stays enabled for callbacks and refunds until its last payment is final: `app.payment.providers.<code>.accept-new-payments=false`) |
| Webhook | `GET` and `POST /api/v1/payments/webhooks/{provider}`, public (no JWT), stored first, then parsed by the adapter |
| `PaymentGatewayContractTests` | One abstract test every adapter extends: forged, modified and replayed callbacks change nothing; the same success twice applies once; amount mismatch is not a success; refund of a paid order goes through; timeouts are `GATEWAY_UNAVAILABLE` |

### VNPAY (priority 1): mapping from the public sandbox pages

**Confirm in P0 against your registration email and the pages, because the samples on the pages disagree on URL-encoding:** the exact parameter list of the payment URL, whether the hash input uses URL-encoded values, the querydr and refund checksum function ("hashWithSecureType" is named but not defined on the page read), production URLs, the refund time limit, test cards.

| Step | VNPAY |
|---|---|
| Secret | `vnp_HashSecret` signs everything with **HMAC-SHA512**; `vnp_TmnCode` identifies the terminal and is not secret |
| Create payment | No server call: we build `GET https://sandbox.vnpayment.vn/paymentv2/vpcpay.html?...` with the `vnp_*` parameters (`vnp_TmnCode`, `vnp_Amount` = **total × 100**, `vnp_TxnRef` = our payment code, unique per day, `vnp_OrderInfo` without accents or special characters, `vnp_ReturnUrl`, `vnp_IpAddr` = buyer IP, `vnp_CreateDate` and `vnp_ExpireDate` in GMT+7 `yyyyMMddHHmmss` = now + 15 minutes, plus the version, command, currency, locale and order type fields of the pay page), sorted by key, joined `key=value&...`, signed, with `vnp_SecureHash` appended. `payments.payment_url` = that URL; `gateway_order_id` = `vnp_TxnRef`. `GATEWAY_UNAVAILABLE` cannot happen at creation |
| IPN | VNPAY calls our IPN URL (set in the sandbox merchant portal, terminal settings) with a **GET** carrying `vnp_TxnRef`, `vnp_Amount`, `vnp_TransactionNo`, `vnp_ResponseCode`, `vnp_TransactionStatus`, `vnp_BankCode`, `vnp_SecureHash`. We verify the hash, the order, the amount and the state. **Reply** JSON `{"RspCode":"00","Message":"Confirm Success"}` (also 00 or 02 for "already confirmed"), `01` order not found, `04` invalid amount, `97` invalid signature, `99` other error. 01, 04, 97, 99 and timeouts make VNPAY call again, **up to 10 times, 5 minutes apart**. `gateway_txn_id` = `vnp_TransactionNo` |
| Return URL | Only for showing the result in the app; it never changes a payment (the pages say so) |
| Status query | `POST https://sandbox.vnpayment.vn/merchant_webapi/api/transaction`, JSON, `vnp_Command=querydr`, checksum over `vnp_RequestId|vnp_Version|vnp_Command|vnp_TmnCode|vnp_TxnRef|vnp_TransactionDate|vnp_CreateDate|vnp_IpAddr|vnp_OrderInfo`; `vnp_IpAddr` is our server's IP here |
| Refund | Same URL, `vnp_Command=refund`, **`vnp_TransactionType=02` (full)**, `vnp_Amount` = total × 100, `vnp_TransactionNo`, `vnp_TransactionDate`, `vnp_CreateBy` (we send `system` or the Finance user), checksum over `vnp_RequestId|vnp_Version|vnp_Command|vnp_TmnCode|vnp_TransactionType|vnp_TxnRef|vnp_Amount|vnp_TransactionNo|vnp_TransactionDate|vnp_CreateBy|vnp_CreateDate|vnp_IpAddr|vnp_OrderInfo`. Code 94 = a refund of it is in progress (keep REFUND_PENDING), 95 = refused (count as a failed attempt) |
| Amount | Always × 100 in both directions; the adapter converts, the rest of the code keeps VND |
| Payout | None on the pages read: `MANUAL_BATCH` |

### ZaloPay (priority 2)

The mapping read on 2026-11-24 is in `docs/plans/transaction-plan.md`, section "Payment providers", and moves here unchanged at P0: key1 signs create, query, refund and refund query (HMAC-SHA256); key2 verifies the callback over the raw `data` string; `app_trans_id` = `yymmdd_` (GMT+7) + our code, at most 40, unique; `expire_duration_seconds` = 900; reply `{"return_code":1,"return_message":"success"}` only after applying; refund `m_refund_id` = `yymmdd_<app_id>_<refund code>`, result through the refund query; no payout API. Not confirmed: hosts and paths, sandbox keys, callback IPs, retry schedule.

### MoMo (priority 3)

Not built. Before its adapter: read the official signature, test-environment and refund pages (they returned 403 to the planning tool), confirm how test keys are obtained, then add the adapter and its contract test.

## Money and ledger

| Business event | Journal type | Debit | Credit |
|---|---|---|---|
| Safe Payment captured (SUCCEEDED_HELD) | CAPTURE | GATEWAY_CLEARING total | ESCROW_LIABILITY total |
| Released when COMPLETED (RELEASED) | RELEASE | ESCROW_LIABILITY total | SELLER_PAYABLE amount (owner = seller); PLATFORM_FEE_REVENUE fee |
| Payout paid (PAID) | PAYOUT | SELLER_PAYABLE amount | GATEWAY_CLEARING amount |
| Refund started (REFUND_PENDING) | REFUND_REQUEST | ESCROW_LIABILITY total | REFUND_PAYABLE total (owner = buyer) |
| Refund done (REFUNDED) | REFUND_SETTLE | REFUND_PAYABLE total | GATEWAY_CLEARING total |
| Correction | REVERSAL | the opposite of the reversed lines, `reverses_entry_id` set | |

With price 500 000 and fee 10 000 this is exactly the appendix D table. VietQR and CASH create no ledger lines (BR-10: the platform never holds that money). A refund that ends REFUND_FAILED keeps REFUND_PAYABLE open until Finance settles it.

## Flows

| # | Flow (UC, screen) | Steps |
|---|---|---|
| FP1 | Choose the method (UC-PM-01, A22/A23) | `GET /transactions/{id}/payment-options` → CASH, BANK_TRANSFER_QR (enabled only with a seller payout account), SAFE_PAYMENT (enabled inside the limits; shows price, fee, total and the provider); `PUT /transactions/{id}/payment-method` (buyer, ACCEPTED, price > 0; voids a QR; 409 after a Safe Payment started). A transaction nobody chose completes as CASH |
| FP2 | Payout account (UC-PM-02, A24) | `GET /users/me/payout-account` (masked); `PUT` with bank BIN, number, holder name and the password; a change starts the 24 h payout lock |
| FP3 | VietQR (UC-PM-03/04, A23) | `POST /transactions/{id}/payments/vietqr` → QR payload, memo `HL-<code>`, amount, the seller's bank and masked number; the buyer pays in a bank app; the seller taps "Đã nhận tiền" → `POST /payments/{id}/confirm-received` → CONFIRMED_BY_SELLER and a system message; if the seller never confirms, the transaction still completes (FR-TX-08) |
| FP4 | Safe Payment (UC-PM-05, A23) | `POST /transactions/{id}/payments/safe` (`Idempotency-Key`) → PENDING with `paymentUrl` and `expiresAt`; the app opens the provider page; the provider sends the IPN; SUCCEEDED_HELD, CAPTURE journal, `PaymentSucceeded`, the seller is told to deliver; the app polls `GET /payments/{id}` or waits for the notification |
| FP5 | IPN (UC-PM-07) | Store raw → adapter verifies → find the payment by the provider order id → check amount and state → apply under the row lock → reply. A duplicate is DUPLICATE and answered as success; a forged one is REJECTED and answered as the provider's "invalid signature"; a success for an EXPIRED or VOIDED payment is recorded as IGNORED with the reason and listed for Finance |
| FP6 | No IPN | 5 minutes after creation, every minute until 5 minutes after `expires_at`: `queryOrder`; PAID applies like an IPN; past the end without payment → EXPIRED and `PaymentExpired` |
| FP7 | Release and payout (UC-SY-13) | On `TransactionCompleted`: if HELD and not on hold → RELEASED, RELEASE journal, `PaymentReleased`, a payout PENDING with `scheduled_at` = max(now, lock end); no payout account → stays PENDING and the seller is reminded; Finance marks a batch paid → PAID, PAYOUT journal, `PayoutPaid` |
| FP8 | Refund (FR-PM-08) | On `TransactionCancelled` or `TransactionExpired` (sanctions arrive as cancellations): QR_ISSUED → VOIDED; HELD → REFUND_PENDING, REFUND_REQUEST journal, a `refunds` row, the provider call; retries with back-off; done → REFUNDED, REFUND_SETTLE journal, `RefundCompleted`; out of attempts → REFUND_FAILED, `RefundFailed`, a Finance task |
| FP9 | History and receipt (UC-PM-06, A25) | `GET /payments?cursor=` (only the caller's, as payer or payee) and `GET /payments/{id}` with amount, fee, total, method, provider, status, times, counterpart, refunds and payout; the amounts equal the ledger |
| FP10 | Finance (FR-AD-09, PD-10) | `GET /admin/payments`, `GET /admin/refunds?status=REFUND_FAILED`, `POST /admin/refunds/{id}/retry`, `POST /admin/payouts/batches` (collect PENDING payouts past their lock into a batch, CSV with masked numbers), `POST /admin/payouts/batches/{ref}/mark-paid`; every action audited |

## Decisions to confirm

| # | Question | Recommendation | Why |
|---|---|---|---|
| PD-1 | Module boundary with Transaction | `payment` depends on `transaction`, never the reverse. Payment reads prices, parties, state and `on_hold` through `transaction.TransactionLookup` and writes the status copy with `transaction.TransactionPaymentStatus.record(transactionId, status)` (same as D1 of the transaction plan) | Listeners both ways would be a module cycle |
| PD-2 | Provider order | VNPAY (P2 + manual test), ZaloPay (P2, manual test when keys arrive), MoMo later | User request "easy and free first"; recorded in the SOT (`tab:providers`) |
| PD-3 | Webhook replay rule (NFR-32 said "5-minute replay window"). **Accepted; NFR-32, FR-PM-05, ch5 and ch4_tail updated in the SRS v1.1** | Signature + dedup by the provider transaction id + the payment state decide; a replay never changes anything. The provider's own time is checked only where it signs one (ZaloPay `server_time`, VNPAY `vnp_PayDate` is in the signed set): a callback whose payment time is older than the order lifetime + 5 minutes is not applied and the status query decides. **Proposed SOT update of NFR-32** once you agree | VNPAY retries a callback for up to 50 minutes and ZaloPay "up to 3 times"; a strict 5-minute window on the arrival time would refuse legitimate retries. NFR-32's measurable target (forged, modified and replayed callbacks change nothing) still holds |
| PD-4 | Encryption of the account number | AES-256-GCM, random 96-bit IV stored in front of the cipher text, key `PAYMENT_AES_KEY` (32 bytes, base64); never logged, returned or exported in clear; no key rotation in R1 | FR-PM-02, NFR-14 |
| PD-5 | Ledger enforcement | Triggers: `BEFORE UPDATE OR DELETE` raises; a `DEFERRABLE INITIALLY DEFERRED` constraint trigger checks Σ debit = Σ credit per `journal_id` at commit; the application checks too | FR-PM-06 acceptance |
| PD-6 | Bank list | `banks.json` on the classpath (name, short name, BIN), loaded at startup; checked against the current NAPAS list in P0 | No bank table in the dictionary |
| PD-7 | Money | `bigint` VND; fee = `round(amount × 0.02)` half up; provider conversions (VNPAY × 100) only inside the adapter | FR-PM-04: 500 000 → 510 000 |
| PD-8 | Refund retries | 6 attempts: at once, +1 min, +5 min, +30 min, +2 h, +6 h; then REFUND_FAILED. A provider "in progress" answer (VNPAY 94, ZaloPay -1/-16) is not a failed attempt | "back-off luỹ thừa" without numbers in the SRS; constants named in code, a parameter later if needed |
| PD-9 | Payout channel | `MANUAL_BATCH` for every provider in R1 (none has a payout API on the pages read) | FR-PM-07 allows it |
| PD-10 | Finance operations without the Admin Console | Build the backend endpoints under `/api/v1/admin/...` now, allowed to the existing ADMIN role (FINANCE role arrives with the Admin Console), audited through the existing audit log; the W08 screens stay with the Admin Console (PM-W2) | Without them no payout can ever be marked paid and no failed refund retried, so FR-PM-07/08 could not be tested end to end |
| PD-11 | Late success (paid after EXPIRED or VOIDED). **Accepted: automatic refund; FR-PM-05 exceptions updated in the SRS v1.1** | Record the callback as IGNORED with reason `LATE_SUCCESS`, create a refund row with reason `TRANSACTION_EXPIRED` and requested_by NULL so the money goes back automatically, and list it for Finance | FR-PM-05 says "ghi nhận và gắn cờ cho Finance hoàn tiền"; an automatic refund is the safe default; say if you prefer Finance to start it by hand |
| PD-12 | Names where the SRS gives none | `PAYMENT_METHOD_UNAVAILABLE` 409, `INVALID_BANK` and `INVALID_ACCOUNT_NUMBER` 400, `PAYMENT_NOT_FOUND` 404 | FR rows say only "400" or "tuỳ chọn bị tắt" |
| PD-13 | Who sees what | The buyer and seller see the payment; the seller sees the buyer's name, the buyer sees the seller's bank short name and the masked number; Finance sees everything masked | Access matrix rows for payments and payout accounts |
| PD-14 | Local callbacks | Document a free HTTPS tunnel (cloudflared quick tunnel, or ngrok free) for the manual test; the webhook path is public, protected by the signature and an optional IP allow-list property per provider | Providers cannot reach `localhost`; VNPAY requires SSL for the IPN |

Readings of the SRS taken without a question:

- **R1** — A free item (price 0) offers no method; `payment-options` returns CASH only with a reason (BR-09).
- **R2** — `transactions.payment_status` takes the payment's status values; NONE when there is no payment (CASH or nothing chosen).
- **R3** — One live payment per transaction (QR_ISSUED, PENDING or SUCCEEDED_HELD); after FAILED or EXPIRED a new one may be created (UC-PM-05 A3), and the method may then change (A4).
- **R4** — Release needs COMPLETED, HELD and `on_hold = false`; if a dispute is open at completion time, release waits for the resume (FR-PM-09).
- **R5** — A sanction cancels the open transactions (Transaction, FR-TX-15) and the refund follows from `TransactionCancelled` with reason `SANCTION` when the cancellation says so.
- **R6** — The payout account is deleted with the account when no payout waits for it (retention table); payments and the ledger are kept (10 years).

## Waits for other modules

| ID | Waiting feature | Waits for | Stand-in now | Hook built now | Closed by |
|---|---|---|---|---|---|
| PM-W1 | Refund when a dispute is upheld; `PAYMENT_ALREADY_RELEASED` for Moderation (FR-MD-07) | Moderation | No dispute refund | Facade `payment.RefundRequests.request(transactionId, reason, requestedBy)` | Moderation |
| PM-W2 | W08 Finance screens; FINANCE role (FR-AD-09) | Admin Console | Admin endpoints for the ADMIN role (PD-10) | `payment.FinanceOperations`, admin endpoints | Admin Console |
| PM-W3 | FR-PM-11 reconciliation (R2), FR-PM-13 tax (Won't) | R2 | Not built | Ledger and payout leave room | R2 |
| PM-W4 | VNPAY account (yours), ZaloPay keys (from ZaloPay), MoMo docs; gateway disbursement | You and the providers | `SandboxPaymentGateway` | Port, registry, contract tests | P6 per provider |
| PM-W5 | Push sent from the `worker` role for payment jobs (ADR-12) | Platform | Jobs run in the single app | Jobs are separate classes | Platform task |

Register rows this module closes: ID-W3 (payment part: HELD money, pending refunds or payouts block account deletion, P3), NT-W2 (payment notifications in chat, P5).

## Phases

Each phase re-reads its SRS passages, ends with `./gradlew build` green, passes the dependency gate (skill step 13) and, from P0, the **manual setup and test of the new technologies** (skill step 14: the AES key, VNPAY, ZaloPay, the tunnel). No commits; ask before each next phase.

### P0. Groundwork (can start before Part A is finished)

- V18: the six tables, CHECKs, UKs, partial unique indexes, the ledger triggers (PD-5), parameter seeds that are missing.
- `payment/package-info.java` (allowed: shared, identity, transaction); `chat` adds `payment`.
- Error codes, `ApiPaths`, webhook paths public in `SecurityConfig`.
- Configuration classes: `PaymentProperties` (`enabled-providers`, `default-provider`, `providers.<code>.*`), secrets from the environment; `.env.example`, `deploy/.env.example`, `deploy/docker-compose.yml`.
- `banks.json` and its check against NAPAS (PD-6).
- **Manual setup guide** as `docs/setup-local.md` section 10 (text in "Manual setup and test" below), and the `PAYMENT_AES_KEY` part of it run for real.
- Schema test: every CHECK, UK and partial index; UPDATE and DELETE on `ledger_entries` refused; an unbalanced journal refused at commit.

### P1. Domain (pure Java, test-first)

| Class | Responsibility | Key tests |
|---|---|---|
| `PaymentStatus`, `Payment` | `tab:sm-payment` for both methods, version | Every edge; QR_ISSUED → VOIDED; PENDING → EXPIRED at 15 minutes; HELD → RELEASED only when allowed; no edge out of REFUNDED, RELEASED, VOIDED, FAILED, EXPIRED |
| `PayoutStatus`, `Payout` | `tab:sm-payout`, lock | PENDING before the lock end stays; FAILED → PENDING |
| `Refund`, `RefundSchedule` | PD-8 | Attempt times; an "in progress" answer keeps the attempt count |
| `SafePaymentPricing` | Fee and limits | 500 000 → 10 000 and 510 000; 9 999 and 50 000 001 refused, 10 000 and 50 000 000 accepted; rounding half up (e.g. 12 345 → 247) |
| `LedgerJournal`, `Journals` | The six journal builders | The five rows of appendix D; **property test (NFR-27)**: random sequences of capture, release, refund request, refund settle, payout, failures and retries keep every journal and every account sum at zero and never release while on hold |
| `VietQrPayload` | EMVCo TLV with CRC16-CCITT (0x1021, init 0xFFFF), memo `HL-<code>` | A published reference payload and its CRC; amount and memo fields present |
| `AccountNumberCipher` | AES-256-GCM | Round trip; tampering fails; two encryptions differ; last4 |
| `PayoutAccount` | Bank BIN known, number digits 6 to 19, holder name upper case without accents | Each invalid case |
| `PaymentCode` | Short unique code used for `vnp_TxnRef`, `app_trans_id` and the VietQR memo | Length and alphabet fit every provider (VNPAY no special characters, ZaloPay 40 with the date prefix) |

### P2. Application and providers

- **Services:** `PaymentOptionsService`, `PaymentMethodService` (FP1), `PayoutAccountService` (FP2), `VietQrService` (FP3), `SafePaymentService` (FP4), `CallbackService` (FP5), `PaymentStatusPoller` (FP6), `ReleaseService` and `PayoutService` (FP7), `RefundService` (FP8), `PaymentQueries` (FP9), `FinanceService` (FP10).
- **Ledger:** `LedgerWriter` (one call per business event, inside the same transaction as the state change).
- **Providers:** `PaymentGateway`, `PaymentGatewayRegistry`, `SandboxPaymentGateway`, `VnpayGateway`, `ZaloPayGateway`; `PaymentGatewayContractTests` with one subclass per adapter; each real adapter also tested against a stub HTTP server and the examples of its docs.
- **Listeners:** `TransactionCompleted`, `TransactionCancelled`, `TransactionExpired`, `AccountDeleted`, each tested with the event delivered twice.
- **Concurrency:** the IPN and the poller can both see a success at the same moment; the payment row is locked and the second one finds the new state (test with two threads).
- **Correctness tests on PostgreSQL:** the same IPN 5 times changes the state once and writes one CAPTURE journal (FR-PM-05 acceptance); with a dispute open there is no RELEASED payment and no payout (FR-PM-09); one payout per released payment (FR-PM-07); refund amount = price + fee (FR-PM-08); the account number never appears in a response, a log line or the CSV (FR-PM-02, a test that scans the captured log output).

### P3. Public API for other modules

`RefundRequests` (PM-W1), `FinanceOperations` (PM-W2), `PaymentLookup` (for Transaction's detail screen through chat or the app), `AccountDeletionBlocker` implementation, the events. Tests: contracts, `ApplicationModules.verify()`.

### P4. Web

| Method and path | Success | FR / UC / screen |
|---|---|---|
| `GET /transactions/{id}/payment-options` | 200 | FR-PM-01, A22/A23 |
| `PUT /transactions/{id}/payment-method` `{method, version}` | 200 | FR-PM-01 |
| `POST /transactions/{id}/payments/vietqr` | 201 `{paymentId, qrPayload, memo, amount, bankShortName, maskedAccount}` | FR-PM-03 (`Idempotency-Key`) |
| `POST /payments/{id}/confirm-received` | 200 | FR-PM-03, UC-PM-04 (seller) |
| `POST /transactions/{id}/payments/safe` | 201 `{paymentId, provider, paymentUrl, amount, fee, total, expiresAt}` | FR-PM-04 (`Idempotency-Key`) |
| `GET /payments?role=&cursor=`, `GET /payments/{id}` | 200 | FR-PM-10, A25 |
| `GET /users/me/payout-account`, `PUT /users/me/payout-account` | 200 | FR-PM-02, A24 |
| `GET /banks` | 200 | A24 bank picker |
| `GET` or `POST /payments/webhooks/{provider}` | provider format | FR-PM-05, UC-PM-07 (public) |
| `GET /admin/payments`, `GET /admin/refunds`, `POST /admin/refunds/{id}/retry`, `POST /admin/payouts/batches`, `GET /admin/payouts/batches/{ref}.csv`, `POST /admin/payouts/batches/{ref}/mark-paid` | 200 | FR-AD-09 (ADMIN role, PD-10) |

Tests: status codes and RFC 9457 bodies; webhook tests per provider (valid, forged, modified, replayed, unknown order, wrong amount) with the provider's reply format; a test that the app's return URL changes nothing.

### P5. Closing rows inside `chat`

System messages ("Đã thanh toán (đang giữ hộ)", "Người bán xác nhận đã nhận tiền", "Đã hoàn tiền") and notifications (payment succeeded to both, refund to the buyer, payout to the seller) through `SystemMessagePoster` and `NotificationService` (NT-W2), each once per event.

### P6. Contract, manual tests, definition of done

`docs/api/payment-api.md` (FP1..FP10, A22–A25, W08 endpoints, provider notes for the app), `openapi.yml`, `docs/postman/nearby-payment.postman_collection.json` (with the sandbox webhook simulation); **manual tests run for real** as below, with the results written in the Verified paragraphs; checklist 07; build; status file, register, roadmap; report.

## Manual setup and test (skill step 14)

This text goes into `docs/setup-local.md` section 10 at P0 and is completed at P6 with what was really run.

### 10.1 Account number key (`PAYMENT_AES_KEY`)

1. Generate a key: `openssl rand -base64 32` (Git Bash) and put it in `.env` as `PAYMENT_AES_KEY=...`. Production: a different key in `deploy/.env`, kept in the secret store; losing it makes the stored numbers unreadable.
2. Test: save a payout account through `PUT /users/me/payout-account`; `GET` shows `•••• 6789`; in the database `select account_last4, length(account_number_enc) from payout_accounts` shows the last four digits and bytes, never the number; `grep` the backend log for the number finds nothing.

### 10.2 VNPAY sandbox (priority 1)

1. Open `https://sandbox.vnpayment.vn/devreg/` (it moves to the test merchant registration form). Fill the website name, the website address (any address you own, the tunnel address is fine), your email and a password. No company papers are asked.
2. Read the email from VNPAY: it has the **terminal code** (`vnp_TmnCode`), the **hash secret** (`vnp_HashSecret`), the sandbox payment URL, the merchant portal login and the test cards. Keep the secret out of git.
3. In `.env`:
   ```
   PAYMENT_ENABLED_PROVIDERS=SANDBOX,VNPAY
   PAYMENT_DEFAULT_PROVIDER=VNPAY
   VNPAY_TMN_CODE=<from the email>
   VNPAY_HASH_SECRET=<from the email>
   VNPAY_PAY_URL=https://sandbox.vnpayment.vn/paymentv2/vpcpay.html
   VNPAY_API_URL=https://sandbox.vnpayment.vn/merchant_webapi/api/transaction
   VNPAY_RETURN_URL=<the app deep link, or https://<tunnel>/payments/return for a browser test>
   ```
4. Start a tunnel to the local backend: `cloudflared tunnel --url http://localhost:8080` (free, no account) or `ngrok http 8080`; copy the `https://...` address.
5. In the sandbox merchant portal, terminal settings, set the **IPN URL** to `https://<tunnel>/api/v1/payments/webhooks/vnpay`.
6. Manual test, with expected results:
   - Create a Safe Payment for an ACCEPTED transaction of 500 000: the answer has `provider: VNPAY`, `total: 510000`, a `paymentUrl` on `sandbox.vnpayment.vn`.
   - Open the URL, pay with a test card from the email.
   - The backend log shows the IPN; `payment_webhook_events` has one APPLIED row; the payment is SUCCEEDED_HELD.
   - `select journal_id, sum(debit) - sum(credit) from ledger_entries group by journal_id` returns 0 for every journal; the CAPTURE journal is GATEWAY_CLEARING 510 000 / ESCROW_LIABILITY 510 000.
   - Replay the same IPN URL from the log with curl: answer `00`, `payment_webhook_events` gets a DUPLICATE row, nothing else changes. Change one digit of `vnp_Amount`: answer `97`, REJECTED, nothing changes.
   - Cancel the transaction: REFUND_PENDING, a refund call in the log, then REFUNDED and the two refund journals.
7. Troubleshooting: answer `97` for a real IPN means the hash string differs (URL-encoding of values, sort order, the secret); `01` means the `vnp_TxnRef` is not ours; no IPN at all means the IPN URL in the portal or the tunnel is wrong.

### 10.3 ZaloPay sandbox (priority 2)

1. Ask ZaloPay for sandbox credentials (their integration guide: send a phone number and email to ZaloPay BD); you receive AppId, key1, key2 and the sandbox merchant site.
2. In `.env`: `PAYMENT_ENABLED_PROVIDERS=SANDBOX,VNPAY,ZALOPAY`, `ZALOPAY_APP_ID`, `ZALOPAY_KEY1`, `ZALOPAY_KEY2`, `ZALOPAY_BASE_URL` (from the API Explorer), `ZALOPAY_CALLBACK_URL=https://<tunnel>/api/v1/payments/webhooks/zalopay`, `ZALOPAY_REDIRECT_URL=<app deep link>`.
3. Install the ZaloPay sandbox app (verification code 111111) or use an ATM test card from ZaloPay's test page.
4. Manual test as in 10.2 with provider ZALOPAY; callbacks can also be seen in the sandbox dev tool.

### 10.4 VietQR

Scan the QR of `POST /transactions/{id}/payments/vietqr` with two Vietnamese banking apps (FR-PM-03 acceptance): both fill the account, the amount and the memo `HL-<code>`. No money needs to move: cancel in the bank app.

## Order of work (small reviewable steps, each green)

1. P0 groundwork, the AES key part of the manual guide run for real.
2. P1 domain, the ledger property test first.
3. (after Part A T3) P2 options, method, payout account, VietQR.
4. P2 Safe Payment with `SandboxPaymentGateway`, callback, poller, release, refund, payout, Finance service.
5. P2 `VnpayGateway` with its contract and stub tests; then `ZaloPayGateway`.
6. P3 facades, P4 web, P5 chat.
7. P6 contract, the VNPAY manual test for real (needs your VNPAY sandbox account), ZaloPay when its keys arrive; report.

## Risks

| Risk | Mitigation |
|---|---|
| A hash string detail differs from the samples (VNPAY URL-encoding) | Contract test with the sandbox before declaring the adapter done; the troubleshooting row |
| A provider retries a callback after a crash before the commit | Raw event stored in its own transaction first; processing idempotent by the provider transaction id |
| Money stuck in REFUND_PAYABLE or SELLER_PAYABLE | Finance endpoints (PD-10) list them; the ledger shows them |
| Key leak | Secrets only in environment variables; never logged; separate sandbox and production keys |

## What I need from you

1. Register a VNPAY sandbox account (section 10.2, steps 1–2) when convenient; it is needed only at P6.
2. Ask ZaloPay for sandbox keys (10.3, step 1), needed only for its manual test.

## Implementation log (2026-12-01, worktree branch from 14c275a)

Readings and decisions taken while implementing (SRS re-read at every phase: `ch3_features.tex` payment section, `tab:sm-payment`, `tab:sm-payout`, `ch4_dd.tex` module payment, `tab:params`, error catalogue, UC-PM-05, appendix D, NFR-14/27/32, BR-09..12). None is a product decision that blocks; each takes the reading closest to the FR acceptance criteria.

| # | Reading or decision | Source |
|---|---|---|
| DEC-PM-4 | `payment_webhook_events` stores every callback, replays included (the manual test expects a DUPLICATE row); the UK of integrity rules 4.3 on `gateway_event_id` holds among APPLIED rows only (partial unique index), so a forged callback stored first can never block the genuine one | `ch4_tail.tex` integrity row "Toàn vẹn thực thể"; FR-PM-05 "lưu trước khi xử lý" |
| DEC-PM-5 | Append-only for callbacks: a trigger refuses any change of the stored callback and a second outcome; only `payment_id`, `processing_result`, `error_message`, `processed_at` are written, once. DELETE stays for the 24-month retention job | `ch4_tail.tex` "Chỉ thêm"; retention table |
| DEC-PM-6 | `payouts.payout_account_id` may be NULL while PENDING (CHECK: not NULL once PROCESSING); the seller's current account is attached when the payout joins a batch | FR-PM-07 "Chưa có tài khoản nhận tiền: payout giữ PENDING" vs dictionary NN |
| DEC-PM-7 | Bank list (PD-6): `src/main/resources/payment/banks.json`, the 48 banks with `transferSupported = 1` of the public NAPAS/VietQR list `api.vietqr.io/v2/banks` fetched on 2026-12-01 | FR-PM-02 "ngân hàng trong danh sách NAPAS" |
| DEC-PM-8 | R1 builds VNPAY and SANDBOX only; ZaloPay is deferred (release plan `release-r1-ship-plan.md` scopes "Safe Payment with VNPAY"); the registry and the contract tests leave room for it | `tab:providers`; release plan |
| DEC-PM-9 | A PENDING Safe Payment whose transaction is cancelled or expires becomes EXPIRED with `failure_code = TRANSACTION_CANCELLED` (`tab:sm-payment` has no PENDING → VOIDED edge for Safe Payment); a later success is a late capture: it keeps EXPIRED/FAILED, writes CAPTURE + REFUND_REQUEST, and is refunded with reason TRANSACTION_CANCELLED or TRANSACTION_EXPIRED (PD-11). A success while the transaction already ended is refunded at once | UC-PM-05 E6; FR-PM-05 exceptions |
| DEC-PM-10 | Two events named here because the SRS names none: `TransferConfirmed` (UC-PM-04, chat message "Người bán xác nhận đã nhận tiền") and `PayoutAccountRequired` (FR-PM-07 "nhắc người bán"), with the new notification type `PAYOUT_ACCOUNT_REQUIRED` | appB events table |
| DEC-PM-11 | Re-authentication reuses identity's `CURRENT_PASSWORD_INVALID` (400) through the new facade `identity.PasswordConfirmation` instead of a new `REAUTHENTICATION_FAILED` (plan: "identity's code if one exists") | FR-PM-02 "Sai xác thực lại: từ chối" |
| DEC-PM-12 | VNPAY: the signed string uses URL-encoded (US-ASCII) values sorted by name, as the merchant sample does; querydr and refund requests are signed over the `|`-joined lists of the plan; their **responses** are read over TLS from the configured host and their checksum is not verified in R1 (the field order is not on the pages read). To confirm in the P6 manual test with a real sandbox account (PM-W4) | Plan "VNPAY mapping", risk row 1 |
| DEC-PM-13 | Every save of a payout account, the first one included, sets `payout_locked_until = created_at + 24 h` (dictionary text); a payout is batched only when its seller's current account is past that time | `ch4_dd.tex` `payout_locked_until`; FR-PM-02 acceptance |
| DEC-PM-14 | The payout batch CSV carries masked account numbers only (FR-PM-02 "không xuất hiện dạng rõ trong … tệp xuất"); Finance makes the transfers in the bank portal. Finance actions are recorded on the rows (`marked_paid_by`, `requested_by`) and in the log; `audit_log` rows wait for the Admin Console, which rebuilds that table (V21, PM-W2) | FR-PM-02; moderation-admin plan |
| DEC-PM-15 | Without `PAYMENT_AES_KEY` the app starts and payout-account calls answer 503 `PAYOUT_ACCOUNT_UNAVAILABLE` (name chosen); a malformed key stops the start. A deleted account's payout rows are deactivated and their cipher text shredded (payments refer to them, so they are not deleted) | NFR-14; retention table, plan R6 |
| DEC-PM-16 | `GET /users/me/payout-account` answers 204 when there is none; the batch CSV is at `/admin/payouts/batches/{ref}/csv` (plan wrote `{ref}.csv`); the payout of a refused bank transfer is marked by `POST /admin/payouts/{id}/mark-failed` and goes back to PENDING on the seller's next account save (`tab:sm-payout` FAILED → PENDING) | Plan P4 table |

### P0 done (2026-12-01)

V18 (six tables, CHECKs including status-by-method, UKs, partial unique indexes, ledger append-only and deferred balance triggers, callback append-only trigger, 7 `payment.*` parameters), `payment/package-info.java` (shared, identity, transaction), `chat` allows `payment`, 13 error codes and 8 paths in separated blocks of `ErrorCodes`/`ApiPaths`, webhook paths public, `PaymentProperties` (`app.payment.*`, fails fast when VNPAY is enabled without its code or secret), env vars in `.env.example`, `deploy/.env.example`, `deploy/docker-compose.yml`, `docs/setup-local.md` section 10. Tests: `PaymentSchemaIntegrationTests` (every CHECK, UK, partial index, ledger triggers), `PaymentPropertiesTests`. Build green.

### P1 done (2026-12-01)

Domain in `payment.domain` (plain Java, JPA-mapped entities without Spring): `PaymentStatus` (`tab:sm-payment`, plus the Finance retry REFUND_FAILED → REFUND_PENDING of W08), `Payment` (both methods, late capture, release guard `ReleaseCondition`), `PayoutStatus`/`Payout` (`tab:sm-payout`, ready only past the account lock), `Refund`/`RefundSchedule`/`RefundAttempt` (PD-8: now, +1 min, +5 min, +30 min, +2 h, +6 h; "in progress" uses no attempt), `SafePaymentPricing` (half-up fee, limits), `ledger.Journals` (appendix D) with `LedgerJournal`/`LedgerLine` (balanced, one side per line, reversal), `VietQrPayload` (EMVCo + CRC-16/CCITT-FALSE), `PaymentCode`, `account.*` (`AccountNumberCipher` AES-256-GCM, `AccountNumber` that never prints in clear, `HolderName`, `Bank`, `Banks`, `PayoutAccount`). 106 tests including the NFR-27 property test (5 seeds × 300 random histories). Build green.

### P2 and P3 done (2026-12-01)

Services (`payment.application`): `PaymentMethodService` (FP1), `PayoutAccountService` (FP2), `VietQrService` (FP3), `SafePaymentService` (FP4), `CallbackService` + `PaymentSettlement` (FP5), `PaymentStatusQuery` (FP6), `ReleaseService` (FP7), `RefundService` (FP8), `PaymentQueries` (FP9), `FinanceService` (FP10), `PaymentBook` (journal + status copy + event per business event), `PaymentListeners`, `PaymentJobs` (status query, refunds, release sweep, callback retention). Port `application.gateway.PaymentGateway` + `PaymentGatewayRegistry`; adapters `infrastructure.gateway.VnpayGateway` and `SandboxPaymentGateway`. Transaction gained `TransactionPaymentStatus.recordMethod` and `Transaction.choosePaymentMethod` (SET_PAYMENT_METHOD history row); identity gained `PasswordConfirmation`. P3 public API in the module root: `RefundRequests` (PM-W1), `FinanceOperations` (PM-W2), `PaymentLookup`, the ten events; `PaymentModuleApi` implements `AccountDeletionBlocker` (ID-W3 payment part: `PAYMENT_HELD`, `PAYOUT_PENDING`). Tests: `PaymentFlowIntegrationTests`, `PaymentMoneyIntegrationTests` (same IPN 5 times → one CAPTURE; forged, modified, stale, unknown order, wrong amount; concurrent IPN + query; dispute holds release; one payout; refund = 510 000; 6 attempts → REFUND_FAILED → Finance retry; account number absent from responses, log and CSV; listeners with events delivered twice), `PaymentGatewayContractTests` with `SandboxPaymentGatewayTests` and `VnpayGatewayTests` (signed fixtures, stub HTTP server for querydr and refund; no real VNPAY call), `PaymentConfigurationTests`, `TransactionPaymentMethodTests`. Coverage: `payment.application` 89.9 % lines, `payment.domain` 100 %. `ApplicationModules.verify()` green. Build green.

### P4 done (2026-12-01)

Controllers in `payment.web`: `PaymentController` (7 endpoints, A22/A23/A25), `PayoutAccountController` (3, A24), `PaymentWebhookController` (GET and POST, public, provider-format replies), `FinanceController` (8, ADMIN, W08). Every endpoint has an explicit `operationId`; web records (`PaymentRequests.*`) have names unique across the code base. `PaymentApiIntegrationTests`: the FP1/FP3/FP4/FP9/FP2/FP5/FP10 flows with status codes, RFC 9457 bodies, Idempotency-Key replay and its 400, VERSION_CONFLICT, 403, 404 for strangers, 401, masked account in responses and CSV, signed and forged callbacks, unknown provider, ADMIN-only Finance. `OpenApiDocumentIntegrationTests` and `ModularityTests` green.

### P5 done (2026-12-01)

`chat.application.PaymentSystemMessages`: one SYSTEM message per event, keyed by the event (`PAYMENT_HELD` on `PaymentSucceeded`, `TRANSFER_CONFIRMED` on `TransferConfirmed`, `PAYMENT_REFUNDED` on `RefundCompleted`). `chat.notification.application.PaymentNotifications`: `PAYMENT_SUCCEEDED` to both parties, `PAYMENT_REFUNDED` to the buyer, `PAYOUT_SENT` and the new `PAYOUT_ACCOUNT_REQUIRED` to the seller, all opening A22. `PaymentChatIntegrationTests` (events delivered twice create one message and one notification per recipient). Closes CH-W1 (payment part) and NT-W2. Build green.

### P6 (contract part) done (2026-12-01)

`docs/api/payment-api.md` (FP1–FP10, endpoint details, events, waits, parameters, jobs, breaking changes: none), `docs/postman/nearby-payment.postman_collection.json` (27 requests, JSON validated, **not run**), links in `README.md` and `docs/prompts/README.md`, `docs/setup-local.md` section 10. **Not done here** (main session at merge time): `docs/api/openapi.yml` regeneration, `bootRun` manual checks, the VNPAY sandbox manual test (needs the user's VNPAY account, PM-W4), the tunnel, scanning a VietQR with two banking apps.

| # | Reading or decision | Source |
|---|---|---|
| DEC-PM-17 | Chat system-message kinds and notification texts for payment events chosen here (`PAYMENT_HELD`, `TRANSFER_CONFIRMED`, `PAYMENT_REFUNDED`; Vietnamese texts of plan P5) | FR-CH-08, FR-NT-01 |

Register rows (to copy into `references/01-project-status.md`): **closed** ID-W3 payment part (`PaymentModuleApi.pendingObligations`, test `PaymentMoneyIntegrationTests$Facades.deletionBlockers`), CH-W1 payment part and NT-W2 (`PaymentChatIntegrationTests`); **open** (hook shipped) PM-W1 (`RefundRequests`, test `PaymentMoneyIntegrationTests$Refunds.moderationFacade`), PM-W2 (`FinanceOperations` + admin endpoints), PM-W4 (port, registry, VNPAY adapter, SANDBOX), PM-W5 (jobs in `PaymentJobs`); **planned** PM-W3 (R2).

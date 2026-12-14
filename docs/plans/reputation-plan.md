# Plan: Reputation (`reputation`)

Status: **v1, 2026-12-01, approved** (D1–D10 accepted as recommended, DEC-RP-1). **R0–R5 and the R6 contract done 2026-12-01** (see "Done notes" at the end); register and status-file updates are left to the main session. Migration number reserved: **V19** (`docs/plans/release-r1-ship-plan.md`).

Sources (SOT = `docs-local/SRS_Hyperlocal_Marketplace_LaTeX/`; re-read the exact passages at the start of every phase):

| What | Where |
|---|---|
| Group description, `tab:sr-rp`, review state machine `tab:sm-review`, FR-RP-01..13 | `tex/ch3_features.tex` lines 2830–3184 |
| Forbidden transition "PUBLISHED, sửa đánh giá → 409"; access matrix row `reviews`; error catalogue `REVIEW_WINDOW_CLOSED`/`REVIEW_EXISTS`, `VALIDATION_FAILED`, `IDEMPOTENCY_*` | `tex/ch3_tail.tex` lines 24, 54, 89–95, 134 |
| Data dictionary: `reviews`, `review_tags`, `review_tag_selections`, `reputation_snapshots`, `user_trade_stats` | `tex/ch4_dd.tex` lines 601–690 |
| Integrity (UK, CHECK), retention ("giữ vô thời hạn; tên người đánh giá ẩn danh"), `tab:params` lines 106–119 and `dispute.window_days` line 122, schema delta V6/V8 lines 190–191 | `tex/ch4_tail.tex` |
| UC index (UC-RV-01..03, UC-SY-01, 04, 17, UC-AC-11), full UC-RV-01, UC-AD-06 (dispute outcomes) | `tex/appC.tex` lines 19, 69–71, 97, 100, 113, 367–382, 421–440 |
| Events (lines 15, 17, 27, 29, 32–37), jobs UC-SY-01/04/17 (47, 50, 63), ADR-06, metric "Điểm uy tín R" (98) | `tex/appB.tex` |
| Algorithm "Điểm uy tín" and `tab:rep-example` (9 test vectors) | `tex/appD.tex` lines 4–37 |
| OI-05 (5 tiers), OI-06 (`reputation.c_*` keys) | `tex/appF.tex` lines 12–13 |
| BR-01, BR-02, BR-03, BR-13 | `tex/appG.tex` lines 8–10, 20 |
| FR-ID-12/13 (profile trust panel, public profile), FR-TX-10/11 (late cancel and no-show −2), FR-MD-03/07 (report −5, disputes freeze/reverse) | `tex/ch3_features.tex` |
| Screens A11, A26, A31; NFR-08 (event → `ReputationUpdated` p95 ≤ 10 s) | `tex/ch5.tex` lines 45, 60, 65; `tex/ch6.tex` lines 76–84 |

## Scope

### Functional requirements

| FR | Name | Priority / release | In scope |
|---|---|---|---|
| FR-RP-01 | Initial score 50 / NEW on `UserRegistered` | M / R1 | Yes |
| FR-RP-02 | Submit review (1–5 stars, tags by star band, would-trade-again, comment ≤ 500, within 14 days) | M / R1 | Yes |
| FR-RP-03 | One review per (transaction, reviewer), no self review, R1 always PENDING | M / R1 | Yes |
| FR-RP-04 | Conditional publication (other side reviews, or 3 days), edit only while PENDING | S / R1 | Yes (edit: D5) |
| FR-RP-05 | Public display: stars, positive tags, comment; negative tags never public | S / R1 | Yes |
| FR-RP-06 | Weight w = 0.5^(age/90) × c | M / R1 | Yes (GPS factor stays 1.0 until R2, RP-W6) |
| FR-RP-07 | S = (C·0.5 + Σw·r)/(C + Σw), R = clamp(100·S − P, 0, 100) | M / R1 | Yes |
| FR-RP-08 | Five tiers NEW, CAUTION, STANDARD, TRUSTED, HIGHLY_TRUSTED | M / R1 | Yes (closes OI-05) |
| FR-RP-09 | Idempotent recompute on events, snapshot row each, nightly 03:00, `ReputationUpdated` ≤ 10 s | M / R1 | Yes |
| FR-RP-11 | Exclude hidden/overturned reviews, remove reversed penalties | S / R1 | Yes: the reputation side (facade, D1); the deciding screens are Moderation |
| FR-RP-10 | Trade stats (response rate, median response, retrade rate) | C / R2 | No (RP-W5) |
| FR-RP-12 | GPS meeting confirmation (c × 1.2) | C / R2 | No (RP-W6) |
| FR-RP-13 | Reply to a review | C / R2 | No (`reply_text` column created, unused) |

### Use cases, screens, events, jobs

- **UC:** UC-RV-01 (full spec, main flow 1–10, A1–A5, E1–E5), UC-SY-01 (recompute: events + nightly 03:00), UC-SY-04 (publish pending: on `ReviewSubmitted` + every 15 min), the reputation part of UC-AC-11 (public profile) and UC-AC-10 (trust panel). Out: UC-RV-02 (C/R2, but see D5), UC-RV-03, UC-SY-17 (R2).
- **Screens:** A26 (review the partner), data for A11 (public profile: score, tier, published reviews with positive tags), A31 (trust panel: score, tier, published reviews, completed count, response rate "—"), A22 (the "Đánh giá" entry, A4), A10 seller card (score/tier copy in listing).
- **Events produced:** `ReviewSubmitted`, `ReviewPublished`, `ReviewHidden`, `ReputationUpdated` (appB 32–34), plus `ReviewWindowOpened` (name chosen, D9).
- **Events consumed:** `identity.UserRegistered` (FR-RP-01), `transaction.TransactionCompleted` (window, invite, completed count; TX-W5), `transaction.NoShowConfirmed`, `transaction.LateCancellationRecorded` (TX-W4). `ReportUpheld`, `DisputeResolved`, the moderator hide (appB 36–37, `tab:sr-rp`) arrive through the facade `ReviewModeration` instead of events (D1). `AccountDeleted`: no data change (reading S10).
- **Jobs:** `ReviewPublicationJob` (UC-SY-04, every 15 min), `PenaltyActivationJob` (late cancellations after the dispute window, every 15 min, D3), `NightlyRecomputeJob` (UC-SY-01, 03:00 `Asia/Ho_Chi_Minh`).

### Tables (V19, rebuilt to the dictionary; V6 is stale)

`reviews` (20 columns incl. `reviewer_role`, `would_trade_again`, `c_factor` numeric(4,3), `auto_confirmed`, `gps_confirmed`, `transaction_completed_at`, `publish_at`, `published_at`, `hidden_at`, `hidden_reason`, `reply_text`, `replied_at`, `version`; UK (`transaction_id`, `reviewer_id`); CHECK reviewee ≠ reviewer; status CHECK PENDING/PENDING_MODERATION/PUBLISHED/HIDDEN), `review_tags` (smallint identity, `code` UK, `label`, `polarity`, `applies_to`, `sort_order`, `active`), `review_tag_selections` (PK review+tag, FK cascade), `reputation_snapshots` (16 columns, tier CHECK of 5 values, `trigger_type` EVENT/NIGHTLY/MANUAL, `trigger_event_id`), `user_trade_stats` (14 columns, R2 columns nullable and unused). Not in the dictionary: `reputation_penalties` (D2). Indexes: `reviews (status, publish_at)` for the job, `reviews (reviewee_id, status, published_at DESC, id DESC)` for A11 paging, `reviews (reviewer_id, reviewee_id, created_at)` for the same-pair rule, `reputation_snapshots (user_id, computed_at DESC)`, partial UK `reputation_snapshots (user_id, trigger_event_id) WHERE trigger_event_id IS NOT NULL` (D8).

### Parameters (`tab:params`, verbatim)

`review.window_days` = 14, `review.publish_delay_days` = 3, `reputation.baseline_score` = 50, `reputation.prior_weight_c` = 3, `reputation.half_life_days` = 90, `reputation.c_gps_confirmed` = 1.2, `reputation.c_auto_confirmed` = 0.8, `reputation.c_same_pair` = 0.5, `reputation.same_pair_window_days` = 30, `reputation.penalty_report` = 5, `reputation.penalty_noshow` = 2, `reputation.tier_trusted / highly / caution` = 70 / 85 / 40 (split into three keys, reading S1), `reputation.highly_trusted_min_trades` = 10, `reputation.new_min_reviews` = 3. Also needed: `dispute.window_days` = 7 (FR-MD-07, seeded here if missing, D3). V19 renames the stale V8 keys `reputation.gps_confirmed_weight` → `reputation.c_gps_confirmed` and `reputation.same_pair_weight` → `reputation.c_same_pair` (OI-06) and seeds the missing ones.

### Error codes

| Code | HTTP | When (source) |
|---|---|---|
| `REVIEW_WINDOW_CLOSED` | 422 | More than 14 days after COMPLETED (FR-RP-02, catalogue, UC E1) |
| `REVIEW_EXISTS` | 409 | Second review for the same transaction (FR-RP-03, UC E2) |
| `TX_STATE_CONFLICT` | 409 | Transaction not COMPLETED (FR-RP-02 verbatim, UC E3; not in the catalogue, D6) |
| `TRANSACTION_NOT_FOUND` (existing) | 404 | Not a party, unknown transaction (FR-RP-03 "403/404", UC E4 404, FR-ID-18) |
| `VALIDATION_FAILED` (existing) | 400 / 422 | 400 format (stars outside 1–5, comment > 500, unknown fields); 422 tag outside the star band, wrong role, inactive or unknown tag (FR-RP-02, UC E5, D6) |
| `INVALID_REVIEW_STATE` (new name) | 409 | Edit a review that is not PENDING (FR-RP-04 "409", `tab:invalid-transitions`) |
| `REVIEW_NOT_FOUND` (new name) | 404 | Unknown review, or another user's review on edit |
| `ACCESS_DENIED` (existing) | 403 | Account not ACTIVE (UC-RV-01 precondition) |
| `IDEMPOTENCY_KEY_REQUIRED` / `IDEMPOTENCY_CONFLICT` (existing) | 400 / 409 | Submit without or with a reused key (UC step 6) |
| `VERSION_CONFLICT` (existing) | 409 | Stale `version` on edit |

## Current state and gaps

- **Exists:** `reputation/package-info.java` (`allowedDependencies = shared, identity, transaction`), nothing else. V6 `reviews` (status default PUBLISHED, no PENDING, no tags, role, c_factor, publish_at, version) and `reputation_snapshots` (3 tiers, `review_count`, no S/Σw/penalty inputs/trigger): **stale** (schema delta "Chưa áp dụng", OI-05). V8 seeds 6 reputation keys, two with the stale names (OI-06), 9 keys missing. V2 `disputes.reputation_reversed` exists (Moderation owns it).
- **Ready to use:** `identity.UserRegistered`, `AccountStanding`, `UserSummaries` (deleted → "Người dùng đã xoá"), `AppParameters`; `transaction.TransactionCompleted` (has `autoConfirmed`), `NoShowConfirmed`, `LateCancellationRecorded`, `TransactionLookup` (`find`, `completedCount`); `listing.SellerScores.update(sellerId, score, tier)` (validates the 5 tiers), `ListingLookup`; chat `NotificationType.REVIEW_INVITE` / `REVIEW_PUBLISHED` reserved (NT-W3), the `TradeNotifications` listener pattern, `SourceEventId` (UUID v5); `@Idempotent`; cursor helpers from listing/chat.
- **Missing:** everything else: the five tables + penalties, tag seed, the calculator, services, three jobs, facades/SPIs, 6 endpoints, contract. `TransactionSnapshot` has no `completedAt`/`autoConfirmed`, `TransactionLookup` has no per-role counts (D4). Identity has no `ProfileReputation` SPI.

## Decisions to confirm

| # | Question | Recommendation | Why |
|---|---|---|---|
| D1 | How Moderation hides reviews and applies/reverses penalties (FR-RP-11, FR-MD-03, FR-MD-07, UC-AD-06) | Reputation exposes the facade `reputation.ReviewModeration` (hide review, read review for W03/W07, apply report penalty, hold/release/reverse a penalty, apply a no-show penalty after a rejected NO_SHOW dispute). Reputation never listens to Moderation; Moderation calls the facade in its own transaction | Moderation must read chat (`ReportableMessages`) and chat already depends on reputation; reputation listening to Moderation would close the loop moderation → chat → reputation → moderation. Same shape as DEC-LS-2 (`SellerScores` instead of listening to `ReputationUpdated`). appB/`tab:sr-rp` name events; the facade carries the same facts |
| D2 | Where penalties live | New table `reputation_penalties` (`id`, `user_id`, `kind` NO_SHOW/LATE_CANCEL/REPORT, `source_id` UK with kind, `occurred_at`, `effective_at`, `status` PENDING/APPLIED/HELD/REVERSED, `reversed_at`, `reason`). The `user_trade_stats` counters are copies of the APPLIED counts | FR-RP-09 "sự kiện đến hai lần: cùng giá trị" and FR-MD-03 "đúng một lần" need a dedup key; FR-RP-11 needs to reverse one penalty; FR-TX-10 needs a pending state. The dictionary has only counters |
| D3 | Late cancellation −2 "sau cửa sổ tranh chấp" (FR-TX-10 acceptance, BR-13) | Store PENDING with `effective_at = occurredAt + dispute.window_days` (7); `PenaltyActivationJob` applies due rows every 15 min. Until Moderation exists every late cancel is applied after 7 days (RP-W3). V19 seeds `dispute.window_days` if missing; Moderation reuses it | The transaction plan R6 already leaves this to Reputation; no-show is already confirmed after its 48 h contest, so it applies at once |
| D4 | Where review submission reads `completed_at`, `auto_confirmed`, per-role completed counts | Extend the transaction root API: `TransactionSnapshot` + `completedAt`, `autoConfirmed`; `TransactionLookup.completedCounts(userId)` → (asBuyer, asSeller). A small change in `transaction` (coordinate with the main session) | Authoritative and free of the async lag (a user may review seconds after completing, before the listener ran); no copy table outside the dictionary |
| D5 | Edit a PENDING review in R1? | Yes: `PATCH /reviews/{id}` with `version`; 409 `INVALID_REVIEW_STATE` once PUBLISHED | FR-RP-04 (S, **R1**) and `tab:sm-review` row "PENDING → sửa → PENDING" and `tab:invalid-transitions` require it; UC-RV-02 is marked C/R2 (contradiction; FR wins per reference 02 precedence). Small cost |
| D6 | Error statuses where the SRS gives two | 422 `REVIEW_WINDOW_CLOSED` (catalogue); 409 `TX_STATE_CONFLICT` (verbatim FR-RP-02); not a party 404 `TRANSACTION_NOT_FOUND`; format errors 400 `VALIDATION_FAILED` (DEC-LS-1 convention), tag-band/role mismatch 422 `VALIDATION_FAILED` with `errors[{field: "tagCodes"}]`; new names `INVALID_REVIEW_STATE` 409, `REVIEW_NOT_FOUND` 404 (as DEC-TX-16) | FR-RP-02 "409/422", "400/422"; FR-RP-03 "403/404"; UC E4/E5 pick 404/422 |
| D7 | Recompute on `TransactionCompleted` too? | Yes, both parties (trigger EVENT) | Tier HIGHLY_TRUSTED needs ≥ 10 completed trades (FR-RP-08 test 9/10); the FR-RP-09 trigger list omits it, so the tier would wait for 03:00 |
| D8 | Nightly run vs time decay ("lần chạy đêm cho giá trị giống hệt với người dùng không đổi") | Calculator is deterministic for (inputs, `asOf`); nightly writes a snapshot and calls `SellerScores`/publishes `ReputationUpdated` **only when score, tier or a count changed** vs the latest snapshot. Event snapshots dedup by `trigger_event_id` (UUID v5 of the event, partial UK), so a replay writes nothing | Decay changes R every day for users with reviews, so "identical value" can only mean "same inputs → same result" (SRS contradiction, reported). Avoids a row per user per night |
| D9 | Review invite and published notifications (NT-W3) | Reputation publishes `ReviewWindowOpened(transactionId, listingId, buyerId, sellerId, closesAt)` from its `TransactionCompleted` listener; chat sends `REVIEW_INVITE` to both; chat sends `REVIEW_PUBLISHED` to the reviewee on `ReviewPublished` | The window is reputation's rule (`tab:sr-rp` row 1); chat already may depend on reputation |
| D10 | Users who registered before the module ships | Lazy baseline: any read for a user without a `user_trade_stats` row returns 50/NEW; any event first inserts the baseline (row + snapshot, trigger EVENT). No backfill from `users` | Reading another module's table is forbidden (reference 04); there is no production data yet |

## SRS readings (where the LaTeX is silent or ambiguous)

- **S1** Key `reputation.tier_trusted / highly / caution` (`tab:params` 117) is one row for three keys: seed `reputation.tier_trusted` = 70, `reputation.tier_highly` = 85, `reputation.tier_caution` = 40.
- **S2** Window: accepted while `now ≤ completed_at + 14 days`; one second later is `REVIEW_WINDOW_CLOSED` ("ngày thứ 15 bị từ chối", FR-RP-02).
- **S3** Tags: polarity by stars (≥ 4 POSITIVE only, ≤ 2 NEGATIVE only, 3 both; FR-RP-02, UC step 4) **and** `applies_to` ∈ {role of the reviewee, BOTH} (dictionary); `active` only. Zero tags allowed (FR silent). Seed the nine codes of the dictionary: positive FRIENDLY "Thân thiện", PUNCTUAL "Đúng giờ", AS_DESCRIBED "Đúng mô tả" (SELLER), FAIR_PRICE "Giá hợp lý" (SELLER), QUICK_REPLY "Phản hồi nhanh"; negative LATE "Trễ hẹn", NOT_AS_DESCRIBED "Không đúng mô tả" (SELLER), RUDE "Thiếu lịch sự", NO_RESPONSE "Không phản hồi"; others BOTH. Labels other than "Đúng giờ" are proposals.
- **S4** Same-pair factor (FR-RP-06 "cùng cặp đánh giá nhau trong 30 ngày trước"): the same reviewer already reviewed the same reviewee in **another** transaction with `created_at` in the 30 days before, not HIDDEN. The mutual pair of one transaction never counts. c is fixed at submit time (`c_factor`) = product of applicable factors (auto-confirmed 0.8 from the transaction; GPS 1.2 never in R1).
- **S5** Age for decay is measured from `published_at` (appD "tuổi tính từ lúc công bố") in days with fractions, at the recompute instant.
- **S6** Rounding: R stored as numeric(5,2) HALF_UP; the tier is evaluated on the stored value; APIs return R with one decimal (appD "hiển thị một chữ số thập phân"), so `tab:rep-example` row 5 = 81.25 stored, 81.3 shown.
- **S7** Publication (UC-SY-04 "theo sự kiện"): done synchronously in the submit transaction when the counterpart review is PENDING (UC A1, both publish, two `ReviewPublished`); also when the counterpart review is already PUBLISHED. `published_at` = the actual publish time (job: run time, ≤ 15 min late, FR-RP-04 acceptance).
- **S8** FR-RP-04 visibility: before both are PUBLISHED, no endpoint returns the partner's review (A26 context shows only mine; A11 lists PUBLISHED only).
- **S9** FR-RP-05 "người được đánh giá chỉ thấy phản hồi tiêu cực dạng tổng hợp": `GET /users/me/reputation` returns counts per negative tag over the owner's PUBLISHED reviews, never linked to a review or reviewer. The tag catalogue endpoint (definitions only) is authenticated and is not review data.
- **S10** `AccountDeleted` (appB "ẩn danh hoá"): reputation stores ids only; reviews stay (retention "giữ vô thời hạn"), the author shows as "Người dùng đã xoá" through `UserSummaries`. No listener.
- **S11** UC-RV-01 "tài khoản ACTIVE": checked with `AccountStanding.requireActiveWithVerifiedPhone` (403 `ACCESS_DENIED`); the trading gate (area) is not required to review.
- **S12** `ReputationUpdated` reaches listing by the `SellerScores.update` call in the same transaction (DEC-LS-2), not by listing listening; the event is still published for future consumers.
- **S13** Concurrency: a recompute takes `SELECT … FOR UPDATE` on the user's `user_trade_stats` row, so two events for one user serialise and the latest snapshot is the latest computation.

- **S14** FR-MD-07 "tranh chấp mở đóng băng ảnh hưởng uy tín": `ModerationPenalties.freeze(disputeId, transactionId)` stores a `reputation_holds` row (not in the dictionary, like D2); while it is active the reviews and penalties of that transaction do not count; `unfreeze` releases it. The users recomputed are the transaction's parties and the holders of its penalties.
- **S15** The prior mean of FR-RP-07 ("C·0,5") is `reputation.baseline_score / 100`, so changing the baseline key moves the prior consistently; at the seeded 50 it is exactly 0.5.
- **S16** `ReviewPublished(reviewId, transactionId, reviewerId, revieweeId, publishedAt)` carries no `listingId`; chat reads the listing through `TransactionLookup` as for the other trade notifications (plan table listed `listingId`).
- **S17** Facade names follow the Moderation plan (MD-W1): `ReviewModeration.find/hide` and `ModerationPenalties.applyReportPenalty/reverseReportPenalty/freeze/unfreeze/reverse(transactionId, kind)`. There is no `restore` of a hidden review: `tab:sm-review` has no HIDDEN → PUBLISHED row (HIDDEN is terminal); "khôi phục điểm" is `reverse`. A rejected NO_SHOW dispute ends in `NoShowConfirmed` from Transaction (moderation plan R13), so there is no `applyNoShowPenalty`.
- **S18** Fields without a value are left out of JSON (project convention), so `responseRate` is absent rather than `null`; the app shows "—".
- **S19** `GET /users/{id}/reviews` for an unknown user answers an empty page; the profile endpoint itself answers 404.
- **S20** On A26 the partner's review (about the caller) shows only its positive tags, because the reviewee sees negative feedback only aggregated (FR-RP-05); the caller's own review shows every tag.
- **S22** *(2026-12-06, register RP-W5 partly closed)* FR-ID-12 (Must, R1) lists "tỉ lệ phản hồi" on the trust panel while its formula is FR-RP-10 (Could, R2). R1 builds the response rate only: the first non-system message of a conversation, sent by one member, counts for the other member; it is answered when that member sends a non-system message within 24 h (inclusive). The 30 days end 24 h before the run, so every counted message had its full 24 h. Computed by `ResponseRateJob` at 03:30 (UC-SY-17 time) from chat through the `reputation.ResponseRates` SPI; no message in the window → null ("—"). Shown on `GET /users/me` and the A31 panel only, because FR-ID-13 (public profile) does not list it. Median response, retrade rate and trade statistics stay R2.
- **S21** A26 `daysLeft` counts a started day (14 right after completion, 0 once closed); `closesAt` is the exact last instant.

## Module design (no cycles)

`reputation` → `shared`, `identity`, `transaction`, **`listing`** (new: `SellerScores`, `ListingLookup` for the A26 title; listing depends only on shared, identity, areaverification). `chat` already allows `reputation`. Moderation (later) → reputation.

| Root type | Kind | Used by |
|---|---|---|
| `identity.ProfileReputation` (+ record `ReputationSummary(score, tier, publishedReviewCount, completedTradeCount)`) | SPI defined **in identity**, implemented by reputation; default without impl 50/NEW/0/0 | Identity `GET /users/me` (A31), `GET /users/{id}` (A11): `reputation {score, tier, reviewCount, completedCount, responseRate: null}` (ID-W2) |
| `listing.SellerScores` | Existing facade, called after every snapshot that changes score/tier | LS-W7 |
| `reputation.ReviewModeration` | Facade: `find(reviewId)`, `hide(reviewId, moderatorId, reason)` (PUBLISHED/PENDING → HIDDEN, `ReviewHidden`, recompute), `applyReportPenalty(reportId, userId)`, `holdPenalty(sourceId)` / `releasePenalty(sourceId)` (open dispute freezes, FR-MD-07), `reversePenalty(sourceId, reason)`, `applyNoShowPenalty(appointmentId, userId)` (rejected NO_SHOW dispute). All idempotent, join the caller's transaction | Moderation (RP-W1..W4) |
| `reputation.ReputationLookup` | Facade: `current(userId)` | Chat/Moderation W-screens if needed |
| Events `ReviewSubmitted`, `ReviewPublished(reviewId, transactionId, reviewerId, revieweeId, listingId)`, `ReviewHidden`, `ReputationUpdated(userId, score, tier, triggerType)`, `ReviewWindowOpened` | Events | chat (NT-W3), future moderation (R2 banned words) |
| `transaction.TransactionSnapshot` + `completedAt`, `autoConfirmed`; `TransactionLookup.completedCounts` | Change in transaction (D4) | Reputation |

## Waits for other modules

### Rows this plan opens (copy to the register as **Planned**)

| ID | Waiting feature | Waits for | Stand-in now | Hook | Closed by |
|---|---|---|---|---|---|
| RP-W1 | FR-RP-11, `tab:sm-review` PUBLISHED → HIDDEN: moderator hides a review, REVIEW dispute upheld (UC-AD-06) | Moderation (FR-MD-02, FR-MD-07) | No hide path | `ReviewModeration.hide` | Moderation |
| RP-W2 | FR-MD-03 / FR-RP-07: −5 per upheld report, exactly once; reversal by a dispute | Moderation | P has no report part | `ReviewModeration.applyReportPenalty`, `reversePenalty` | Moderation |
| RP-W3 | FR-MD-07 / BR-13: an open dispute freezes a late-cancel or no-show penalty; upheld → reversed (`disputes.reputation_reversed`); rejected NO_SHOW dispute → penalty | Moderation | Late cancel applied after 7 days always; contested no-show never penalised | `holdPenalty`, `releasePenalty`, `reversePenalty`, `applyNoShowPenalty` | Moderation |
| RP-W4 | FR-MD-01 report target REVIEW (snapshot for W03) | Moderation | Not reportable | `ReviewModeration.find` | Moderation |
| RP-W5 | FR-RP-10 median response, retrade rate (response rate closed 2026-12-06, S22) | R2 (Chat data, UC-SY-17) | null ("—") | `user_trade_stats` R2 columns | R2 |
| RP-W6 | FR-RP-12 GPS factor 1.2 | R2 (Transaction) | `gps_confirmed` false | `reviews.gps_confirmed`, param `reputation.c_gps_confirmed` | R2 |
| RP-W7 | R2 banned words → PENDING_MODERATION (A5) | Moderation R2 | Always PENDING | Status in CHECK, `ReviewSubmitted` | R2 |

### Register rows this plan closes

| Row | How | Phase |
|---|---|---|
| ID-W2 | SPI `identity.ProfileReputation`; profiles show score, tier, review count, completed count (response rate stays R2 under RP-W5) | R3 |
| LS-W7 | `SellerScores.update` on every changed snapshot (events, nightly) | R2 (call), R3 (test) |
| LS-W8 (seller card part) | Real score/tier on the A10 card through the copy; reviews on A11 via `GET /users/{id}/reviews` | R3 |
| TX-W4 | Listeners `NoShowConfirmed` (−2 at once), `LateCancellationRecorded` (−2 after 7 days) | R2 |
| TX-W5 | Listener `TransactionCompleted`: window + `ReviewWindowOpened`, completed count, recompute | R2 (+ R5 invite) |
| NT-W3 | `REVIEW_INVITE`, `REVIEW_PUBLISHED` listeners in `chat.notification` | R5 |

## Phases

### R0. Groundwork

- **V19:** drop V6 `reviews` and `reputation_snapshots` (no production data) and create the five dictionary tables + `reputation_penalties` with every CHECK/UK/index above; seed `review_tags` (S3); rename the two stale keys, seed the missing params and `dispute.window_days` (insert only when absent).
- `ErrorCodes`: `REVIEW_WINDOW_CLOSED`, `REVIEW_EXISTS`, `TX_STATE_CONFLICT`, `INVALID_REVIEW_STATE`, `REVIEW_NOT_FOUND`. `ApiPaths`: review paths. `package-info`: add `listing`.
- Move the UUID v5 helper behind `SourceEventId` to `shared` (`shared.event.EventIds`) so chat and reputation share it (D8).
- Typed `ReputationParameters`, `ReviewParameters`.

### R1. Domain (pure Java, test-first, ≥ 80 % rule)

| Class | Responsibility | Key tests (SRS numbers) |
|---|---|---|
| `ReputationCalculator` | Pure `compute(List<WeightedReview>, PenaltyCounts, completedTrades, asOf, params)` → `ReputationResult(S, Σw, Σwr, P, R, tier)` | All 9 rows of `tab:rep-example` (50.0, 62.5, 75.0, 88.5, 81.3, 60.5, 55.0, 70.0, 68.0 with tiers); 90-day review w = 0.5; auto-confirmed w = 0.8 on publish day (FR-RP-06); P > 100·S clamps to 0, never outside [0, 100] (FR-RP-07); same inputs twice → equal result |
| `ReputationTier` | Enum + `of(R, publishedCount, completedTrades, thresholds)` | 39.99/40.00 (CAUTION/STANDARD), 69.99/70.00, 84.99/85.00, 9/10 trades, 2/3 reviews (FR-RP-08; the SRS 39,9/40,0 also) |
| `ReviewWeight` | w = 0.5^(age/half-life) × c | age 0, 90, 180 days |
| `CFactor` | Product of applicable factors | none 1.0; auto 0.8; same pair 0.5; both 0.4 |
| `StarRating`, `ReviewComment` | 1–5; ≤ 500 chars | 0, 1, 5, 6; 500/501 |
| `TagBand` | Polarity allowed per stars; role fit | 5★ + negative rejected (FR-RP-02 acceptance), 3★ both, 1★ positive rejected, SELLER-only tag on a buyer |
| `Review` | Entity: submit (PENDING, `publish_at` = created + 3 d), `edit` only PENDING, `publish(now)`, `hide(reason, now)` | `tab:sm-review` table: every allowed row; edit PUBLISHED → 409 `INVALID_REVIEW_STATE`; HIDDEN terminal |
| `ReviewWindow` | open while ≤ completed + 14 d | day 14 last second ok, +1 s rejected |
| `Penalty` | PENDING → APPLIED / HELD → APPLIED / → REVERSED | idempotent apply, reverse twice |

### R2. Application and infrastructure (Testcontainers PostGIS)

- **UC-RV-01 submit** (`ReviewService.submit`): account ACTIVE (S11) → transaction exists and caller is a party (else 404) → COMPLETED (else 409 `TX_STATE_CONFLICT`) → window (422) → not already reviewed (409; UK as last guard) → tags valid (422) → compute c (S4) → save PENDING + selections → publish `ReviewSubmitted` → counterpart review exists → publish both/this (S7). Returns the review with "visible after the partner reviews or 3 days".
- **FR-RP-04 edit** (D5): owner, PENDING, `version`; same validations.
- **UC-SY-04** `ReviewPublicationJob` (every 15 min, batch, each row in its own short transaction like `TradeJobs`): PENDING with `publish_at ≤ now` → PUBLISHED, `ReviewPublished`.
- **UC-SY-01** `ReputationRecomputer.recompute(userId, trigger, eventId, now)`: lock stats row (S13), lazy baseline (D10), load PUBLISHED reviews + APPLIED penalty counts + `completedCounts`, calculator, skip if `trigger_event_id` already stored (D8) or (nightly) unchanged, insert snapshot, update stats copy, `SellerScores.update`, publish `ReputationUpdated`.
- **Listeners** (`@ApplicationModuleListener`, each tested with the event delivered twice): `UserRegistered` → baseline (FR-RP-01: one snapshot); `ReviewPublished`/`ReviewHidden` (in-module) → recompute reviewee; `TransactionCompleted` → `ReviewWindowOpened` + recompute both (D7, TX-W5); `NoShowConfirmed` → penalty APPLIED + recompute; `LateCancellationRecorded` → penalty PENDING (D3).
- **Jobs:** `PenaltyActivationJob` (15 min), `NightlyRecomputeJob` (03:00 `Asia/Ho_Chi_Minh`, every `user_trade_stats` row, batches; `@Transactional run()` per batch rule in status file; `runAt(Instant)` tests).
- **Queries:** A26 context, A11 public list (cursor `published_at DESC, id DESC`, positive tags only, reviewer via `UserSummaries`), A31 own reputation + negative aggregate (S9).

### R3. Public API for other modules

`identity.ProfileReputation` (identity change: add the SPI with a `List<>` default, profile responses get `reputation`), its implementation in reputation; `ReviewModeration`, `ReputationLookup`; events; D4 change in `transaction`. Tests: SPI default (no impl → 50/NEW), real implementation through `GET /users/me` and `/users/{id}`, `SellerScores` copy visible on `GET /listings/{id}` seller card and in the relevant sort, facade idempotency (hide twice, reverse twice), `ApplicationModules.verify()`. Mark ID-W2, LS-W7, LS-W8 seller card, TX-W4, TX-W5 Closed; RP-W1..W4 Open.

### R4. Web

| Method and path | Success | FR / UC / screen |
|---|---|---|
| `GET /review-tags` | 200 active tags (code, label, polarity, appliesTo) | FR-RP-02, UC-RV-01 step 4, A26 |
| `GET /transactions/{id}/review` | 200 partner summary, listing title, completedAt, closesAt, daysLeft, canReview, myReview, partnerReview (only when PUBLISHED) | UC-RV-01 steps 1–2, A26, A22 (A4) |
| `POST /transactions/{id}/reviews` (Idempotency-Key) | 201 review PENDING (or PUBLISHED by A1) | FR-RP-02/03/04, UC-RV-01 |
| `PATCH /reviews/{id}` (`version`) | 200 | FR-RP-04 (D5) |
| `GET /users/{id}/reviews?cursor=&size=` (public, guests too) | 200 published, positive tags only | FR-RP-05, UC-AC-11, A11 |
| `GET /users/me/reputation` | 200 score (1 decimal), tier, counts, negative tag aggregate | FR-ID-12, FR-RP-05, A31 |

Integration tests: happy path, 400, 401, 404 for a non-party and for another user's review, every business error, idempotent replay, and **no response anywhere contains a NEGATIVE tag code except the catalogue and the owner's aggregate** (FR-RP-05 acceptance, scanned over every public endpoint incl. `/users/{id}`).

### R5. Rows inside `chat` (NT-W3)

`ReviewNotifications` in `chat.notification.application`: `ReviewWindowOpened` → `REVIEW_INVITE` to buyer and seller; `ReviewPublished` → `REVIEW_PUBLISHED` to the reviewee; deep link A22 (TRANSACTIONS); source ids by UUID v5; replay test. Mark NT-W3 Closed.

### R6. Contract and definition of done

`docs/api/reputation-api.md` (scope, endpoint table, `tab:sm-review`, flows FR1 review on A26 incl. A1/A4/E1–E5, FR2 public profile A11, FR3 trust panel A31, FR4 seller card A10, events, parameters, waits RP-W1..W7), `identity-api.md` note for the new `reputation` block (additive), regenerated `openapi.yml`, Postman `nearby-reputation`, `docs/prompts/android-user-app.md` (A26, A11, A31 now backed) and `admin-web.md` (W03/W07 will use `ReviewModeration` via Moderation). Checklist 07, `./gradlew format build` green, status file + roadmap updated, report.

### Test matrix (acceptance criteria → tests)

| Criterion (FR) | Test |
|---|---|
| New account shows 50 / NEW; event twice → one snapshot (RP-01) | `ReputationListenersIntegrationTests` + `GET /users/me` |
| Day-15 review rejected; 5★ + negative tag rejected (RP-02) | `ReviewWindowTests`, `TagBandTests`, API 422 |
| UK prevents a second review (RP-03) | API 409 `REVIEW_EXISTS`, concurrent double submit |
| Neither side sees the other's review before both PUBLISHED; single review published after 3 days (+ ≤ 15 min) (RP-04) | `ReviewPublicationJobTests` with `runAt`, A26 context visibility |
| No public endpoint returns a negative tag (RP-05) | `ReviewApiIntegrationTests` scan |
| 90-day review w = 0.5; auto-confirmed w = 0.8 on publish day (RP-06) | `ReviewWeightTests`, `ReputationCalculatorTests` row 6 |
| appD example reproduced exactly; R never outside [0, 100] (RP-07) | `ReputationCalculatorTests` (9 rows, clamp) + DB CHECK |
| Boundaries 39.9/40.0, 69.9/70.0, 84.9/85.0, 9/10 trades (RP-08) | `ReputationTierTests` |
| Event → `ReputationUpdated` p95 ≤ 10 s; nightly identical for unchanged users (RP-09) | Awaitility ≤ 10 s; `NightlyRecomputeJobTests` (no new row when unchanged at the same `asOf`) |
| After an upheld REVIEW dispute, R equals R without that review (RP-11) | `ReviewModerationIntegrationTests` (`hide` vs calculator without the review) |
| Uncontested late cancel −2 after the window (FR-TX-10); one `NoShowConfirmed` → one penalty (FR-TX-11) | `PenaltyActivationJobTests`, listener replay |

## Order of work (small steps, each green; ask between phases)

1. R0 (V19, codes, paths, params, shared UUID v5). 2. R1 domain. 3. R2 services, listeners, jobs. 4. R3 SPIs/facades + D4 transaction change + identity change. 5. R4 web. 6. R5 chat. 7. R6 contract, status, report.

## What I need from you before R0

Answers to D1–D10 (mainly D1 facade for Moderation, D2 penalty table, D4 transaction API change, D5 edit in R1, D8 nightly-on-change).

## Done notes

- **R0 (2026-12-01, commit "WIP reputation R0").** V19 drops the stale V6 tables and creates `reviews`, `review_tags` (nine tags, S3), `review_tag_selections`, `reputation_snapshots` (5 tiers, partial UK on `trigger_event_id`), `user_trade_stats`, plus `reputation_penalties` (D2) and `reputation_holds` (S14); renames the two OI-06 keys and seeds every `tab:params` reputation key and `dispute.window_days` (insert when absent). `ErrorCodes` (block "Reputation"), `ApiPaths` (block "Reputation"), `SecurityConfig` public read `/users/{id}/reviews`, `reputation` → `listing` dependency, `shared.event.EventIds` (UUID v5, chat's `SourceEventId` now delegates; D8), `ReputationParameters`. Tests: `ReputationParametersIntegrationTests`, `EventIdsTests`, table count in `NearbyBackendApplicationTests` (appended constants).
- **R1 (2026-12-01).** Pure domain: `ReputationCalculator` (all nine rows of `tab:rep-example`, clamp, determinism), `ReputationTier` (39.99/40, 69.99/70, 84.99/85, 9/10 trades, 2/3 reviews), `ReviewWeight`, `CFactorRules`, `StarRating`, `ReviewComment`, `TagBand`, `ReviewWindow`, `Review` (every R1 row of `tab:sm-review`), `Penalty`, `ReputationHold`, `ReputationSnapshot`, `UserTradeStats`. 68 domain tests.
- **R2 (2026-12-01).** `ReviewService` (UC-RV-01 incl. A1, A3, E1–E5; advisory lock per transaction for concurrent submissions), `ReviewPublisher`, `ReputationRecomputer` (S13 lock, D8 dedup, D10 lazy baseline, `SellerScores` on change), `ReputationListeners` (UserRegistered, TransactionCompleted → `ReviewWindowOpened` + both parties, NoShowConfirmed, LateCancellationRecorded, ReviewPublished, ReviewHidden), jobs `ReviewPublicationJob`, `PenaltyActivationJob`, `NightlyRecomputeJob` (`@Transactional run()`, `runAt(Instant)`, row by row). D4 in transaction: `TransactionSnapshot.completedAt/autoConfirmed` (old constructor kept), `TransactionLookup.completedCounts`, `CompletedCounts`. Tests: `ReviewServiceIntegrationTests`, `ReputationRecomputeIntegrationTests`, `TransactionModuleApiIntegrationTests` (D4).
- **R3 (2026-12-01).** `ReputationModuleApi` implements `ReviewModeration` (find, hide), `ModerationPenalties` (applyReportPenalty, reverseReportPenalty, freeze, unfreeze, reverse), `ReputationLookup` and the new identity SPI `ProfileReputation` (`ReputationSummary`; default 50.0 / NEW / 0 / 0). Identity profiles carry `reputation`. Tests: `ReputationModuleApiIntegrationTests` (idempotency of every facade, FR-RP-11 "R without the hidden review"), `ProfileServiceImplTests` (SPI default).
- **R4 (2026-12-01).** `ReviewController`: `GET /review-tags`, `GET /transactions/{id}/review`, `POST /transactions/{id}/reviews`, `PATCH /reviews/{id}`, `GET /users/{id}/reviews`, `GET /users/me/reputation`, all with explicit `operationId`s; `ReviewQueries`. Tests: `ReviewApiIntegrationTests` (RFC 9457 bodies, Idempotency-Key replay/conflict, 401, 404 for strangers, every business error, S8 visibility, FR-RP-05 negative-tag scan over public endpoints, profiles and the A10 seller card).
- **R5 (2026-12-01).** `chat.notification.application.ReviewNotifications`: `REVIEW_INVITE` to both parties on `ReviewWindowOpened`, `REVIEW_PUBLISHED` to the reviewee; source ids by UUID v5 (replay safe). Tests: `ReviewNotificationsTests`, `ReputationRecomputeIntegrationTests.reviewNotifications`, `TradeChatIntegrationTests` now expects the invite.
- **R6 contract (2026-12-01).** `docs/api/reputation-api.md` (FR1–FR5), `docs/api/identity-api.md` (additive `reputation` block), `docs/postman/nearby-reputation.postman_collection.json`, links in `README.md`, `docs/prompts/README.md`, `docs/prompts/android-user-app.md`. Not done here (main session): regenerate `docs/api/openapi.yml`, the register and status file, `admin-web.md`.

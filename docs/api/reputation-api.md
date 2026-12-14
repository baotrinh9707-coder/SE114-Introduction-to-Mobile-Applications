# Reputation API contract

This is the contract of the `reputation` module (SRS 3.7, FR-RP-01..09 and 11; UC-RV-01, UC-SY-01, UC-SY-04; appendix D "Điểm uy tín"). The plan, SRS readings (S1..S17) and decisions (D1..D10, DEC-RP-1) are in [`../plans/reputation-plan.md`](../plans/reputation-plan.md).

## Scope

| Implemented (R1) | FR / UC |
|---|---|
| Score 50 / NEW for a new user | FR-RP-01 |
| Review the partner within 14 days of COMPLETED: 1-5 stars, tags of the star band, "Muốn giao dịch lại?", comment ≤ 500 | FR-RP-02, UC-RV-01 |
| One review per (transaction, reviewer), never about oneself, always PENDING in R1 | FR-RP-03 |
| Conditional publication: PENDING until the partner reviews or 3 days pass (job every 15 min); edit only while PENDING | FR-RP-04, UC-SY-04 |
| Public reviews show stars, positive tags and the comment; negative tags never public | FR-RP-05 |
| Weight w = 0.5^(age/90) × c (auto-confirmed 0.8, same pair within 30 days 0.5) | FR-RP-06 |
| S = (3·0.5 + Σw·r)/(3 + Σw), R = clamp(100·S − P, 0, 100), P = 5·reports + 2·(no-shows + late cancellations) | FR-RP-07 |
| Tiers NEW, CAUTION, STANDARD, TRUSTED, HIGHLY_TRUSTED | FR-RP-08 |
| Event-driven idempotent recompute, one snapshot per event, nightly run at 03:00 | FR-RP-09, UC-SY-01 |
| Hidden or overturned reviews and reversed penalties leave the score (facades for Moderation) | FR-RP-11 |
| Score, tier, review and trade counts on `GET /users/me` and `GET /users/{id}` | FR-ID-12, FR-ID-13 |

| Not implemented | Why |
|---|---|
| Response rate (FR-ID-12) | R1 since 2026-12-06: `responseRate` 0..1 on the owner's panel and `GET /users/me`, nightly 03:30; absent without data ("—") |
| Median response, retrade rate (FR-RP-10) | C / R2, register RP-W5 |
| GPS meeting factor 1.2 (FR-RP-12) | C / R2; `gps_confirmed` stays false, RP-W6 |
| Reply to a review (FR-RP-13) | C / R2 |
| Banned words → PENDING_MODERATION | R2, RP-W7 |
| Moderator screens (hide a review, disputes) | Moderation module; it calls the facades below (RP-W1..W4) |

## Conventions

| Topic | Rule |
|---|---|
| Base path | `/api/v1` |
| Authentication | Every endpoint needs `Authorization: Bearer <accessToken>` except `GET /users/{userId}/reviews`, which guests may call |
| Errors | RFC 9457 `application/problem+json`; branch on `code`, never on `detail` |
| Idempotency | `POST /transactions/{id}/reviews` needs `Idempotency-Key: <UUID>`; the same key and body replay the stored answer, another body is `409 IDEMPOTENCY_CONFLICT` |
| Optimistic lock | `PATCH /reviews/{id}` carries the review `version`; a stale one is `409 VERSION_CONFLICT` (`currentVersion`) |
| Unknown or foreign resources | A transaction you are not a party of, or a review that is not yours, is `404` |
| Score display | `score` is R with one decimal (appendix D); stored with two (`81.25` is shown `81.3`) |
| Pagination | `GET /users/{id}/reviews?cursor=&limit=` (default 20, at most 100) answers `{items, nextCursor, hasMore}`; an invalid cursor is `400 INVALID_CURSOR` |
| Time | ISO-8601 UTC instants |

## State machine (`tab:sm-review`)

| From | Event | Condition | To |
|---|---|---|---|
| (new) | A party submits | COMPLETED ≤ 14 days ago, first review of this reviewer | PENDING |
| PENDING | The author edits | still PENDING | PENDING |
| PENDING | The partner reviews (A1), or `publishAt` passes (job every 15 min) | — | PUBLISHED (`ReviewPublished`) |
| PUBLISHED or PENDING | Moderator hides, or a REVIEW dispute is upheld | — | HIDDEN (`ReviewHidden`), terminal |
| PUBLISHED | Edit | — | refused `409 INVALID_REVIEW_STATE` |

PENDING_MODERATION exists in the schema for R2 and is never produced in R1.

Tiers (FR-RP-08, appendix D order): NEW if fewer than 3 published reviews; else CAUTION if R < 40; HIGHLY_TRUSTED if R ≥ 85 and ≥ 10 completed trades; TRUSTED if R ≥ 70; else STANDARD.

## Endpoint summary

| Method and path | Auth | Success | Purpose (FR / UC / screen) | operationId |
|---|---|---|---|---|
| `GET /review-tags` | user | 200 `[ReviewTagView]` | Tag catalogue (UC-RV-01 step 4, A26) | `listReviewTags` |
| `GET /transactions/{transactionId}/review` | user, a party | 200 `ReviewContextView` | A26 header, my review, partner's once both are published (UC-RV-01 1-2, A22 entry) | `getReviewContext` |
| `POST /transactions/{transactionId}/reviews` | user, a party, `Idempotency-Key` | 201 `MyReviewView` | Submit (FR-RP-02..04, UC-RV-01) | `submitReview` |
| `PATCH /reviews/{reviewId}` | the author | 200 `MyReviewView` | Edit while PENDING (FR-RP-04, plan D5) | `editReview` |
| `GET /users/{userId}/reviews` | public | 200 `CursorPage<PublicReviewView>` | A11 reviews (FR-RP-05, UC-AC-11) | `listUserReviews` |
| `GET /users/me/reputation` | user | 200 `ReputationPanelView` | A31 trust panel (FR-ID-12, FR-RP-05) | `getMyReputation` |
| `GET /users/me`, `GET /users/{userId}` (identity) | as before | new field `reputation` | Profile trust panel and public profile (FR-ID-12/13, register ID-W2) | unchanged |

## Business flows per screen

### FR1. Review the partner (UC-RV-01; A22 "Đánh giá" or the REVIEW_INVITE notification → A26)

1. When a transaction becomes COMPLETED both parties get a `REVIEW_INVITE` notification (deep link `app://transactions/{id}`). A22 shows "Đánh giá" while `GET /transactions/{id}/review` answers `canReview: true` (A4: the invitation stays until the window closes).
2. A26 opens with `GET /transactions/{id}/review`: `partner {id, displayName, avatarUrl}`, `listingTitle`, `completedAt`, `closesAt`, `daysLeft`, `canReview`, `myReview`, `partnerReview`.
3. `GET /review-tags` once (cache it). When the user picks stars, show the tags whose `polarity` the stars allow (POSITIVE for 4-5, NEGATIVE for 1-2, both for 3) and whose `appliesTo` is the partner's role or BOTH (the partner is SELLER when `myRole` is BUYER).
4. "Gửi đánh giá" → `POST /transactions/{id}/reviews` with a fresh `Idempotency-Key` and `{stars, tagCodes[], wouldTradeAgain, comment}`. Retry on a network error with the same key.
5. `201`: when `status` is PENDING show "Đánh giá của bạn sẽ hiển thị khi đối phương đánh giá hoặc sau 3 ngày" (step 10). When it is PUBLISHED (A1, the partner had already reviewed) show it as published.
6. Errors:

| Code | HTTP | Show |
|---|---|---|
| `REVIEW_WINDOW_CLOSED` | 422 | "Đã hết thời gian đánh giá" (E1); `closesAt` is in the body; hide the button |
| `REVIEW_EXISTS` | 409 | Open the existing review (`reviewId`) (E2) |
| `TX_STATE_CONFLICT` | 409 | The transaction is not completed (E3); reload A22 |
| `TRANSACTION_NOT_FOUND` | 404 | Not a party or unknown (E4) |
| `VALIDATION_FAILED` | 422 | `errors[{field: "tagCodes"}]`: a tag outside the star band, of the wrong role or inactive (E5); reload the tags |
| `VALIDATION_FAILED` | 400 | `errors[{field}]`: stars outside 1-5, comment over 500 characters |
| `ACCESS_DENIED` | 403 | The account is not active |
| `IDEMPOTENCY_KEY_REQUIRED` / `IDEMPOTENCY_CONFLICT` | 400 / 409 | Client bug: always send a new key per new body |

7. Edit while PENDING (FR-RP-04): `PATCH /reviews/{reviewId}` with the same fields plus `version` from `myReview.version`. `409 INVALID_REVIEW_STATE` means it was published meanwhile (reload, hide the edit button); `409 VERSION_CONFLICT` means another device edited it (reload); `404 REVIEW_NOT_FOUND` for another user's review.
8. Before both reviews are PUBLISHED neither side sees the other's review (`partnerReview` is `null`; FR-RP-04). Afterwards `partnerReview` shows the stars, the positive tags and the comment; negative tags about the caller are never shown, only counted on A31 (FR-RP-05).

### FR2. Public profile reviews (UC-AC-11; A11)

1. `GET /users/{userId}` (identity) now carries `reputation {score, tier, reviewCount, completedCount}`; the public profile never has `responseRate` (FR-ID-13). Show the score with its one decimal, the tier badge, "N đánh giá", "N giao dịch".
2. `GET /users/{userId}/reviews?limit=20` lists PUBLISHED reviews, newest first: `reviewer {id, displayName, avatarUrl}`, `reviewerRole`, `stars`, `positiveTags[]`, `comment`, `publishedAt`. Scroll with `cursor = nextCursor` while `hasMore`. A deleted reviewer is shown as "Người dùng đã xoá". Guests may call it.
3. No public endpoint returns a negative tag (FR-RP-05 acceptance); the list never contains HIDDEN or PENDING reviews.

### FR3. Trust panel (FR-ID-12; A31)

1. `GET /users/me` carries the same `reputation` block as FR2.
2. `GET /users/me/reputation` adds `negativeFeedback[{code, label, count}]`: how often each negative tag was given in the owner's published reviews, never linked to a review or reviewer (FR-RP-05 "dạng tổng hợp"). Show it as "Điều cần cải thiện".
3. A new account shows `50.0 / NEW` (FR-RP-01).

### FR4. Seller card (A10, A08 cards)

The listing detail `seller {sellerId, tier, score}` and the result cards now carry the real value: Reputation pushes every changed score to listing (`SellerScores`, registers LS-W7, LS-W8 seller card). A seller without reviews shows `NEW` and score 50 (or `null` before the first event; show 50).

### FR5. Notifications

`REVIEW_INVITE` (both parties, when the window opens) and `REVIEW_PUBLISHED` (the reviewee, "{partner} đã đánh giá giao dịch ...") open A22 (`app://transactions/{transactionId}`), from which "Đánh giá" leads to A26 (register NT-W3). See [`chat-api.md`](chat-api.md).

## Endpoint details

### `GET /review-tags`

`200 [{code, label, polarity, appliesTo}]`, active tags in display order. Seed (V19): positive FRIENDLY "Thân thiện", PUNCTUAL "Đúng giờ", AS_DESCRIBED "Đúng mô tả" (SELLER), FAIR_PRICE "Giá hợp lý" (SELLER), QUICK_REPLY "Phản hồi nhanh"; negative LATE "Trễ hẹn", NOT_AS_DESCRIBED "Không đúng mô tả" (SELLER), RUDE "Thiếu lịch sự", NO_RESPONSE "Không phản hồi"; the others apply to BOTH.

### `GET /transactions/{transactionId}/review`

| Field | Meaning |
|---|---|
| `transactionStatus` | The transaction status; only COMPLETED can be reviewed |
| `myRole` | BUYER or SELLER |
| `partner` | `{id, displayName, avatarUrl}` |
| `listingId`, `listingTitle` | The traded listing |
| `completedAt`, `closesAt` | `closesAt = completedAt + 14 days`; both `null` before COMPLETED |
| `daysLeft` | Whole days left, a started day counted; 0 when closed |
| `canReview` | COMPLETED, window open, no review of the caller yet |
| `myReview` | `MyReviewView` or `null` |
| `partnerReview` | `{stars, positiveTags, comment, publishedAt}` only when both reviews are PUBLISHED |

`404 TRANSACTION_NOT_FOUND` for a stranger or an unknown id.

### `POST /transactions/{transactionId}/reviews`

Body `{stars: 1..5, tagCodes: [code] (≤ 9, may be empty), wouldTradeAgain: boolean, comment: string ≤ 500 | null}`. Checks in this order: account ACTIVE (403) → a party (404) → COMPLETED (409 `TX_STATE_CONFLICT`) → window (422 `REVIEW_WINDOW_CLOSED`, accepted up to the last second of day 14) → first review (409 `REVIEW_EXISTS`) → tags (422 `VALIDATION_FAILED`). Answer `201 MyReviewView {id, transactionId, stars, tags[{code, label, polarity, appliesTo}], wouldTradeAgain, comment, status, createdAt, publishAt, publishedAt, version}`. Side effects: `ReviewSubmitted`; when the partner already reviewed, both become PUBLISHED and `ReviewPublished` is sent for each. The weight factor c is fixed now: 0.8 when the transaction was auto-confirmed, × 0.5 when the same reviewer reviewed the same partner in another transaction during the last 30 days.

### `PATCH /reviews/{reviewId}`

Body as above plus `version`. Same validations. `404 REVIEW_NOT_FOUND`, `409 INVALID_REVIEW_STATE`, `409 VERSION_CONFLICT`, `422 VALIDATION_FAILED`.

### `GET /users/{userId}/reviews`

Public. `CursorPage<{id, reviewer {id, displayName, avatarUrl}, reviewerRole, stars, positiveTags[], comment, publishedAt}>`. An unknown user gets an empty page (the profile itself answers 404).

### `GET /users/me/reputation`

`{score, tier, reviewCount, completedCount, negativeFeedback[{code, label, count}]}`; plus `responseRate` (0..1, e.g. `0.8333` → "83%") when the user received a first message in the last 30 days; otherwise it is omitted (show "—"), as fields without a value are everywhere.

## Domain events and module public API

| Name | Kind | Published when | Consumed by |
|---|---|---|---|
| `ReviewSubmitted(reviewId, transactionId, reviewerId, revieweeId, occurredAt)` | event | A review is stored PENDING | Moderation R2 (banned words, RP-W7) |
| `ReviewPublished(reviewId, transactionId, reviewerId, revieweeId, publishedAt)` | event | PENDING → PUBLISHED | Reputation (recompute the reviewee); Chat (`REVIEW_PUBLISHED`) |
| `ReviewHidden(reviewId, transactionId, reviewerId, revieweeId, moderatorId, reason, occurredAt)` | event | → HIDDEN | Reputation (recompute without it) |
| `ReputationUpdated(userId, score, tier, triggerType, computedAt)` | event | Every new snapshot | Future consumers; listing gets the copy through `SellerScores` in the same transaction |
| `ReviewWindowOpened(transactionId, listingId, buyerId, sellerId, closesAt)` | event | Reputation handled `TransactionCompleted` | Chat (`REVIEW_INVITE` to both) |
| `ReviewModeration` | facade | — | Moderation: `find(reviewId)` (W03 report snapshot, W07 evidence; negative tags included), `hide(reviewId, moderatorId, reason)` (FR-RP-11; idempotent) |
| `ModerationPenalties` | facade | — | Moderation: `applyReportPenalty(reportId, userId)` (−5 once per report, FR-MD-03), `reverseReportPenalty(reportId, reason)`, `freeze(disputeId, transactionId)` / `unfreeze(disputeId, transactionId)` (an open dispute freezes the transaction's reviews and penalties, FR-MD-07), `reverse(transactionId, NO_SHOW \| LATE_CANCEL)` (UC-AD-06 A1/A2). All idempotent, recompute at once, join the caller's transaction |
| `ReputationLookup.current(userId)` | facade | — | Moderation W03 "uy tín của người bị báo cáo" |
| `identity.ProfileReputation` | SPI implemented here | — | Identity profiles (ID-W2); without it identity shows 50.0 / NEW / 0 / 0 |
| Consumed | `identity.UserRegistered` (baseline), `transaction.TransactionCompleted` (window, invite, recompute both, TX-W5), `NoShowConfirmed` (−2 at once), `LateCancellationRecorded` (−2 after the 7-day dispute window, TX-W4) | | |
| Used | `transaction.TransactionLookup` (`find` with `completedAt`, `autoConfirmed`; `completedCounts`), `listing.SellerScores`, `listing.ListingLookup`, `identity.UserSummaries`, `identity.AccountStanding`, `identity.AppParameters` | | |

Reputation never listens to Moderation (plan D1): Moderation calls the facades in its own transaction.

## Waits for other modules

| ID | What waits | Waits for | Today | Hook |
|---|---|---|---|---|
| RP-W1 | A moderator hides a review; an upheld REVIEW dispute hides it (FR-RP-11) | Moderation | No hide path in the apps | `ReviewModeration.hide` (shipped, tested) |
| RP-W2 | −5 per upheld report, its reversal | Moderation | P has no report part | `ModerationPenalties.applyReportPenalty`, `reverseReportPenalty` (shipped) |
| RP-W3 | An open dispute freezes a penalty or a review; upheld → reversed; rejected NO_SHOW dispute → penalty | Moderation | Every late cancellation counts after 7 days; a contested no-show is not penalised | `freeze`, `unfreeze`, `reverse` (shipped); a rejected NO_SHOW dispute must end in `NoShowConfirmed` from Transaction |
| RP-W4 | A review as a report target (W03 snapshot) | Moderation | Not reportable | `ReviewModeration.find` (shipped) |
| RP-W5 | Response rate and trade stats (FR-RP-10) | R2 | `responseRate` left out | `user_trade_stats` R2 columns |
| RP-W6 | GPS factor 1.2 (FR-RP-12) | R2 | Never applied | `reviews.gps_confirmed`, `reputation.c_gps_confirmed` |
| RP-W7 | Banned words → PENDING_MODERATION | Moderation R2 | Always PENDING | `ReviewSubmitted`, status CHECK |

What the app should do today: no "Báo cáo đánh giá" button yet; show `responseRate` as "—".

## Runtime parameters

| Key | Default | Used for |
|---|---|---|
| `review.window_days` | 14 | Review window after COMPLETED |
| `review.publish_delay_days` | 3 | Single review publication delay |
| `reputation.baseline_score` | 50 | Initial score; prior mean = baseline/100 |
| `reputation.prior_weight_c` | 3 | C |
| `reputation.half_life_days` | 90 | Weight half-life |
| `reputation.c_gps_confirmed` | 1.2 | GPS factor (R2) |
| `reputation.c_auto_confirmed` | 0.8 | Auto-confirmed factor |
| `reputation.c_same_pair` | 0.5 | Same-pair factor |
| `reputation.same_pair_window_days` | 30 | Same-pair window |
| `reputation.penalty_report` | 5 | Per upheld report |
| `reputation.penalty_noshow` | 2 | Per no-show or late cancellation |
| `reputation.tier_trusted` / `tier_highly` / `tier_caution` | 70 / 85 / 40 | Tier thresholds |
| `reputation.highly_trusted_min_trades` | 10 | HIGHLY_TRUSTED trades |
| `reputation.new_min_reviews` | 3 | Reviews to leave NEW |
| `dispute.window_days` | 7 | A late cancellation counts after it (seeded here, owned by Moderation) |

V19 renamed the stale keys `reputation.gps_confirmed_weight` and `reputation.same_pair_weight` (OI-06).

## Background jobs

| Job | When | Does | Safe to rerun |
|---|---|---|---|
| `ReviewPublicationJob` (UC-SY-04) | every 15 min, `Asia/Ho_Chi_Minh` | PENDING reviews past `publishAt` → PUBLISHED | Yes: a published review is skipped |
| `PenaltyActivationJob` (plan D3) | every 15 min | Late cancellations past the dispute window → counted, recompute | Yes |
| `NightlyRecomputeJob` (UC-SY-01) | 03:00 `Asia/Ho_Chi_Minh` | Recompute every user; a snapshot only when score, tier or a count changed | Yes: a second run at the same instant writes nothing |

Event recomputes reach `ReputationUpdated` within seconds (NFR-08 target 10 s).

## Breaking changes

- Additive: `GET /users/me` (`ProfileResponse`) and `GET /users/{userId}` (`PublicProfileResponse`) gain `reputation {score, tier, reviewCount, completedCount, responseRate}`.
- Additive: the A10 seller card and result cards now carry real `score`/`tier` values instead of the 50 / NEW default.
- `GET /users/{userId}/reviews` is a new public read.
- Server side only: `transaction.TransactionSnapshot` gained `completedAt` and `autoConfirmed` (an 11-argument constructor stays), and `TransactionLookup` gained `completedCounts(userId)`.

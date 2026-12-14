-- Module: Reputation, rebuilt to the data dictionary (SRS ch4_dd "Module reputation").
-- V6 had 3 tiers and no PENDING state (OI-05, schema delta "Chưa áp dụng"); it never held
-- production data, so its two tables are replaced.

DROP TABLE IF EXISTS reputation_snapshots;
DROP TABLE IF EXISTS reviews;

CREATE TABLE reviews
(
    id                       UUID PRIMARY KEY,
    transaction_id           UUID          NOT NULL, -- logical -> transactions
    reviewer_id              UUID          NOT NULL, -- logical -> users
    reviewee_id              UUID          NOT NULL, -- logical -> users
    reviewer_role            VARCHAR(6)    NOT NULL
        CONSTRAINT reviews_reviewer_role_chk CHECK (reviewer_role IN ('BUYER', 'SELLER')),
    stars                    SMALLINT      NOT NULL
        CONSTRAINT reviews_stars_chk CHECK (stars BETWEEN 1 AND 5),
    would_trade_again        BOOLEAN       NOT NULL,
    comment                  VARCHAR(500),
    status                   VARCHAR(20)   NOT NULL
        CONSTRAINT reviews_status_chk CHECK (status IN ('PENDING', 'PENDING_MODERATION', 'PUBLISHED', 'HIDDEN')),
    c_factor                 NUMERIC(4, 3) NOT NULL DEFAULT 1.000
        CONSTRAINT reviews_c_factor_chk CHECK (c_factor > 0),
    gps_confirmed            BOOLEAN       NOT NULL DEFAULT FALSE,
    auto_confirmed           BOOLEAN       NOT NULL DEFAULT FALSE,
    transaction_completed_at TIMESTAMPTZ   NOT NULL,
    publish_at               TIMESTAMPTZ   NOT NULL,
    published_at             TIMESTAMPTZ,
    hidden_at                TIMESTAMPTZ,
    hidden_reason            VARCHAR(200),
    reply_text               VARCHAR(500),
    replied_at               TIMESTAMPTZ,
    created_at               TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at               TIMESTAMPTZ   NOT NULL DEFAULT now(),
    version                  BIGINT        NOT NULL DEFAULT 0,
    CONSTRAINT reviews_transaction_reviewer_uq UNIQUE (transaction_id, reviewer_id),
    CONSTRAINT reviews_not_self_chk CHECK (reviewer_id <> reviewee_id)
);
-- UC-SY-04 publication job
CREATE INDEX reviews_status_publish_at_idx ON reviews (status, publish_at);
-- A11 public list, newest first
CREATE INDEX reviews_reviewee_published_idx ON reviews (reviewee_id, status, published_at DESC, id DESC);
-- FR-RP-06 same-pair factor
CREATE INDEX reviews_pair_created_idx ON reviews (reviewer_id, reviewee_id, created_at);

CREATE TABLE review_tags
(
    id         SMALLINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    code       VARCHAR(30) NOT NULL
        CONSTRAINT review_tags_code_uq UNIQUE,
    label      VARCHAR(60) NOT NULL,
    polarity   VARCHAR(8)  NOT NULL
        CONSTRAINT review_tags_polarity_chk CHECK (polarity IN ('POSITIVE', 'NEGATIVE')),
    applies_to VARCHAR(6)  NOT NULL
        CONSTRAINT review_tags_applies_to_chk CHECK (applies_to IN ('BUYER', 'SELLER', 'BOTH')),
    sort_order SMALLINT    NOT NULL,
    active     BOOLEAN     NOT NULL DEFAULT TRUE
);

CREATE TABLE review_tag_selections
(
    review_id UUID     NOT NULL REFERENCES reviews (id) ON DELETE CASCADE,
    tag_id    SMALLINT NOT NULL REFERENCES review_tags (id),
    PRIMARY KEY (review_id, tag_id)
);

-- The latest row per user is the current score
CREATE TABLE reputation_snapshots
(
    id                     UUID PRIMARY KEY,
    user_id                UUID           NOT NULL, -- logical -> users
    score                  NUMERIC(5, 2)  NOT NULL
        CONSTRAINT reputation_snapshots_score_chk CHECK (score BETWEEN 0 AND 100),
    tier                   VARCHAR(15)    NOT NULL
        CONSTRAINT reputation_snapshots_tier_chk
            CHECK (tier IN ('NEW', 'CAUTION', 'STANDARD', 'TRUSTED', 'HIGHLY_TRUSTED')),
    bayes_s                NUMERIC(6, 5)  NOT NULL,
    weight_sum             NUMERIC(10, 4) NOT NULL,
    weighted_rating_sum    NUMERIC(10, 4) NOT NULL,
    published_review_count INT            NOT NULL,
    completed_trade_count  INT            NOT NULL,
    penalty                NUMERIC(6, 2)  NOT NULL,
    upheld_report_count    INT            NOT NULL,
    noshow_count           INT            NOT NULL,
    late_cancel_count      INT            NOT NULL,
    trigger_type           VARCHAR(8)     NOT NULL
        CONSTRAINT reputation_snapshots_trigger_chk CHECK (trigger_type IN ('EVENT', 'NIGHTLY', 'MANUAL')),
    trigger_event_id       UUID,
    computed_at            TIMESTAMPTZ    NOT NULL
);
CREATE INDEX reputation_snapshots_user_computed_idx ON reputation_snapshots (user_id, computed_at DESC);
-- FR-RP-09: an event delivered twice writes one snapshot
CREATE UNIQUE INDEX reputation_snapshots_event_uq ON reputation_snapshots (user_id, trigger_event_id)
    WHERE trigger_event_id IS NOT NULL;

CREATE TABLE user_trade_stats
(
    user_id                 UUID PRIMARY KEY, -- logical -> users
    current_score           NUMERIC(5, 2) NOT NULL DEFAULT 50,
    current_tier            VARCHAR(15)   NOT NULL DEFAULT 'NEW',
    completed_count         INT           NOT NULL DEFAULT 0,
    completed_as_seller     INT           NOT NULL DEFAULT 0,
    completed_as_buyer      INT           NOT NULL DEFAULT 0,
    upheld_report_count     INT           NOT NULL DEFAULT 0,
    noshow_count            INT           NOT NULL DEFAULT 0,
    late_cancel_count       INT           NOT NULL DEFAULT 0,
    response_rate           NUMERIC(5, 4),
    median_response_minutes INT,
    retrade_rate            NUMERIC(5, 4),
    computed_at             TIMESTAMPTZ,
    updated_at              TIMESTAMPTZ   NOT NULL DEFAULT now(),
    version                 BIGINT        NOT NULL DEFAULT 0
);

-- Not in the dictionary (reputation plan D2): one row per penalty so that a repeated event,
-- a reversal (FR-RP-11) and the dispute window of a late cancellation (BR-13) are exact.
CREATE TABLE reputation_penalties
(
    id             UUID PRIMARY KEY,
    user_id        UUID         NOT NULL, -- logical -> users
    kind           VARCHAR(12)  NOT NULL
        CONSTRAINT reputation_penalties_kind_chk CHECK (kind IN ('NO_SHOW', 'LATE_CANCEL', 'REPORT')),
    source_id      UUID         NOT NULL, -- appointment, transaction or report
    transaction_id UUID,                  -- logical -> transactions; null for a report
    occurred_at    TIMESTAMPTZ  NOT NULL,
    effective_at   TIMESTAMPTZ  NOT NULL,
    status         VARCHAR(10)  NOT NULL
        CONSTRAINT reputation_penalties_status_chk CHECK (status IN ('PENDING', 'APPLIED', 'REVERSED')),
    reversed_at    TIMESTAMPTZ,
    reason         VARCHAR(200),
    created_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    version        BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT reputation_penalties_source_uq UNIQUE (kind, source_id)
);
CREATE INDEX reputation_penalties_user_idx ON reputation_penalties (user_id, status);
CREATE INDEX reputation_penalties_due_idx ON reputation_penalties (status, effective_at);
CREATE INDEX reputation_penalties_transaction_idx ON reputation_penalties (transaction_id);

-- Not in the dictionary (reputation plan S14): an open dispute freezes the reputation effect
-- of its transaction (FR-MD-07) until Moderation releases it.
CREATE TABLE reputation_holds
(
    dispute_id     UUID PRIMARY KEY, -- logical -> disputes
    transaction_id UUID        NOT NULL, -- logical -> transactions
    created_at     TIMESTAMPTZ NOT NULL,
    released_at    TIMESTAMPTZ
);
CREATE INDEX reputation_holds_active_idx ON reputation_holds (transaction_id) WHERE released_at IS NULL;

-- Tag catalogue (dictionary review_tags.code examples; labels other than "Đúng giờ" proposed, plan S3)
INSERT INTO review_tags (code, label, polarity, applies_to, sort_order)
VALUES ('FRIENDLY', 'Thân thiện', 'POSITIVE', 'BOTH', 1),
       ('PUNCTUAL', 'Đúng giờ', 'POSITIVE', 'BOTH', 2),
       ('AS_DESCRIBED', 'Đúng mô tả', 'POSITIVE', 'SELLER', 3),
       ('FAIR_PRICE', 'Giá hợp lý', 'POSITIVE', 'SELLER', 4),
       ('QUICK_REPLY', 'Phản hồi nhanh', 'POSITIVE', 'BOTH', 5),
       ('LATE', 'Trễ hẹn', 'NEGATIVE', 'BOTH', 6),
       ('NOT_AS_DESCRIBED', 'Không đúng mô tả', 'NEGATIVE', 'SELLER', 7),
       ('RUDE', 'Thiếu lịch sự', 'NEGATIVE', 'BOTH', 8),
       ('NO_RESPONSE', 'Không phản hồi', 'NEGATIVE', 'BOTH', 9);

-- OI-06: key names of tab:params
UPDATE app_parameters SET key = 'reputation.c_gps_confirmed', updated_at = now()
WHERE key = 'reputation.gps_confirmed_weight';
UPDATE app_parameters SET key = 'reputation.c_same_pair', updated_at = now()
WHERE key = 'reputation.same_pair_weight';

INSERT INTO app_parameters (key, value, description)
VALUES ('review.window_days', '14', 'Review window after COMPLETED (days)'),
       ('review.publish_delay_days', '3', 'Delay before a single review is published (days)'),
       ('reputation.baseline_score', '50', 'Initial reputation score'),
       ('reputation.prior_weight_c', '3', 'Weight C of the Bayesian prior'),
       ('reputation.half_life_days', '90', 'Half-life (days) of review weight'),
       ('reputation.c_gps_confirmed', '1.2', 'Factor for a GPS-confirmed meeting'),
       ('reputation.c_auto_confirmed', '0.8', 'Factor for an auto-confirmed transaction'),
       ('reputation.c_same_pair', '0.5', 'Factor for a repeated review of the same pair'),
       ('reputation.same_pair_window_days', '30', 'Same-pair window (days)'),
       ('reputation.penalty_report', '5', 'Penalty per upheld report'),
       ('reputation.penalty_noshow', '2', 'Penalty per confirmed no-show or late cancellation'),
       ('reputation.tier_trusted', '70', 'Score threshold of TRUSTED'),
       ('reputation.tier_highly', '85', 'Score threshold of HIGHLY_TRUSTED'),
       ('reputation.tier_caution', '40', 'Score below which the tier is CAUTION'),
       ('reputation.highly_trusted_min_trades', '10', 'Completed trades needed for HIGHLY_TRUSTED'),
       ('reputation.new_min_reviews', '3', 'Published reviews needed to leave NEW'),
       ('dispute.window_days', '7', 'Window to open a dispute (days)')
ON CONFLICT (key) DO NOTHING;

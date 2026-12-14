-- Module: Transaction, rebuilt to the SRS data dictionary (section 4.2, module trade: transactions,
-- transaction_status_history, appointments; integrity rules 4.3; OI-08).
-- The V4 table followed the v0.1 design (no WITHDRAWN, no origin, no confirmation or payment columns)
-- and no feature ever wrote to it, so it holds no data.

DROP TABLE transactions;

CREATE TABLE transactions
(
    id                  UUID PRIMARY KEY,
    listing_id          UUID         NOT NULL, -- logical -> listings
    buyer_id            UUID         NOT NULL, -- logical -> users
    seller_id           UUID         NOT NULL, -- logical -> users
    origin              VARCHAR(12)  NOT NULL
        CONSTRAINT transactions_origin_chk CHECK (origin IN ('OFFER', 'RESERVATION', 'MARK_SOLD')),
    status              VARCHAR(12)  NOT NULL
        CONSTRAINT transactions_status_chk CHECK (status IN
                                                  ('OFFERED', 'ACCEPTED', 'COMPLETED', 'REJECTED',
                                                   'WITHDRAWN', 'EXPIRED', 'CANCELLED')),
    list_price          BIGINT       NOT NULL
        CONSTRAINT transactions_list_price_chk CHECK (list_price >= 0),
    current_price       BIGINT       NOT NULL
        CONSTRAINT transactions_current_price_chk CHECK (current_price >= 0),
    note                VARCHAR(300),
    payment_method      VARCHAR(20)  NOT NULL DEFAULT 'CASH'
        CONSTRAINT transactions_payment_method_chk CHECK (payment_method IN
                                                          ('CASH', 'BANK_TRANSFER_QR', 'SAFE_PAYMENT')),
    -- copy of the current payment state, written by the payment module through a facade (DEC-TX D1)
    payment_status      VARCHAR(20)  NOT NULL DEFAULT 'NONE'
        CONSTRAINT transactions_payment_status_chk CHECK (payment_status IN
                                                          ('NONE', 'QR_ISSUED', 'CONFIRMED_BY_SELLER', 'VOIDED',
                                                           'PENDING', 'SUCCEEDED_HELD', 'FAILED', 'EXPIRED',
                                                           'RELEASED', 'REFUND_PENDING', 'REFUNDED',
                                                           'REFUND_FAILED')),
    accepted_at         TIMESTAMPTZ,
    sale_marked_at      TIMESTAMPTZ,
    seller_confirmed_at TIMESTAMPTZ,
    buyer_confirmed_at  TIMESTAMPTZ,
    auto_complete_at    TIMESTAMPTZ,
    auto_confirmed      BOOLEAN      NOT NULL DEFAULT FALSE,
    completed_at        TIMESTAMPTZ,
    cancel_reason_code  VARCHAR(20)
        CONSTRAINT transactions_cancel_reason_chk CHECK (cancel_reason_code IN
                                                         ('CHANGED_MIND', 'ITEM_UNAVAILABLE', 'PRICE_DISAGREEMENT',
                                                          'COUNTERPART_NO_SHOW', 'BUYER_DENIED', 'OTHER')),
    cancel_note         VARCHAR(200),
    cancelled_by        UUID,                  -- logical -> users; NULL when the system cancels
    cancelled_at        TIMESTAMPTZ,
    late_cancellation   BOOLEAN      NOT NULL DEFAULT FALSE,
    on_hold             BOOLEAN      NOT NULL DEFAULT FALSE,
    hold_started_at     TIMESTAMPTZ,
    expires_at          TIMESTAMPTZ,
    gps_confirmed       BOOLEAN      NOT NULL DEFAULT FALSE, -- FR-RP-12, R2
    created_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    version             BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT transactions_buyer_not_seller_chk CHECK (buyer_id <> seller_id),
    CONSTRAINT transactions_cancel_reason_required_chk CHECK (status <> 'CANCELLED' OR cancel_reason_code IS NOT NULL),
    CONSTRAINT transactions_hold_started_chk CHECK (NOT on_hold OR hold_started_at IS NOT NULL)
);
-- BR-04, FR-TX-06: at most one ACCEPTED transaction per listing
CREATE UNIQUE INDEX transactions_one_accepted_uq ON transactions (listing_id) WHERE status = 'ACCEPTED';
-- At most one open offer per (listing, buyer) (integrity rules 4.3)
CREATE UNIQUE INDEX transactions_open_offer_uq ON transactions (listing_id, buyer_id)
    WHERE status IN ('OFFERED', 'ACCEPTED');
CREATE INDEX transactions_listing_status_idx ON transactions (listing_id, status);
CREATE INDEX transactions_buyer_created_idx ON transactions (buyer_id, created_at DESC, id DESC);
CREATE INDEX transactions_seller_created_idx ON transactions (seller_id, created_at DESC, id DESC);
-- jobs UC-SY-02 (expiry) and UC-SY-03 (auto-complete)
CREATE INDEX transactions_open_expires_idx ON transactions (expires_at) WHERE status IN ('OFFERED', 'ACCEPTED');
CREATE INDEX transactions_auto_complete_idx ON transactions (auto_complete_at) WHERE status = 'ACCEPTED';

CREATE TABLE transaction_status_history
(
    id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    transaction_id  UUID         NOT NULL REFERENCES transactions (id),
    from_status     VARCHAR(12),
    to_status       VARCHAR(12)  NOT NULL,
    action          VARCHAR(20)  NOT NULL
        CONSTRAINT transaction_status_history_action_chk CHECK (action IN
                                                                ('OFFER', 'ACCEPT', 'REJECT', 'WITHDRAW', 'EXPIRE',
                                                                 'RESERVE', 'MARK_SOLD', 'DENY_SALE',
                                                                 'CONFIRM_HANDOVER', 'CONFIRM_RECEIPT',
                                                                 'AUTO_COMPLETE', 'CANCEL', 'SET_PAYMENT_METHOD',
                                                                 'HOLD', 'RESUME')),
    price           BIGINT,
    actor_id        UUID,                      -- logical -> users; NULL for SYSTEM
    actor_type      VARCHAR(6)   NOT NULL
        CONSTRAINT transaction_status_history_actor_type_chk CHECK (actor_type IN ('USER', 'SYSTEM', 'ADMIN')),
    reason          VARCHAR(200),
    idempotency_key UUID,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT transaction_status_history_actor_chk CHECK (actor_type = 'SYSTEM' OR actor_id IS NOT NULL)
);
CREATE INDEX transaction_status_history_transaction_idx ON transaction_status_history (transaction_id, id);

-- Integrity rules 4.3 "append-only": the history is never updated or deleted
CREATE FUNCTION refuse_append_only_change() RETURNS trigger
    LANGUAGE plpgsql AS
$$
BEGIN
    RAISE EXCEPTION 'table % is append-only', TG_TABLE_NAME USING ERRCODE = 'restrict_violation';
END;
$$;

CREATE TRIGGER transaction_status_history_append_only
    BEFORE UPDATE OR DELETE ON transaction_status_history
    FOR EACH ROW EXECUTE FUNCTION refuse_append_only_change();

CREATE TABLE appointments
(
    id                         UUID PRIMARY KEY,
    transaction_id             UUID                   NOT NULL REFERENCES transactions (id),
    proposed_by                UUID                   NOT NULL, -- logical -> users
    meet_at                    TIMESTAMPTZ            NOT NULL,
    place_name                 VARCHAR(100)           NOT NULL,
    place_location             geography(Point, 4326),          -- BR-05: only the two parties see it
    note                       VARCHAR(200),
    status                     VARCHAR(20)            NOT NULL DEFAULT 'PROPOSED'
        CONSTRAINT appointments_status_chk CHECK (status IN
                                                  ('PROPOSED', 'CONFIRMED', 'DECLINED', 'SUPERSEDED', 'CANCELLED',
                                                   'DONE', 'NO_SHOW_REPORTED', 'NO_SHOW_CONFIRMED', 'DISPUTED')),
    -- deferred so a reschedule can point the old proposal at the new one inside one transaction
    superseded_by              UUID REFERENCES appointments (id) DEFERRABLE INITIALLY DEFERRED,
    responded_at               TIMESTAMPTZ,
    cancelled_by               UUID,                            -- logical -> users
    cancelled_at               TIMESTAMPTZ,
    reminder_sent_at           TIMESTAMPTZ,
    noshow_reported_by         UUID,                            -- logical -> users
    noshow_reported_user_id    UUID,                            -- logical -> users
    noshow_reported_at         TIMESTAMPTZ,
    contest_deadline_at        TIMESTAMPTZ,
    contested_at               TIMESTAMPTZ,
    created_at                 TIMESTAMPTZ            NOT NULL DEFAULT now(),
    updated_at                 TIMESTAMPTZ            NOT NULL DEFAULT now(),
    version                    BIGINT                 NOT NULL DEFAULT 0,
    -- appointment.noshow_grace_minutes = 30 (FR-TX-11)
    CONSTRAINT appointments_noshow_grace_chk CHECK (noshow_reported_at IS NULL
        OR noshow_reported_at >= meet_at + INTERVAL '30 minutes'),
    CONSTRAINT appointments_superseded_chk CHECK ((status = 'SUPERSEDED') = (superseded_by IS NOT NULL))
);
-- FR-TX-07: a reschedule supersedes the previous proposal, so one live appointment per transaction (DEC-TX-15)
CREATE UNIQUE INDEX appointments_one_live_uq ON appointments (transaction_id) WHERE status IN ('PROPOSED', 'CONFIRMED');
CREATE INDEX appointments_transaction_idx ON appointments (transaction_id, created_at DESC);
-- job UC-SY-06 (reminder 60 minutes before)
CREATE INDEX appointments_reminder_idx ON appointments (meet_at) WHERE status = 'CONFIRMED' AND reminder_sent_at IS NULL;
-- no-show confirmation after the 48-hour contest window
CREATE INDEX appointments_contest_deadline_idx ON appointments (contest_deadline_at) WHERE status = 'NO_SHOW_REPORTED';

-- Parameters per SRS table tab:params (offer.ttl_hours is seeded by V8)
INSERT INTO app_parameters (key, value, description)
VALUES ('trade.sale_deny_hours', '72', 'Hours the buyer may deny a sale marked to them (FR-LS-09)'),
       ('trade.accepted_ttl_days', '7', 'Days an ACCEPTED transaction without confirmation stays open (FR-TX-12)'),
       ('trade.auto_confirm_hours', '72', 'Hours after the first confirmation before auto-completion (FR-TX-08)'),
       ('trade.late_cancel_hours', '2', 'Cancelling within this many hours of a confirmed meeting is late (FR-TX-10)'),
       ('trade.noshow_contest_hours', '48', 'Hours to contest a no-show report (FR-TX-11)'),
       ('appointment.reminder_minutes', '60', 'Minutes before a meeting the reminder is sent (FR-TX-07)'),
       ('appointment.noshow_grace_minutes', '30', 'Minutes after the meeting time before a no-show can be reported (FR-TX-11)');

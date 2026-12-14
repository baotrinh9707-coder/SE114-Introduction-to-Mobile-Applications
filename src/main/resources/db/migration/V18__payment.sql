-- Module: Payment (SRS 3.7, data dictionary section 4.2 "Module payment", integrity rules 4.3, tab:params).
-- Six tables: payout_accounts, payments, ledger_entries, refunds, payouts, payment_webhook_events.
-- Deviations from the dictionary are recorded in docs/plans/payment-plan.md (DEC-PM-4..):
--   * payouts.payout_account_id may be NULL while the payout is PENDING (FR-PM-07 "no payout account: the
--     payout stays PENDING"); the account is attached when Finance puts the payout in a batch.
--   * payment_webhook_events keeps every callback, replays included (FR-PM-05 "store the raw payload before
--     processing"); the uniqueness of gateway_event_id holds among the APPLIED rows only, so a forged callback
--     that arrives first can never block the genuine one.

CREATE TABLE payout_accounts
(
    id                  UUID PRIMARY KEY,
    user_id             UUID         NOT NULL, -- logical -> users
    bank_bin            VARCHAR(8)   NOT NULL,
    bank_name           VARCHAR(100) NOT NULL,
    account_number_enc  BYTEA        NOT NULL, -- AES-256-GCM, 12-byte IV in front (FR-PM-02, NFR-14)
    account_last4       CHAR(4)      NOT NULL,
    account_holder_name VARCHAR(100) NOT NULL,
    active              BOOLEAN      NOT NULL DEFAULT TRUE,
    payout_locked_until TIMESTAMPTZ,
    created_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    version             BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT payout_accounts_last4_chk CHECK (account_last4 ~ '^[0-9]{4}$'),
    CONSTRAINT payout_accounts_holder_chk CHECK (account_holder_name = upper(account_holder_name))
);
-- one current account per user; a change deactivates the old row and inserts a new one
CREATE UNIQUE INDEX payout_accounts_one_active_uq ON payout_accounts (user_id) WHERE active;

CREATE TABLE payments
(
    id                     UUID PRIMARY KEY,
    transaction_id         UUID         NOT NULL, -- logical -> transactions
    payer_id               UUID         NOT NULL, -- logical -> users
    payee_id               UUID         NOT NULL, -- logical -> users
    method                 VARCHAR(20)  NOT NULL
        CONSTRAINT payments_method_chk CHECK (method IN ('BANK_TRANSFER_QR', 'SAFE_PAYMENT')),
    status                 VARCHAR(20)  NOT NULL
        CONSTRAINT payments_status_chk CHECK (status IN
                                              ('QR_ISSUED', 'CONFIRMED_BY_SELLER', 'VOIDED', 'PENDING',
                                               'SUCCEEDED_HELD', 'FAILED', 'EXPIRED', 'RELEASED', 'REFUND_PENDING',
                                               'REFUNDED', 'REFUND_FAILED')),
    amount                 BIGINT       NOT NULL
        CONSTRAINT payments_amount_chk CHECK (amount > 0),
    fee                    BIGINT       NOT NULL DEFAULT 0
        CONSTRAINT payments_fee_chk CHECK (fee >= 0),
    total_amount           BIGINT GENERATED ALWAYS AS (amount + fee) STORED,
    provider               VARCHAR(20),
    gateway_order_id       VARCHAR(64)
        CONSTRAINT payments_gateway_order_uk UNIQUE,
    gateway_txn_id         VARCHAR(64)
        CONSTRAINT payments_gateway_txn_uk UNIQUE,
    payment_url            VARCHAR(500),
    qr_payload             VARCHAR(512),
    transfer_memo          VARCHAR(25),
    payout_account_id      UUID
        CONSTRAINT payments_payout_account_fk REFERENCES payout_accounts (id),
    expires_at             TIMESTAMPTZ,
    succeeded_at           TIMESTAMPTZ,
    confirmed_at           TIMESTAMPTZ,
    released_at            TIMESTAMPTZ,
    refunded_at            TIMESTAMPTZ,
    failure_code           VARCHAR(50),
    last_status_query_at   TIMESTAMPTZ,
    created_at             TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at             TIMESTAMPTZ  NOT NULL DEFAULT now(),
    version                BIGINT       NOT NULL DEFAULT 0,
    -- "CHECK giới hạn trạng thái theo phương thức" (tab:sm-payment)
    CONSTRAINT payments_status_by_method_chk CHECK (
        (method = 'BANK_TRANSFER_QR' AND status IN ('QR_ISSUED', 'CONFIRMED_BY_SELLER', 'VOIDED'))
            OR (method = 'SAFE_PAYMENT' AND status IN ('PENDING', 'SUCCEEDED_HELD', 'FAILED', 'EXPIRED', 'RELEASED',
                                                       'REFUND_PENDING', 'REFUNDED', 'REFUND_FAILED'))),
    CONSTRAINT payments_safe_provider_chk CHECK (method <> 'SAFE_PAYMENT' OR provider IS NOT NULL),
    CONSTRAINT payments_qr_shape_chk CHECK (method <> 'BANK_TRANSFER_QR'
        OR (fee = 0 AND qr_payload IS NOT NULL AND transfer_memo IS NOT NULL AND payout_account_id IS NOT NULL))
);
-- at most one live payment per transaction (FR-PM-04 "không có payment PENDING/HELD"; plan R3)
CREATE UNIQUE INDEX payments_one_live_uq ON payments (transaction_id)
    WHERE status IN ('QR_ISSUED', 'PENDING', 'SUCCEEDED_HELD');
CREATE INDEX payments_transaction_idx ON payments (transaction_id, created_at DESC);
-- FR-PM-10 history, newest first, as payer or payee
CREATE INDEX payments_payer_created_idx ON payments (payer_id, created_at DESC, id DESC);
CREATE INDEX payments_payee_created_idx ON payments (payee_id, created_at DESC, id DESC);
-- FP6 status query and link expiry
CREATE INDEX payments_pending_idx ON payments (created_at) WHERE status = 'PENDING';

CREATE TABLE refunds
(
    id                UUID PRIMARY KEY,
    payment_id        UUID         NOT NULL
        CONSTRAINT refunds_payment_fk REFERENCES payments (id),
    transaction_id    UUID         NOT NULL, -- logical -> transactions
    amount            BIGINT       NOT NULL
        CONSTRAINT refunds_amount_chk CHECK (amount > 0),
    reason            VARCHAR(25)  NOT NULL
        CONSTRAINT refunds_reason_chk CHECK (reason IN
                                             ('TRANSACTION_CANCELLED', 'TRANSACTION_EXPIRED', 'DISPUTE_UPHELD',
                                              'SANCTION')),
    status            VARCHAR(15)  NOT NULL
        CONSTRAINT refunds_status_chk CHECK (status IN ('REFUND_PENDING', 'REFUNDED', 'REFUND_FAILED')),
    gateway_refund_id VARCHAR(64)
        CONSTRAINT refunds_gateway_refund_uk UNIQUE,
    attempt_count     SMALLINT     NOT NULL DEFAULT 0,
    next_retry_at     TIMESTAMPTZ,
    last_error        VARCHAR(200),
    requested_by      UUID, -- logical -> users; NULL when automatic
    completed_at      TIMESTAMPTZ,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    version           BIGINT       NOT NULL DEFAULT 0,
    -- a full refund (FR-PM-08): one refund per payment, retried in place
    CONSTRAINT refunds_payment_uk UNIQUE (payment_id)
);
CREATE INDEX refunds_retry_idx ON refunds (next_retry_at) WHERE status = 'REFUND_PENDING';
CREATE INDEX refunds_status_idx ON refunds (status, created_at DESC);

CREATE TABLE payouts
(
    id                UUID PRIMARY KEY,
    payment_id        UUID         NOT NULL
        CONSTRAINT payouts_payment_fk REFERENCES payments (id),
    seller_id         UUID         NOT NULL, -- logical -> users
    payout_account_id UUID
        CONSTRAINT payouts_payout_account_fk REFERENCES payout_accounts (id),
    amount            BIGINT       NOT NULL
        CONSTRAINT payouts_amount_chk CHECK (amount > 0),
    status            VARCHAR(10)  NOT NULL
        CONSTRAINT payouts_status_chk CHECK (status IN ('PENDING', 'PROCESSING', 'PAID', 'FAILED')),
    channel           VARCHAR(20)  NOT NULL
        CONSTRAINT payouts_channel_chk CHECK (channel IN ('GATEWAY_DISBURSEMENT', 'MANUAL_BATCH')),
    batch_ref         VARCHAR(40),
    gateway_payout_id VARCHAR(64)
        CONSTRAINT payouts_gateway_payout_uk UNIQUE,
    scheduled_at      TIMESTAMPTZ  NOT NULL,
    attempt_count     SMALLINT     NOT NULL DEFAULT 0,
    failure_reason    VARCHAR(200),
    marked_paid_by    UUID, -- logical -> users
    paid_at           TIMESTAMPTZ,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    version           BIGINT       NOT NULL DEFAULT 0,
    -- FR-PM-07 acceptance: exactly one payout per released payment
    CONSTRAINT payouts_payment_uk UNIQUE (payment_id),
    CONSTRAINT payouts_account_when_sent_chk CHECK (status = 'PENDING' OR payout_account_id IS NOT NULL),
    CONSTRAINT payouts_paid_chk CHECK (status <> 'PAID' OR paid_at IS NOT NULL)
);
CREATE INDEX payouts_pending_idx ON payouts (scheduled_at) WHERE status = 'PENDING';
CREATE INDEX payouts_batch_idx ON payouts (batch_ref) WHERE batch_ref IS NOT NULL;
CREATE INDEX payouts_seller_idx ON payouts (seller_id, status);

CREATE TABLE ledger_entries
(
    id                BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    journal_id        UUID         NOT NULL,
    journal_type      VARCHAR(20)  NOT NULL
        CONSTRAINT ledger_entries_journal_type_chk CHECK (journal_type IN
                                                          ('CAPTURE', 'RELEASE', 'PAYOUT', 'REFUND_REQUEST',
                                                           'REFUND_SETTLE', 'REVERSAL')),
    account_code      VARCHAR(25)  NOT NULL
        CONSTRAINT ledger_entries_account_chk CHECK (account_code IN
                                                     ('GATEWAY_CLEARING', 'ESCROW_LIABILITY', 'SELLER_PAYABLE',
                                                      'PLATFORM_FEE_REVENUE', 'REFUND_PAYABLE')),
    owner_user_id     UUID, -- logical -> users
    payment_id        UUID         NOT NULL
        CONSTRAINT ledger_entries_payment_fk REFERENCES payments (id),
    refund_id         UUID
        CONSTRAINT ledger_entries_refund_fk REFERENCES refunds (id),
    payout_id         UUID
        CONSTRAINT ledger_entries_payout_fk REFERENCES payouts (id),
    transaction_id    UUID         NOT NULL, -- logical -> transactions
    debit             BIGINT       NOT NULL DEFAULT 0
        CONSTRAINT ledger_entries_debit_chk CHECK (debit >= 0),
    credit            BIGINT       NOT NULL DEFAULT 0
        CONSTRAINT ledger_entries_credit_chk CHECK (credit >= 0),
    reverses_entry_id BIGINT
        CONSTRAINT ledger_entries_reverses_fk REFERENCES ledger_entries (id),
    memo              VARCHAR(200),
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT ledger_entries_one_side_chk CHECK ((debit = 0) <> (credit = 0))
);
CREATE INDEX ledger_entries_journal_idx ON ledger_entries (journal_id);
CREATE INDEX ledger_entries_payment_idx ON ledger_entries (payment_id);
CREATE INDEX ledger_entries_account_idx ON ledger_entries (account_code, owner_user_id);

-- FR-PM-06, BR-12: ledger lines are append-only; a correction is a REVERSAL journal
CREATE FUNCTION ledger_entries_append_only() RETURNS trigger
    LANGUAGE plpgsql AS
$$
BEGIN
    RAISE EXCEPTION 'ledger_entries is append-only (BR-12): % refused', TG_OP USING ERRCODE = 'P0001';
END;
$$;

CREATE TRIGGER ledger_entries_no_update_or_delete
    BEFORE UPDATE OR DELETE
    ON ledger_entries
    FOR EACH ROW
EXECUTE FUNCTION ledger_entries_append_only();

-- FR-PM-06: "Σ nợ = Σ có trước commit"; an unbalanced journal rolls the whole database transaction back
CREATE FUNCTION ledger_entries_journal_balanced() RETURNS trigger
    LANGUAGE plpgsql AS
$$
DECLARE
    difference BIGINT;
BEGIN
    SELECT sum(debit) - sum(credit) INTO difference FROM ledger_entries WHERE journal_id = NEW.journal_id;
    IF difference <> 0 THEN
        RAISE EXCEPTION 'journal % is not balanced (debit - credit = %)', NEW.journal_id, difference
            USING ERRCODE = 'P0001';
    END IF;
    RETURN NULL;
END;
$$;

CREATE CONSTRAINT TRIGGER ledger_entries_balanced_at_commit
    AFTER INSERT
    ON ledger_entries
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW
EXECUTE FUNCTION ledger_entries_journal_balanced();

CREATE TABLE payment_webhook_events
(
    id                UUID PRIMARY KEY,
    provider          VARCHAR(20)  NOT NULL,
    gateway_event_id  VARCHAR(80)  NOT NULL,
    event_type        VARCHAR(40)  NOT NULL,
    payment_id        UUID
        CONSTRAINT payment_webhook_events_payment_fk REFERENCES payments (id),
    raw_payload       TEXT         NOT NULL,
    headers           JSONB,
    signature_valid   BOOLEAN      NOT NULL,
    source_ip         INET,
    received_at       TIMESTAMPTZ  NOT NULL,
    processed_at      TIMESTAMPTZ,
    processing_result VARCHAR(12)
        CONSTRAINT payment_webhook_events_result_chk CHECK (processing_result IN
                                                            ('APPLIED', 'DUPLICATE', 'IGNORED', 'REJECTED', 'ERROR')),
    error_message     VARCHAR(300)
);
-- integrity rules 4.3 (UK gateway_event_id), among the callbacks that changed a payment (DEC-PM-4)
CREATE UNIQUE INDEX payment_webhook_events_applied_uq ON payment_webhook_events (provider, gateway_event_id)
    WHERE processing_result = 'APPLIED';
CREATE INDEX payment_webhook_events_event_idx ON payment_webhook_events (provider, gateway_event_id);
-- retention job: callbacks are kept payment.webhook_retention_months
CREATE INDEX payment_webhook_events_received_idx ON payment_webhook_events (received_at);

-- Append-only (integrity rules 4.3): the stored callback never changes; only its processing outcome is written,
-- once. Deleting is left to the retention job.
CREATE FUNCTION payment_webhook_events_outcome_once() RETURNS trigger
    LANGUAGE plpgsql AS
$$
BEGIN
    IF OLD.processing_result IS NOT NULL
        OR NEW.provider IS DISTINCT FROM OLD.provider
        OR NEW.gateway_event_id IS DISTINCT FROM OLD.gateway_event_id
        OR NEW.event_type IS DISTINCT FROM OLD.event_type
        OR NEW.raw_payload IS DISTINCT FROM OLD.raw_payload
        OR NEW.headers IS DISTINCT FROM OLD.headers
        OR NEW.signature_valid IS DISTINCT FROM OLD.signature_valid
        OR NEW.source_ip IS DISTINCT FROM OLD.source_ip
        OR NEW.received_at IS DISTINCT FROM OLD.received_at THEN
        RAISE EXCEPTION 'payment_webhook_events: a stored callback cannot change' USING ERRCODE = 'P0001';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER payment_webhook_events_append_only
    BEFORE UPDATE
    ON payment_webhook_events
    FOR EACH ROW
EXECUTE FUNCTION payment_webhook_events_outcome_once();

INSERT INTO app_parameters (key, value, description)
VALUES ('payment.safe_fee_rate', '0.02', 'Safe Payment fee paid by the buyer (FR-PM-04)'),
       ('payment.safe_min_vnd', '10000', 'Lowest price for Safe Payment, VND (FR-PM-12)'),
       ('payment.safe_max_vnd', '50000000', 'Highest price for Safe Payment, VND (FR-PM-12)'),
       ('payment.link_ttl_minutes', '15', 'Life of a payment link at the gateway, minutes (FR-PM-04)'),
       ('payment.payout_lock_hours_after_change', '24', 'Payouts wait this long after a payout account change (FR-PM-02)'),
       ('payment.webhook_retention_months', '24', 'Gateway callbacks are kept this long, months (FR-PM-05)'),
       ('payment.record_retention_years', '10', 'Payment records are kept this long, years; waiting for confirmation (LG-06)')
ON CONFLICT (key) DO NOTHING;

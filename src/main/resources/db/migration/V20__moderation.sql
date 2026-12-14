-- Module: Moderation (SRS 3 "Kiểm duyệt và an toàn", data dictionary ch4_dd "Module moderation", tab:sm-moderation).
-- V2 created reports, disputes and report_reasons before the dictionary (schema delta "Chưa áp dụng", OI-07:
-- no REVIEW target, wrong statuses, no snapshot, type, appointment_id, payment_id, withdrawn_at). No code ever
-- wrote them, so they are dropped and rebuilt, like V14 did for listing.
-- Deviations from the dictionary (docs/plans/moderation-admin-plan.md):
--   * disputes: proposal columns of the two-person rule (D7, UC-AD-06 steps 5-7);
--   * evidence_images: upload tracking of evidence photos (D9), like chat_images;
--   * extra CHECKs that tie timestamps and actors to the status (plan reading R21).

DROP TABLE disputes;
DROP TABLE reports;
DROP TABLE report_reasons;

CREATE TABLE report_reasons
(
    id           SMALLINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    code         VARCHAR(30)    NOT NULL
        CONSTRAINT report_reasons_code_uq UNIQUE,
    label        VARCHAR(100)   NOT NULL,
    target_types VARCHAR(10)[]  NOT NULL
        CONSTRAINT report_reasons_target_types_chk
            CHECK (cardinality(target_types) > 0
                AND target_types <@ ARRAY ['LISTING', 'USER', 'MESSAGE', 'REVIEW']::VARCHAR(10)[]),
    sort_order   SMALLINT       NOT NULL,
    active       BOOLEAN        NOT NULL DEFAULT TRUE
);

CREATE TABLE reports
(
    id               UUID PRIMARY KEY,
    reporter_id      UUID         NOT NULL, -- logical -> users; never shown to the target (FR-MD-01)
    target_type      VARCHAR(10)  NOT NULL
        CONSTRAINT reports_target_type_chk CHECK (target_type IN ('LISTING', 'USER', 'MESSAGE', 'REVIEW')),
    target_id        VARCHAR(40)  NOT NULL, -- UUID text for LISTING/USER/REVIEW, messages.id for MESSAGE
    target_user_id   UUID         NOT NULL, -- logical -> users; owner or author (BR-01)
    reason_id        SMALLINT     NOT NULL
        CONSTRAINT reports_reason_fk REFERENCES report_reasons (id),
    description      VARCHAR(500),
    evidence_keys    JSONB
        CONSTRAINT reports_evidence_keys_chk
            CHECK (evidence_keys IS NULL
                OR (jsonb_typeof(evidence_keys) = 'array' AND jsonb_array_length(evidence_keys) <= 3)),
    target_snapshot  JSONB        NOT NULL
        CONSTRAINT reports_target_snapshot_chk CHECK (jsonb_typeof(target_snapshot) = 'object'),
    status           VARCHAR(10)  NOT NULL DEFAULT 'OPEN'
        CONSTRAINT reports_status_chk CHECK (status IN ('OPEN', 'IN_REVIEW', 'UPHELD', 'DISMISSED')),
    assigned_to      UUID,                  -- logical -> users
    handled_by       UUID,                  -- logical -> users; NULL when the system dismissed (R6)
    action_taken     VARCHAR(15)
        CONSTRAINT reports_action_taken_chk
            CHECK (action_taken IN ('NONE', 'REMOVE_LISTING', 'HIDE_REVIEW', 'WARN', 'SUSPEND', 'BAN')),
    resolution_note  VARCHAR(500),
    penalty_applied  BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    handled_at       TIMESTAMPTZ,
    updated_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    version          BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT reports_not_self_chk CHECK (target_user_id <> reporter_id),
    CONSTRAINT reports_in_review_assigned_chk CHECK (status <> 'IN_REVIEW' OR assigned_to IS NOT NULL),
    CONSTRAINT reports_decided_at_chk CHECK ((status IN ('UPHELD', 'DISMISSED')) = (handled_at IS NOT NULL)),
    CONSTRAINT reports_upheld_chk
        CHECK (status <> 'UPHELD' OR (handled_by IS NOT NULL AND action_taken IS NOT NULL)),
    CONSTRAINT reports_penalty_only_upheld_chk CHECK (NOT penalty_applied OR status = 'UPHELD')
);
-- W03 queue, oldest OPEN first (UC-AD-02 step 1)
CREATE INDEX reports_status_created_idx ON reports (status, created_at);
-- FR-MD-01 rolling 24 h limit per reporter, duplicate check, "my reports"
CREATE INDEX reports_reporter_created_idx ON reports (reporter_id, created_at);
-- other reports on the same target (UC-AD-02 step 4), auto-dismiss (R6)
CREATE INDEX reports_target_idx ON reports (target_type, target_id);
-- User 360: reports about a user (FR-MD-09)
CREATE INDEX reports_target_user_idx ON reports (target_user_id, created_at DESC);

CREATE TABLE disputes
(
    id                  UUID PRIMARY KEY,
    type                VARCHAR(12)    NOT NULL
        CONSTRAINT disputes_type_chk CHECK (type IN ('TRANSACTION', 'REVIEW', 'NO_SHOW', 'PAYMENT')),
    transaction_id      UUID           NOT NULL, -- logical -> transactions
    review_id           UUID,                    -- logical -> reviews
    appointment_id      UUID,                    -- logical -> appointments
    payment_id          UUID,                    -- logical -> payments
    raised_by           UUID           NOT NULL, -- logical -> users
    against_user_id     UUID           NOT NULL, -- logical -> users
    reason_code         VARCHAR(30)    NOT NULL,
    description         VARCHAR(1000)  NOT NULL,
    status              VARCHAR(20)    NOT NULL DEFAULT 'OPEN'
        CONSTRAINT disputes_status_chk
            CHECK (status IN ('OPEN', 'IN_REVIEW', 'RESOLVED_UPHELD', 'RESOLVED_REJECTED', 'WITHDRAWN')),
    assigned_to         UUID,                    -- logical -> users
    resolution_actions  VARCHAR(15)[],
    resolution_note     VARCHAR(1000),
    reputation_reversed BOOLEAN        NOT NULL DEFAULT FALSE,
    resolved_by         UUID,                    -- logical -> users
    -- D7: a decision with a money action waits for a Finance approval by another person (UC-AD-06 steps 5-7)
    proposed_outcome    VARCHAR(8)
        CONSTRAINT disputes_proposed_outcome_chk CHECK (proposed_outcome IN ('UPHELD', 'REJECTED')),
    proposed_actions    VARCHAR(15)[],
    proposed_note       VARCHAR(1000),
    proposed_by         UUID,                    -- logical -> users
    proposed_at         TIMESTAMPTZ,
    approved_by         UUID,                    -- logical -> users
    approved_at         TIMESTAMPTZ,
    created_at          TIMESTAMPTZ    NOT NULL DEFAULT now(),
    resolved_at         TIMESTAMPTZ,
    withdrawn_at        TIMESTAMPTZ,
    updated_at          TIMESTAMPTZ    NOT NULL DEFAULT now(),
    version             BIGINT         NOT NULL DEFAULT 0,
    CONSTRAINT disputes_parties_differ_chk CHECK (raised_by <> against_user_id),
    CONSTRAINT disputes_review_id_chk CHECK (type <> 'REVIEW' OR review_id IS NOT NULL),
    CONSTRAINT disputes_appointment_id_chk CHECK (type <> 'NO_SHOW' OR appointment_id IS NOT NULL),
    CONSTRAINT disputes_resolution_actions_chk CHECK (resolution_actions <@ ARRAY ['REFUND', 'RELEASE',
        'RESTORE_SCORE', 'HIDE_REVIEW', 'APPLY_PENALTY']::VARCHAR(15)[]),
    CONSTRAINT disputes_proposed_actions_chk CHECK (proposed_actions <@ ARRAY ['REFUND', 'RELEASE',
        'RESTORE_SCORE', 'HIDE_REVIEW', 'APPLY_PENALTY']::VARCHAR(15)[]),
    CONSTRAINT disputes_in_review_assigned_chk CHECK (status = 'OPEN' OR status = 'WITHDRAWN'
        OR assigned_to IS NOT NULL),
    CONSTRAINT disputes_resolved_chk CHECK ((status IN ('RESOLVED_UPHELD', 'RESOLVED_REJECTED'))
        = (resolved_at IS NOT NULL AND resolved_by IS NOT NULL)),
    CONSTRAINT disputes_withdrawn_chk CHECK ((status = 'WITHDRAWN') = (withdrawn_at IS NOT NULL)),
    CONSTRAINT disputes_proposal_complete_chk CHECK (
        (proposed_outcome IS NULL) = (proposed_by IS NULL)
            AND (proposed_by IS NULL) = (proposed_at IS NULL)
            AND (proposed_by IS NULL) = (proposed_actions IS NULL)),
    CONSTRAINT disputes_approval_chk CHECK ((approved_by IS NULL) = (approved_at IS NULL)
        AND (approved_by IS NULL OR proposed_by IS NOT NULL)),
    -- SAME_OPERATOR_FORBIDDEN (UC-AD-06 E2): the approver is neither the proposer nor a party
    CONSTRAINT disputes_approver_chk CHECK (approved_by <> proposed_by AND approved_by <> raised_by
        AND approved_by <> against_user_id),
    CONSTRAINT disputes_moderator_not_party_chk CHECK (assigned_to <> raised_by AND assigned_to <> against_user_id
        AND resolved_by <> raised_by AND resolved_by <> against_user_id)
);
-- R11: one open dispute per object (FR-MD-07)
CREATE UNIQUE INDEX disputes_open_per_transaction_uq ON disputes (transaction_id)
    WHERE type <> 'REVIEW' AND status IN ('OPEN', 'IN_REVIEW');
CREATE UNIQUE INDEX disputes_open_per_review_uq ON disputes (review_id)
    WHERE type = 'REVIEW' AND status IN ('OPEN', 'IN_REVIEW');
-- W07 queue (UC-AD-06 step 1)
CREATE INDEX disputes_status_created_idx ON disputes (status, created_at);
-- A35 "my disputes", User 360
CREATE INDEX disputes_raised_by_idx ON disputes (raised_by, created_at DESC);
CREATE INDEX disputes_against_user_idx ON disputes (against_user_id, created_at DESC);
CREATE INDEX disputes_transaction_idx ON disputes (transaction_id);

CREATE TABLE dispute_evidence
(
    id           UUID PRIMARY KEY,
    dispute_id   UUID          NOT NULL
        CONSTRAINT dispute_evidence_dispute_fk REFERENCES disputes (id),
    submitted_by UUID          NOT NULL, -- logical -> users
    kind         VARCHAR(5)    NOT NULL
        CONSTRAINT dispute_evidence_kind_chk CHECK (kind IN ('TEXT', 'IMAGE')),
    text         VARCHAR(1000)
        CONSTRAINT dispute_evidence_text_chk CHECK (kind <> 'TEXT' OR text IS NOT NULL),
    object_key   VARCHAR(200)
        CONSTRAINT dispute_evidence_object_key_chk CHECK (kind <> 'IMAGE' OR object_key IS NOT NULL),
    created_at   TIMESTAMPTZ   NOT NULL DEFAULT now()
);
CREATE INDEX dispute_evidence_dispute_idx ON dispute_evidence (dispute_id, created_at);

CREATE TABLE sanctions
(
    id            UUID PRIMARY KEY,
    user_id       UUID          NOT NULL, -- logical -> users; never an admin (BR-15)
    type          VARCHAR(15)   NOT NULL
        CONSTRAINT sanctions_type_chk CHECK (type IN ('WARNING', 'SUSPENSION', 'PERMANENT_BAN')),
    duration_days SMALLINT
        CONSTRAINT sanctions_duration_days_chk CHECK (duration_days IN (1, 7, 30)),
    reason        VARCHAR(500)  NOT NULL,
    report_id     UUID
        CONSTRAINT sanctions_report_fk REFERENCES reports (id),
    issued_by     UUID          NOT NULL, -- logical -> users
    status        VARCHAR(10)   NOT NULL DEFAULT 'ACTIVE'
        CONSTRAINT sanctions_status_chk CHECK (status IN ('ACTIVE', 'EXPIRED', 'LIFTED')),
    starts_at     TIMESTAMPTZ   NOT NULL,
    ends_at       TIMESTAMPTZ,
    lifted_at     TIMESTAMPTZ,
    lifted_by     UUID,                   -- logical -> users
    lift_reason   VARCHAR(500),
    created_at    TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at    TIMESTAMPTZ   NOT NULL DEFAULT now(),
    version       BIGINT        NOT NULL DEFAULT 0,
    CONSTRAINT sanctions_not_self_chk CHECK (issued_by <> user_id),
    CONSTRAINT sanctions_duration_when_suspension_chk CHECK ((type = 'SUSPENSION') = (duration_days IS NOT NULL)),
    CONSTRAINT sanctions_ends_at_chk CHECK ((type = 'SUSPENSION') = (ends_at IS NOT NULL)
        AND (ends_at IS NULL OR ends_at > starts_at)),
    CONSTRAINT sanctions_expired_only_suspension_chk CHECK (status <> 'EXPIRED' OR type = 'SUSPENSION'),
    CONSTRAINT sanctions_lifted_chk CHECK ((status = 'LIFTED')
        = (lifted_at IS NOT NULL AND lifted_by IS NOT NULL AND lift_reason IS NOT NULL))
);
-- R8: one ACTIVE account sanction (suspension or ban) per user
CREATE UNIQUE INDEX sanctions_one_active_account_uq ON sanctions (user_id)
    WHERE status = 'ACTIVE' AND type IN ('SUSPENSION', 'PERMANENT_BAN');
-- expiry job (tab:sm-moderation "ACTIVE -> EXPIRED")
CREATE INDEX sanctions_status_ends_at_idx ON sanctions (status, ends_at);
-- A36, User 360
CREATE INDEX sanctions_user_created_idx ON sanctions (user_id, created_at DESC);

CREATE TABLE appeals
(
    id            UUID PRIMARY KEY,
    sanction_id   UUID           NOT NULL
        CONSTRAINT appeals_sanction_fk REFERENCES sanctions (id)
        CONSTRAINT appeals_sanction_uq UNIQUE,
    user_id       UUID           NOT NULL, -- logical -> users
    statement     VARCHAR(1000)  NOT NULL,
    status        VARCHAR(16)    NOT NULL DEFAULT 'SUBMITTED'
        CONSTRAINT appeals_status_chk
            CHECK (status IN ('SUBMITTED', 'IN_REVIEW', 'SANCTION_UPHELD', 'SANCTION_LIFTED')),
    reviewed_by   UUID,                    -- logical -> users; never the sanction's issuer (trigger below)
    decision_note VARCHAR(500),
    created_at    TIMESTAMPTZ    NOT NULL DEFAULT now(),
    decided_at    TIMESTAMPTZ,
    updated_at    TIMESTAMPTZ    NOT NULL DEFAULT now(),
    version       BIGINT         NOT NULL DEFAULT 0,
    CONSTRAINT appeals_reviewer_chk CHECK (status = 'SUBMITTED' OR reviewed_by IS NOT NULL),
    CONSTRAINT appeals_decided_chk CHECK ((status IN ('SANCTION_UPHELD', 'SANCTION_LIFTED'))
        = (decided_at IS NOT NULL AND decision_note IS NOT NULL))
);
CREATE INDEX appeals_status_created_idx ON appeals (status, created_at);

-- FR-MD-06, dictionary appeals.reviewed_by: "phải khác sanctions.issued_by (kiểm tra bằng trigger và tầng ứng dụng)"
CREATE FUNCTION appeals_reviewer_not_issuer() RETURNS trigger
    LANGUAGE plpgsql AS
$$
BEGIN
    IF NEW.reviewed_by IS NOT NULL
        AND EXISTS (SELECT 1 FROM sanctions WHERE id = NEW.sanction_id AND issued_by = NEW.reviewed_by) THEN
        RAISE EXCEPTION 'SAME_OPERATOR_FORBIDDEN: the reviewer of appeal % issued the sanction', NEW.id
            USING ERRCODE = 'check_violation';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER appeals_reviewer_not_issuer
    BEFORE INSERT OR UPDATE OF reviewed_by
    ON appeals
    FOR EACH ROW
EXECUTE FUNCTION appeals_reviewer_not_issuer();

-- Not in the dictionary (D9): an evidence photo from upload to the report or dispute that uses it; only the
-- metadata-free object_key is ever referenced by reports.evidence_keys or dispute_evidence.object_key.
CREATE TABLE evidence_images
(
    id                UUID PRIMARY KEY,
    owner_id          UUID          NOT NULL, -- logical -> users
    original_key      VARCHAR(200)  NOT NULL,
    object_key        VARCHAR(200)
        CONSTRAINT evidence_images_object_key_uq UNIQUE,
    processing_status VARCHAR(10)   NOT NULL DEFAULT 'UPLOADING'
        CONSTRAINT evidence_images_status_chk CHECK (processing_status IN ('UPLOADING', 'READY', 'REJECTED')),
    reject_reason     VARCHAR(30),
    attached_to_type  VARCHAR(7)
        CONSTRAINT evidence_images_attached_type_chk CHECK (attached_to_type IN ('REPORT', 'DISPUTE')),
    attached_to_id    UUID,                   -- logical -> reports or disputes
    created_at        TIMESTAMPTZ   NOT NULL DEFAULT now(),
    processed_at      TIMESTAMPTZ,
    CONSTRAINT evidence_images_ready_chk CHECK ((processing_status = 'READY') = (object_key IS NOT NULL)),
    CONSTRAINT evidence_images_attachment_chk CHECK ((attached_to_type IS NULL) = (attached_to_id IS NULL)),
    CONSTRAINT evidence_images_attach_ready_chk CHECK (attached_to_id IS NULL OR processing_status = 'READY')
);
CREATE INDEX evidence_images_owner_idx ON evidence_images (owner_id, created_at DESC);
-- hourly orphan cleanup (D9)
CREATE INDEX evidence_images_orphan_idx ON evidence_images (created_at) WHERE attached_to_id IS NULL;

-- Reason catalogue (dictionary report_reasons.code, all eight); target types and labels: plan reading R20
INSERT INTO report_reasons (code, label, target_types, sort_order)
VALUES ('SCAM', 'Lừa đảo', ARRAY ['LISTING', 'USER', 'MESSAGE'], 1),
       ('PROHIBITED_ITEM', 'Hàng cấm', ARRAY ['LISTING'], 2),
       ('COUNTERFEIT', 'Hàng giả, hàng nhái', ARRAY ['LISTING'], 3),
       ('FAKE_LOCATION', 'Vị trí giả mạo', ARRAY ['LISTING', 'USER'], 4),
       ('HARASSMENT', 'Quấy rối, xúc phạm', ARRAY ['USER', 'MESSAGE', 'REVIEW'], 5),
       ('SPAM', 'Spam', ARRAY ['LISTING', 'USER', 'MESSAGE', 'REVIEW'], 6),
       ('INAPPROPRIATE_CONTENT', 'Nội dung không phù hợp', ARRAY ['LISTING', 'USER', 'MESSAGE', 'REVIEW'], 7),
       ('OTHER', 'Khác', ARRAY ['LISTING', 'USER', 'MESSAGE', 'REVIEW'], 8);

-- tab:params, moderation keys (dispute.window_days is seeded by V19; audit.retention_months belongs to V21)
INSERT INTO app_parameters (key, value, description)
VALUES ('report.max_per_day', '10', 'Reports per reporter per rolling 24 hours'),
       ('report.duplicate_window_hours', '24', 'Window against a repeated report of the same target (hours)'),
       ('appeal.window_days', '14', 'Window to appeal a sanction (days)')
ON CONFLICT (key) DO NOTHING;

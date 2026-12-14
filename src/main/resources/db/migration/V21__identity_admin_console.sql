-- Module: Identity + Admin. R1 Admin Console backend (plan docs/plans/moderation-admin-plan.md section 9, A0):
-- Admin Console roles (FR-AD-02, ch4 user_roles), TOTP second factor (FR-AD-01, NFR-30), admin-web sessions
-- (refresh_tokens.client_type), DAU source (FR-AD-04, D13), forced password change (ch6, D15) and the
-- append-only audit log of the data dictionary (FR-AD-03, ch4 audit_log, D12).

CREATE TABLE user_roles
(
    user_id    UUID        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    role       VARCHAR(20) NOT NULL
        CONSTRAINT user_roles_role_chk CHECK (role IN ('MODERATOR', 'FINANCE', 'SUPPORT', 'SUPER_ADMIN')),
    granted_by UUID        NOT NULL REFERENCES users (id),
    granted_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (user_id, role)
);
CREATE INDEX user_roles_role_idx ON user_roles (role);

-- Every admin before the Admin Console had every right (R17): they become SUPER_ADMIN, granted by themselves.
INSERT INTO user_roles (user_id, role, granted_by, granted_at)
SELECT id, 'SUPER_ADMIN', id, now()
FROM users
WHERE role = 'ADMIN';

ALTER TABLE users ADD COLUMN totp_secret_enc BYTEA;
ALTER TABLE users
    ADD CONSTRAINT users_totp_secret_admin_chk CHECK (totp_secret_enc IS NULL OR role = 'ADMIN');
ALTER TABLE users ADD COLUMN last_active_at TIMESTAMPTZ;
-- Deviation (plan D15): staff accounts created by someone else must choose their own password first (ch6).
ALTER TABLE users ADD COLUMN password_change_required BOOLEAN NOT NULL DEFAULT FALSE;
UPDATE users SET password_change_required = TRUE WHERE role = 'ADMIN';

ALTER TABLE refresh_tokens ADD COLUMN client_type VARCHAR(10) NOT NULL DEFAULT 'ANDROID'
    CONSTRAINT refresh_tokens_client_type_chk CHECK (client_type IN ('ANDROID', 'ADMIN_WEB'));

-- Deviation (plan D13): one row per user and active day, so DAU of past days stays countable.
CREATE TABLE user_activity_days
(
    user_id UUID NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    day     DATE NOT NULL,
    PRIMARY KEY (user_id, day)
);
CREATE INDEX user_activity_days_day_idx ON user_activity_days (day);

-- audit_log rebuilt to the data dictionary; old rows keep their id, time, actor and action.
ALTER TABLE audit_log RENAME TO audit_log_v2;
ALTER TABLE audit_log_v2 RENAME CONSTRAINT audit_log_pkey TO audit_log_v2_pkey;
ALTER INDEX audit_log_target_idx RENAME TO audit_log_v2_target_idx;
ALTER INDEX audit_log_created_at_idx RENAME TO audit_log_v2_created_at_idx;
ALTER SEQUENCE audit_log_id_seq RENAME TO audit_log_v2_id_seq;

CREATE SEQUENCE audit_log_id_seq;
CREATE TABLE audit_log
(
    id          BIGINT       NOT NULL DEFAULT nextval('audit_log_id_seq'),
    created_at  TIMESTAMPTZ  NOT NULL,
    actor_id    UUID,         -- logical -> users (NULL = SYSTEM)
    actor_roles VARCHAR(60),
    action      VARCHAR(50)  NOT NULL,
    target_type VARCHAR(30)  NOT NULL,
    target_id   VARCHAR(40)  NOT NULL,
    before      JSONB,
    after       JSONB,
    reason      VARCHAR(500),
    ip          INET,
    user_agent  VARCHAR(200),
    request_id  VARCHAR(64),
    PRIMARY KEY (id, created_at)
);
ALTER SEQUENCE audit_log_id_seq OWNED BY audit_log.id;
CREATE INDEX audit_log_created_at_idx ON audit_log (created_at DESC, id DESC);
CREATE INDEX audit_log_actor_idx ON audit_log (actor_id, created_at DESC);
CREATE INDEX audit_log_action_idx ON audit_log (action, created_at DESC);
CREATE INDEX audit_log_target_idx ON audit_log (target_type, target_id);

INSERT INTO audit_log (id, created_at, actor_id, action, target_type, target_id, after, reason)
SELECT id,
       created_at,
       actor_id,
       action,
       coalesce(target_type, 'USER'),
       coalesce(target_id::text, ''),
       nullif(detail - 'reason', '{}'::jsonb),
       left(detail ->> 'reason', 500)
FROM audit_log_v2;
SELECT setval('audit_log_id_seq', greatest((SELECT max(id) FROM audit_log), 1));
DROP TABLE audit_log_v2;

-- Append-only (FR-AD-03, plan D12): UPDATE is always refused; DELETE and TRUNCATE only inside a transaction
-- of the retention job, which sets nearby.audit_purge = 'on' with SET LOCAL.
CREATE FUNCTION audit_log_append_only() RETURNS trigger
    LANGUAGE plpgsql AS
$$
BEGIN
    IF TG_OP <> 'UPDATE' AND current_setting('nearby.audit_purge', TRUE) = 'on' THEN
        IF TG_LEVEL = 'ROW' THEN
            RETURN OLD;
        END IF;
        RETURN NULL;
    END IF;
    RAISE EXCEPTION 'audit_log is append-only: % refused', TG_OP USING ERRCODE = 'insufficient_privilege';
END;
$$;

CREATE TRIGGER audit_log_append_only_row
    BEFORE UPDATE OR DELETE
    ON audit_log
    FOR EACH ROW
EXECUTE FUNCTION audit_log_append_only();

CREATE TRIGGER audit_log_append_only_truncate
    BEFORE TRUNCATE
    ON audit_log
    FOR EACH STATEMENT
EXECUTE FUNCTION audit_log_append_only();

INSERT INTO app_parameters (key, value, description)
VALUES ('audit.retention_months', '12', 'Admin audit log rows are kept this long, months (FR-AD-03)');

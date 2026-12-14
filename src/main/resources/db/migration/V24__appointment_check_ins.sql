CREATE TABLE appointment_check_in_nonces (
    appointment_id UUID NOT NULL REFERENCES appointments (id) ON DELETE CASCADE,
    user_id        UUID NOT NULL, -- logical -> users
    nonce          UUID NOT NULL,
    expires_at     TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (appointment_id, user_id)
);

CREATE INDEX appointment_check_in_nonces_expiry_idx ON appointment_check_in_nonces (expires_at);
CREATE INDEX appointment_check_in_nonces_user_idx ON appointment_check_in_nonces (user_id);

CREATE TABLE appointment_check_ins (
    appointment_id  UUID NOT NULL REFERENCES appointments (id) ON DELETE CASCADE,
    user_id         UUID NOT NULL, -- logical -> users
    location        geography(Point, 4326) NOT NULL,
    accuracy_meters DOUBLE PRECISION NOT NULL CHECK (accuracy_meters > 0 AND accuracy_meters <= 100),
    fix_at          TIMESTAMPTZ NOT NULL,
    recorded_at     TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (appointment_id, user_id)
);

CREATE INDEX appointment_check_ins_retention_idx ON appointment_check_ins (recorded_at);
CREATE INDEX appointment_check_ins_user_idx ON appointment_check_ins (user_id);

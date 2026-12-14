-- Platform: one instance per scheduled job (NFR-20 "job định kỳ chỉ chạy trên một instance", register X-W2).
-- ShedLock's JDBC table; not part of the data dictionary (like the event outbox). lock_until and locked_at come
-- from the database clock (usingDbTime), so instances with skewed clocks still agree. They are TIMESTAMP holding
-- UTC wall time, the type ShedLock's PostgreSQL statements compare with (timezone('utc', CURRENT_TIMESTAMP));
-- TIMESTAMPTZ would shift the comparison by the session time zone.

CREATE TABLE shedlock
(
    name       VARCHAR(64)  NOT NULL PRIMARY KEY,
    lock_until TIMESTAMP    NOT NULL,
    locked_at  TIMESTAMP    NOT NULL,
    locked_by  VARCHAR(255) NOT NULL
);

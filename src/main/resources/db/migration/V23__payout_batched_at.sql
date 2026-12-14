-- BG-3 (Admin Console W08, FR-AD-09): list payout batches newest first. A batch has no
-- table of its own (payouts.batch_ref, V18), so every payout records when it joined its batch.
ALTER TABLE payouts ADD COLUMN batched_at TIMESTAMPTZ;

-- Existing batches: the ref is "PB-<yyyyMMdd-HHmmss in Asia/Ho_Chi_Minh>-<4 chars>" (FinanceService).
UPDATE payouts
SET batched_at = (to_timestamp(substring(batch_ref FROM 4 FOR 15), 'YYYYMMDD-HH24MISS')::timestamp
                  AT TIME ZONE 'Asia/Ho_Chi_Minh')
WHERE batch_ref IS NOT NULL;

ALTER TABLE payouts
    ADD CONSTRAINT payouts_batched_at_chk CHECK ((batch_ref IS NULL) = (batched_at IS NULL));

CREATE INDEX payouts_batches_idx ON payouts (batched_at DESC, batch_ref DESC) WHERE batch_ref IS NOT NULL;

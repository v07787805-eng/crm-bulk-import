
-- Add worker ownership and lease tracking to the outbox.

ALTER TABLE import_outbox
    ADD COLUMN worker_id VARCHAR(150) NULL,
    ADD COLUMN lease_until TIMESTAMP NULL;

CREATE INDEX idx_outbox_worker_lease
    ON import_outbox (status, lease_until);

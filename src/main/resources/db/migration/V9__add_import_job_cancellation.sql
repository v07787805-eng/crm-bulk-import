ALTER TABLE import_job
    ADD COLUMN cancel_requested BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN cancelled_at TIMESTAMP NULL,
    ADD COLUMN cancelled_by BIGINT NULL,
    ADD COLUMN cancellation_reason VARCHAR(500) NULL,
    ADD CONSTRAINT fk_job_cancelled_by
        FOREIGN KEY (cancelled_by) REFERENCES app_user(id);

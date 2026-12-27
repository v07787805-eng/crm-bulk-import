
-- ============================================
-- V1: Initial CRM Bulk Import Database Schema
-- Database: MySQL 8+
-- ============================================

-- 1. CRM organizations
CREATE TABLE tenant (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    name VARCHAR(150) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- 2. Application users
CREATE TABLE app_user (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    tenant_id BIGINT NOT NULL,
    name VARCHAR(150) NOT NULL,
    email VARCHAR(255) NOT NULL,
    role VARCHAR(30) NOT NULL DEFAULT 'USER',
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT fk_user_tenant
        FOREIGN KEY (tenant_id) REFERENCES tenant(id),

    CONSTRAINT uk_user_tenant_email
        UNIQUE (tenant_id, email)
);

-- 3. CRM customers
CREATE TABLE customer (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    tenant_id BIGINT NOT NULL,
    external_ref VARCHAR(100) NOT NULL,
    full_name VARCHAR(200) NOT NULL,
    email VARCHAR(255) NOT NULL,
    phone VARCHAR(15),
    country_code CHAR(2),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
        ON UPDATE CURRENT_TIMESTAMP,

    CONSTRAINT fk_customer_tenant
        FOREIGN KEY (tenant_id) REFERENCES tenant(id),

    CONSTRAINT uk_customer_tenant_external_ref
        UNIQUE (tenant_id, external_ref),

    INDEX idx_customer_tenant_email (tenant_id, email)
);

-- 4. Reusable column mappings
CREATE TABLE column_mapping (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    tenant_id BIGINT NOT NULL,
    created_by BIGINT NOT NULL,
    name VARCHAR(150) NOT NULL,
    version INT NOT NULL DEFAULT 1,
    mapping_rules JSON NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
        ON UPDATE CURRENT_TIMESTAMP,

    CONSTRAINT fk_mapping_tenant
        FOREIGN KEY (tenant_id) REFERENCES tenant(id),

    CONSTRAINT fk_mapping_user
        FOREIGN KEY (created_by) REFERENCES app_user(id),

    CONSTRAINT uk_mapping_version
        UNIQUE (tenant_id, name, version)
);

-- 5. Import jobs
CREATE TABLE import_job (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    tenant_id BIGINT NOT NULL,
    created_by BIGINT NOT NULL,
    mapping_id BIGINT,
    mapping_snapshot JSON NOT NULL,

    original_file_name VARCHAR(255) NOT NULL,
    storage_key VARCHAR(500) NOT NULL,
    file_size_bytes BIGINT NOT NULL,
    file_sha256 CHAR(64),

    status VARCHAR(30) NOT NULL DEFAULT 'QUEUED',
    dry_run BOOLEAN NOT NULL DEFAULT FALSE,

    total_records BIGINT NOT NULL DEFAULT 0,
    processed_records BIGINT NOT NULL DEFAULT 0,
    created_records BIGINT NOT NULL DEFAULT 0,
    failed_records BIGINT NOT NULL DEFAULT 0,

    worker_id VARCHAR(150),
    lease_token VARCHAR(100),
    lease_until TIMESTAMP NULL,
    attempt_count INT NOT NULL DEFAULT 0,

    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    started_at TIMESTAMP NULL,
    completed_at TIMESTAMP NULL,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
        ON UPDATE CURRENT_TIMESTAMP,

    CONSTRAINT fk_job_tenant
        FOREIGN KEY (tenant_id) REFERENCES tenant(id),

    CONSTRAINT fk_job_user
        FOREIGN KEY (created_by) REFERENCES app_user(id),

    CONSTRAINT fk_job_mapping
        FOREIGN KEY (mapping_id) REFERENCES column_mapping(id)
        ON DELETE SET NULL,

    INDEX idx_job_tenant_status_created
        (tenant_id, status, created_at),

    INDEX idx_job_lease
        (status, lease_until)
);

-- 6. Individual processed CSV records
CREATE TABLE import_row (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    job_id BIGINT NOT NULL,
    record_number BIGINT NOT NULL,
    external_ref VARCHAR(100),
    status VARCHAR(30) NOT NULL,
    processed_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT fk_import_row_job
        FOREIGN KEY (job_id) REFERENCES import_job(id)
        ON DELETE CASCADE,

    CONSTRAINT uk_import_job_record
        UNIQUE (job_id, record_number),

    INDEX idx_import_row_external_ref
        (job_id, external_ref)
);

-- 7. Validation errors
CREATE TABLE import_error (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    job_id BIGINT NOT NULL,
    record_number BIGINT NOT NULL,
    column_name VARCHAR(150),
    rejected_value TEXT,
    error_message VARCHAR(1000) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT fk_import_error_job
        FOREIGN KEY (job_id) REFERENCES import_job(id)
        ON DELETE CASCADE,

    INDEX idx_import_error_job_record
        (job_id, record_number, id)
);

-- 8. Processing checkpoints
CREATE TABLE import_checkpoint (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    job_id BIGINT NOT NULL,
    last_committed_record_number BIGINT NOT NULL DEFAULT 0,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
        ON UPDATE CURRENT_TIMESTAMP,

    CONSTRAINT fk_checkpoint_job
        FOREIGN KEY (job_id) REFERENCES import_job(id)
        ON DELETE CASCADE,

    CONSTRAINT uk_checkpoint_job UNIQUE (job_id)
);

-- 9. Transactional outbox
CREATE TABLE import_outbox (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    event_type VARCHAR(100) NOT NULL,
    aggregate_id BIGINT NOT NULL,
    payload JSON NOT NULL,
    status VARCHAR(30) NOT NULL DEFAULT 'PENDING',
    attempt_count INT NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    published_at TIMESTAMP NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,

    INDEX idx_outbox_pending (status, next_attempt_at)
);

-- 10. API idempotency keys
CREATE TABLE import_idempotency (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    tenant_id BIGINT NOT NULL,
    idempotency_key VARCHAR(150) NOT NULL,
    request_hash CHAR(64) NOT NULL,
    job_id BIGINT,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT fk_idempotency_tenant
        FOREIGN KEY (tenant_id) REFERENCES tenant(id),

    CONSTRAINT fk_idempotency_job
        FOREIGN KEY (job_id) REFERENCES import_job(id),

    CONSTRAINT uk_tenant_idempotency
        UNIQUE (tenant_id, idempotency_key)
);

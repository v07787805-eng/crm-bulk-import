# Architecture & Design — Growfin CRM Bulk CSV Import Platform

## 1. System Architecture

```mermaid
flowchart LR
    UI["React + Vite Frontend<br/>(npm run dev :5173)"] -->|JWT Bearer + Idempotency-Key| API["Spring Boot API (:8081)<br/>ImportController / MappingController"]
    API -->|Validate & Store CSV| Storage["FileStorageService<br/>(Local Disk / AWS S3)"]
    API -->|1 Tx: import_job + import_outbox + import_idempotency| MySQL[("MySQL 8.0<br/>Flyway V1–V9")]
    Outbox["OutboxScheduler / OutboxPublisherService"] -->|Publish jobId| SQS["AWS SQS Queue<br/>(or MockMessagePublisher)"]
    SQS -->|Long Poll| Consumer["SqsMessageConsumer<br/>(or ImportJobScheduler fallback)"]
    SQS -->|Max Receives| DLQ["AWS SQS Dead-Letter Queue"]
    Consumer --> Worker["ImportJobWorkerService"]
    Worker -->|Stream 500-row batches| Processor["ImportBatchProcessor<br/>(JdbcTemplate + Savepoints)"]
    Processor -->|Persist customers, errors, rows, checkpoint| MySQL
    Recovery["ImportJobRecoveryScheduler (30s)"] -->|Recover expired 2m leases| MySQL
```

## 2. Import Processing Lifecycle
1. **Upload & Validation (`POST /api/imports`)**:
   - `CsvFileValidator` checks non-empty, `.csv` extension, and `<= 50 MB` (`51 MB` multipart request limit).
   - `CsvEncodingValidator` streams UTF-8 validation (supports optional BOM and multi-byte characters across 8192-byte boundaries).
   - `ImportService` computes SHA-256 `requestHash` (`file` + `mappingId` + `dryRun`) and checks `Idempotency-Key`.
   - `ImportJobPersistenceService.validateMappingForTenant` verifies the mapping exists, belongs to the tenant, and is not soft-deleted **before** uploading to S3/local storage.
   - `ImportJobPersistenceService.createImportJob` atomically inserts `import_job` (`QUEUED`), `import_outbox` (`PENDING`), and `import_idempotency` in one transaction. On a concurrent idempotency race (`DataIntegrityViolationException`), the losing request deletes its own newly uploaded file and returns the existing job (or `409 Conflict` on hash mismatch).
2. **Asynchronous Dispatch & Execution**:
   - `OutboxScheduler` (5s) claims pending outbox events with a 2-minute lease (`worker_id`, `lease_until`) and publishes `{"jobId": <id>}` to SQS (`aws` profile) or `MockMessagePublisher` (`local` profile), retrying up to 10 times with exponential backoff.
   - `SqsMessageConsumer` (`aws`) and `ImportJobScheduler` (fallback poller for `QUEUED` recovered/retried jobs) invoke `ImportJobWorkerService.processJob(jobId)`.
   - `ImportJobService.claimJob` acquires a `PESSIMISTIC_WRITE` (`SELECT ... FOR UPDATE`) lock, enforces `cancelRequested == false`, sets `status = PROCESSING`, assigns a `workerId` + `leaseToken` + 2-minute `leaseUntil`, and increments `attemptCount`.
3. **500-Row Batch Streaming & Checkpointing**:
   - `CsvImportReader` strips any leading UTF-8 BOM, disallows duplicate headers, and streams records via Apache Commons CSV (`RFC4180`).
   - `CsvBatchImportService` skips rows `<= lastCommittedRecordNumber` (rebuilding `seenDryRunExternalRefs` for dry-runs), renews the 2-minute worker lease before each 500-row batch, and checks `isCancellationRequested(jobId)` before and after each batch.
   - `ImportBatchProcessor` executes inside a per-batch `@Transactional` boundary:
     - Batch `IN` lookups check existing `customer.external_ref` (tenant-scoped) and `import_row.external_ref` (job-scoped).
     - Live imports batch-insert `customer`, `import_error`, and `import_row` via `JdbcTemplate.batchUpdate` (`JDBC_BATCH_SIZE = 500`).
     - A JDBC `Savepoint` protects `customer` batch inserts: if a concurrent job triggers MySQL `1062` on `uk_customer_tenant_external_ref`, only that batch savepoint rolls back and falls back to per-row savepoint inserts so valid rows commit and the duplicate becomes an `ImportError`.
     - Dry-runs skip `customer` and `import_row` inserts while persisting `import_error` and updating `processedRecords` / `failedRecords` / `import_checkpoint`.
4. **Retries, Recovery, DLQ & Cancellation**:
   - `ImportJobFailureService` classifies `IllegalArgumentException` as `PERMANENT` and other errors as `RETRYABLE` (exponential backoff `30s`, `60s`, `120s`, `240s`, capped at `900s`, max 5 attempts), sanitizing `failure_reason` before saving.
   - `ImportJobRecoveryScheduler` (30s) recovers expired `PROCESSING` leases (`lease_until <= now`), finalizing `CANCELLED` jobs or re-queuing/failing others.
   - `POST /api/imports/{id}/cancel` implements **Partial Commit Cancellation**: `QUEUED` jobs cancel immediately; `PROCESSING` jobs set `cancelRequested = true` so the active batch finishes safely and stops before the next batch, retaining all committed customers and recording `unprocessedRecords = totalRecords - processedRecords`.

## 3. Database Schema (Flyway V1–V9)
- `tenant`, `app_user` (with `password_hash`, `role`, unique `(tenant_id, email)`).
- `customer` (unique `(tenant_id, external_ref)` via `uk_customer_tenant_external_ref`, index `(tenant_id, email)`).
- `column_mapping` (`mapping_family_id`, `version`, `mapping_rules` JSON, `deleted` soft-delete, unique `(tenant_id, name, version)`).
- `import_job` (tenant/user/mapping FKs, `mapping_snapshot` JSON, `status`, `dry_run`, counters, lease columns, `failure_reason`, `next_attempt_at`, cancellation columns, indexes `(tenant_id, status, created_at)` and `(status, lease_until)`).
- `import_row`, `import_error`, `import_checkpoint` (unique `job_id`), `import_outbox`, `import_idempotency` (unique `(tenant_id, idempotency_key)`).

## 4. Security & 512 MB Memory Design
- **Security**: Stateless JWT (`HS256`), tenant-scoped repository queries on every endpoint, CSV formula injection neutralization (`'` prefix on `=`, `+`, `-`, `@`, `\t`, `\r` in `ImportErrorCsvExportService`), sanitized `failure_reason`, `open-in-view=false`, and configurable CORS.
- **512 MB Container**: `Dockerfile` sets `-XX:+UseContainerSupport -XX:MaxRAMPercentage=65.0 -XX:InitialRAMPercentage=35.0 -XX:+ExitOnOutOfMemoryError`, HikariCP is bounded (`maximum-pool-size=10`, `minimum-idle=2`), and CSV records stream in 500-row batches.

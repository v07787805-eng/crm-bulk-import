# Second-Phase Advanced Failure Scenario Audit

**Repository:** `import-api` (`production-hardening`)  
**Audit Date:** 2026-12-30  
**Latest Full Verification Run:** `.\mvnw.cmd clean verify` — **421 tests run, 0 failures, 0 errors, 0 skipped (`BUILD SUCCESS`)**

> **Honesty & Verification Policy:**  
> - Scenarios backed only by Mockito unit tests (no real MySQL / AWS runtime) are explicitly marked **UNIT-TESTED ONLY** or **PARTIALLY VERIFIED**.  
> - Scenarios with **no runtime test** are explicitly classified **UNVERIFIED**.  
> - Only scenarios proven against real MySQL 8 (`FailureScenarioIntegrationTest`, `ImportBatchProcessorIntegrationTest`, `ImportJobRepositoryIntegrationTest`, `TenantIsolationSecurityTest`) are marked **VERIFIED (MySQL Integration)**.

---

## Summary Table

| # | Scenario | Classification | Genuine Defect Found / Fix Applied |
|---|---|---|---|
| 1 | Concurrent worker acquisition & stale worker execution | **VERIFIED (MySQL Integration)** | Added concurrent `claimJob` + stale-worker test in `FailureScenarioIntegrationTest` |
| 2 | Lease expiration during an active transaction | **VERIFIED (MySQL Integration + Unit)** | Verified lease expiry -> recovery -> stale token rejection in `FailureScenarioIntegrationTest` |
| 3 | DB failure between customer insert & checkpoint persistence | **VERIFIED (MySQL Integration)** | None (single `@Transactional` boundary rolls back atomically) |
| 4 | Transaction commits but SQS acknowledgement fails | **PARTIALLY VERIFIED (Unit + MySQL Checkpoint)** | Live AWS SQS redelivery not testable locally without AWS/LocalStack |
| 5 | Duplicate SQS messages & visibility timeout expiration | **PARTIALLY VERIFIED (Unit + MySQL Claim)** | Live AWS SQS visibility expiry requires AWS staging / LocalStack |
| 6 | Outbox publication succeeds but DB marking fails | **UNIT-TESTED ONLY (Mockito)** | No real MySQL + SQS integration test |
| 7 | Simultaneous imports inserting duplicate external references | **VERIFIED (MySQL Integration)** | None (savepoint rollback + `uk_customer_tenant_external_ref` fallback) |
| 8 | Multiple 200K imports running concurrently under 512 MB | **UNVERIFIED** | Single 200K reached ~410 MB; concurrent 200K risk remains |
| 9 | Database deadlocks and connection pool exhaustion | **UNVERIFIED** | No deadlock/pool-exhaustion chaos test executed |
| 10 | S3 upload succeeds but database transaction fails | **UNIT-TESTED ONLY (Mockito)** | No live S3 + MySQL rollback test |
| 11 | Database transaction succeeds but S3 upload fails | **VERIFIED BY DESIGN + UNIT TEST** | S3 upload executes before DB transaction; DB never starts on S3 failure |
| 12 | S3 object disappears before worker processing | **UNIT-TESTED ONLY (Mockito)** | Minor: `NoSuchKeyException` retries 5x as `RETRYABLE` before `FAILED` |
| 13 | Application crashes during batch processing | **VERIFIED (MySQL Integration)** | Added live crash-to-checkpoint resume test in `FailureScenarioIntegrationTest` |
| 14 | Cancellation during batch processing | **VERIFIED (MySQL Integration + Unit)** | None |
| 15 | Cancellation and recovery occurring simultaneously | **VERIFIED (MySQL Integration)** | Added expired `cancelRequested=true` recovery test in `FailureScenarioIntegrationTest` |
| 16 | Concurrent requests using the same idempotency key | **VERIFIED (MySQL Integration)** | **DEFECT FIXED:** `LazyInitializationException` on `ImportIdempotency.job` (`@EntityGraph` added) |
| 17 | Same idempotency key with different payloads | **VERIFIED (MySQL Integration)** | Verified `409 Conflict` against MySQL in `FailureScenarioIntegrationTest` |
| 18 | Cross-tenant access to imports, mappings & error CSV | **VERIFIED (MySQL + MockMvc Security)** | None |
| 19 | Mapping changes after job submission | **VERIFIED (MySQL Integration)** | Added post-submission mapping edit/delete snapshot test in `FailureScenarioIntegrationTest` |
| 20 | DLQ redrive and duplicate event handling | **PARTIALLY VERIFIED (Unit)** | Live AWS SQS DLQ redrive is **UNVERIFIED** locally without AWS |

---

## Detailed Scenario Analysis

### 1. Concurrent worker acquisition and stale worker execution
- **Existing implementation:** `ImportJobService.claimJob` acquires an exclusive InnoDB row lock via `ImportJobRepository.findByIdForUpdate` (`@Lock(LockModeType.PESSIMISTIC_WRITE)`), assigns `workerId`, a fresh UUID `leaseToken`, and a 2-minute `leaseUntil`. Subsequent operations (`renewLease`, `ImportBatchProcessor.verifyOwnership`, `completeJob`, `failJob`) require matching `(workerId, leaseToken)` and `leaseUntil > now`.
- **Existing test:** `ImportJobServiceTest` (Mockito), `ImportJobWorkerServiceTest.shouldFailWhenWorkerLeaseIsLostBeforeCompletion` (Mockito), plus newly added `FailureScenarioIntegrationTest.shouldAllowOnlyOneConcurrentWorkerToClaimAndRejectStaleWorkerAfterLeaseExpiry` (real MySQL 8 with 2 racing threads).
- **Actual test result:** **PASS** — `ImportJobServiceTest` (6/6), `ImportJobWorkerServiceTest` (5/5), `FailureScenarioIntegrationTest` (5/5).
- **Missing protection:** None for MySQL-coordinated ownership.
- **Fix applied:** Added real MySQL concurrent-claim + stale-worker test in `FailureScenarioIntegrationTest`.
- **Remaining risk:** Low. If an external non-DB side effect were added later, `leaseToken` would need to act as a monotonic fencing token on that external resource too.

### 2. Lease expiration during an active transaction
- **Existing implementation:** `CsvBatchImportService.processBatchWithLeaseRenewal` calls `ImportJobLeaseService.renewLease` before each 500-row batch. Inside `ImportBatchProcessor.processBatch` (`@Transactional`), `jobRepository.findByIdForUpdate(jobId)` + `verifyOwnership` re-checks `workerId`, `leaseToken`, and `leaseUntil > now` inside the same transaction as `customer` and `import_checkpoint` writes.
- **Existing test:** `CsvBatchImportServiceTest.shouldStopProcessingWhenLeaseRenewalFails` (Mockito), `FailureScenarioIntegrationTest.shouldAllowOnlyOneConcurrentWorkerToClaimAndRejectStaleWorkerAfterLeaseExpiry` (real MySQL 8).
- **Actual test result:** **PASS** — `FailureScenarioIntegrationTest` (5/5).
- **Missing protection:** None for pre-`verifyOwnership` expiry. If a single 500-row `batchUpdate` stalled for >2 minutes *after* passing `verifyOwnership`, its `FOR UPDATE` row lock on `import_job` blocks recovery/other workers until commit or `innodb_lock_wait_timeout`.
- **Fix applied:** Verified expired-lease recovery and stale-token batch rejection in real MySQL.
- **Remaining risk:** Low; 500-row JDBC batches normally complete in <1s vs. 120s lease.

### 3. Database failure between customer insertion and checkpoint persistence
- **Existing implementation:** `ImportBatchProcessor.processBatch` is `@Transactional` and binds `JdbcTemplate` / JDBC `Savepoint` operations to the Spring transaction via `DataSourceUtils.getConnection(dataSource)`. Customer inserts, error inserts, `import_row` inserts, `import_job` counters, and `import_checkpoint` updates share one MySQL transaction.
- **Existing test:** `ImportBatchProcessorIntegrationTest.shouldRollbackBatchTransactionWhenDatabaseConstraintFails` (real MySQL 8).
- **Actual test result:** **PASS** — `ImportBatchProcessorIntegrationTest` (5/5).
- **Missing protection:** None.
- **Fix applied:** None required.
- **Remaining risk:** Minimal.

### 4. Transaction commits but SQS acknowledgement fails
- **Existing implementation:** `SqsMessageConsumer.processMessage` calls `sqsClient.deleteMessage(...)` after `workerService.processJob(jobId)` returns; failures are caught and logged without crashing the polling loop. When SQS redelivers after visibility timeout, `ImportJobService.claimJob` returns `Optional.empty()` for `COMPLETED` jobs (or resumes from `import_checkpoint` if mid-job), and `SqsMessageConsumer` deletes the duplicate message.
- **Existing test:** `SqsMessageConsumerEdgeCasesTest.shouldHandleDeleteMessageFailure` (Mockito `SqsClient`).
- **Actual test result:** **PASS** (unit/mocked SQS) — `SqsMessageConsumerEdgeCasesTest` (13/13). Real SQS redelivery is **UNVERIFIED** locally without AWS/LocalStack.
- **Missing protection:** None in DB/consumer logic; local test uses mocked `SqsClient`.
- **Fix applied:** None.
- **Remaining risk:** Needs end-to-end verification in AWS staging against real SQS visibility redelivery.

### 5. Duplicate SQS messages and visibility timeout expiration
- **Existing implementation:** `SqsMessageConsumer` sets `visibilityTimeout(visibilityTimeoutSeconds)` (default `300s`). Duplicate or prematurely redelivered messages invoke `workerService.processJob(jobId)` -> `claimJob(jobId, workerId)`, which rejects claiming any job whose `status == PROCESSING` and `leaseUntil > now`, or terminal `COMPLETED`/`FAILED`/`CANCELLED`, allowing `SqsMessageConsumer` to delete the duplicate.
- **Existing test:** `ImportJobWorkerServiceTest.shouldNotProcessWhenJobCannotBeClaimed`, `SqsMessageConsumerEdgeCasesTest.shouldStopAcceptingNewMessagesAfterShutdownAndUseConfiguredVisibilityTimeout` (Mockito).
- **Actual test result:** **PASS** (unit/mocked SQS). Live SQS visibility expiry during >300s imports is **UNVERIFIED** locally.
- **Missing protection:** `SqsMessageConsumer` does not call `ChangeMessageVisibility` heartbeat for >300s jobs; if Worker B deletes a duplicate SQS message while Worker A is still running and Worker A later crashes, recovery relies on MySQL `ImportJobRecoveryScheduler` (which works, but leaves SQS out of the loop).
- **Fix applied:** None.
- **Remaining risk:** Medium for >5-minute imports in AWS; adding an SQS visibility heartbeat or increasing `SQS_VISIBILITY_TIMEOUT_SECONDS` reduces duplicate deliveries.

### 6. Outbox event publication succeeds but database marking fails
- **Existing implementation:** `OutboxPublisherService.publishEvent` sends to `MessagePublisher` first, then calls `outboxRepository.markPublished(...)`. If `markPublished` fails or the app crashes before it commits, `ImportOutbox` stays `PENDING` until its 2-minute `leaseUntil` expires, then `OutboxService.claimPendingEvents` (`PESSIMISTIC_WRITE`) re-claims and republishes (at-least-once). Downstream `claimJob` deduplicates at the job level.
- **Existing test:** `OutboxPublisherServiceTest` (Mockito).
- **Actual test result:** **PASS** (`OutboxPublisherServiceTest` 8/8, **UNIT-TESTED ONLY**).
- **Missing protection:** No automated purge job for old `PUBLISHED` outbox rows (table grows over time), and no real MySQL `OutboxService` + `OutboxPublisherService` integration test.
- **Fix applied:** None.
- **Remaining risk:** Low for correctness; medium for long-term `import_outbox` table growth without archival/purge.

### 7. Simultaneous imports inserting duplicate external references
- **Existing implementation:** `ImportBatchProcessor.processBatch` performs a batch `IN` lookup, then wraps `JdbcTemplate.batchUpdate` in a JDBC `Savepoint` (`batch_customers`). On `DataIntegrityViolationException` specifically matching MySQL error `1062` + `uk_customer_tenant_external_ref`, it rolls back to `batch_customers`, inserts rows individually with per-row savepoints, records `ImportError` for the colliding row(s), and commits all valid rows.
- **Existing test:** `ImportBatchProcessorIntegrationTest.shouldHandleConcurrentDuplicateExternalRefAcrossJobsWithoutRollingBackValidRows` (2 concurrent threads against real MySQL 8).
- **Actual test result:** **PASS** — `ImportBatchProcessorIntegrationTest` (5/5).
- **Missing protection:** None.
- **Fix applied:** None required.
- **Remaining risk:** Minimal.

### 8. Multiple 200K imports running concurrently under 512 MB
- **Existing implementation:** Streaming `CsvImportReader` + 500-row batches in `CsvBatchImportService` + HikariCP `maximum-pool-size=10` + `spring.task.scheduling.pool.size=4`.
- **Existing test:** **NONE** for concurrent 200K imports (single 200K import externally measured at ~410 MB).
- **Actual test result:** **UNVERIFIED**.
- **Missing protection:** `SqsMessageConsumer` (`@Scheduled`) and `ImportJobScheduler` (`@Scheduled`, `PageRequest.of(0, 5)`) do not enforce a global or per-tenant cap on concurrent active `PROCESSING` jobs, nor cap `seenDryRunExternalRefs` memory in dry-run mode. If 2+ 200K dry-run or heavy imports run simultaneously inside 512 MB, JVM heap may exceed `-Xmx` and OOM.
- **Fix applied:** None (documented honestly to avoid risky architectural changes without load-test baseline).
- **Remaining risk:** **HIGH** if multiple 200K imports execute concurrently on a single 512 MB container; mitigate by limiting active worker concurrency (e.g., max 1–2 concurrent jobs per 512 MB instance) or scaling memory/replicas.

### 9. Database deadlocks and connection pool exhaustion
- **Existing implementation:** HikariCP is configured for 512 MB (`maximum-pool-size=10`, `minimum-idle=2`, `connection-timeout=10000`, `leak-detection-threshold=30000`). `ImportJobWorkerService.classifyFailure` classifies DB exceptions (`DataAccessException`) as `RETRYABLE` (up to 5 attempts with backoff).
- **Existing test:** **NONE** (no test induces InnoDB deadlocks or exhausts all 10 HikariCP connections).
- **Actual test result:** **UNVERIFIED**.
- **Missing protection:** No explicit deadlock-specific retry jitter beyond job-level backoff (`30s`..`900s`).
- **Fix applied:** None.
- **Remaining risk:** Medium under high multi-worker contention if `maximum-pool-size=10` is shared across HTTP API + schedulers + multiple workers.

### 10. S3 upload succeeds but database transaction fails
- **Existing implementation:** `ImportService.createImport` wraps `persistenceService.createImportJob` in `try/catch`, calling `deleteStoredFileAfterFailure(storedFile, exception)` on failure while preserving the original exception if S3 deletion also fails.
- **Existing test:** `ImportServiceEdgeCasesTest.shouldDeleteStoredFileAndAttachSuppressedExceptionWhenPersistenceFails` (Mockito).
- **Actual test result:** **PASS** (`ImportServiceEdgeCasesTest` 12/12, **UNIT-TESTED ONLY**).
- **Missing protection:** An abrupt `kill -9` / OOM between `putObject` and DB commit cannot execute the Java `catch` cleanup (requires an S3 lifecycle expiration policy in AWS).
- **Fix applied:** None.
- **Remaining risk:** Low (mitigated in AWS by S3 Lifecycle cleanup rules).

### 11. Database transaction succeeds but S3 upload fails
- **Existing implementation:** In `ImportService.createImport`, `fileStorageService.upload(...)` runs **before** `persistenceService.createImportJob(...)`. Therefore, if S3 upload fails (`IllegalStateException` / `SdkException`), `createImportJob` is never called and no DB transaction starts.
- **Existing test:** `ImportServiceEdgeCasesTest.shouldThrowIllegalStateWhenFileStreamsThrowIOException` + `S3FileStorageServiceTest` (Mockito).
- **Actual test result:** **PASS** (by design + unit tests).
- **Missing protection:** None.
- **Fix applied:** None.
- **Remaining risk:** Minimal.

### 12. S3 object disappears before worker processing
- **Existing implementation:** `S3FileStorageService.download` catches `SdkException` (`NoSuchKeyException`) and throws `IllegalStateException("Unable to download file from S3")`. `ImportJobWorkerService` catches it and calls `failureService.handleFailure(...)`, retrying up to 5 times before marking the job `FAILED` with a sanitized `failureReason`.
- **Existing test:** `ImportJobWorkerServiceTest.shouldHandleFailureWhenFileDownloadFails` (Mockito).
- **Actual test result:** **PASS** (`ImportJobWorkerServiceTest` 5/5, **UNIT-TESTED ONLY**).
- **Missing protection:** `NoSuchKeyException` is permanent rather than transient, so retrying 5 times wastes retry cycles before failing.
- **Fix applied:** None.
- **Remaining risk:** Low (job still reaches terminal `FAILED` safely without data corruption).

### 13. Application crashes during batch processing
- **Existing implementation:** Each 500-row batch commits `customer`, `import_error`, `import_row`, `import_job` counters, and `import_checkpoint.last_committed_record_number` atomically. After crash/lease expiry, `ImportJobRecoveryService.recoverExpiredJobs` resets the job to `QUEUED` (if `attemptCount < 5`), and `CsvBatchImportService` skips `recordNumber <= lastCommittedRecord`.
- **Existing test:** `ImportBatchProcessorIntegrationTest.shouldSkipCustomersAndImportRowsOnDryRunAndRecoverDuplicatesFromCheckpoint` (dry-run) + newly added `FailureScenarioIntegrationTest.shouldResumeLiveImportFromCheckpointAfterCrashWithoutDuplicatingCommittedBatches` (live import on real MySQL 8).
- **Actual test result:** **PASS** — `FailureScenarioIntegrationTest` (5/5).
- **Missing protection:** None for batch-level crash recovery.
- **Fix applied:** Added live-import crash + recovery + checkpoint resume MySQL integration test.
- **Remaining risk:** Minimal.

### 14. Cancellation during batch processing
- **Existing implementation:** `ImportService.cancelImport` locks `import_job` (`findByIdAndTenantIdForUpdate`), immediately cancels `QUEUED` jobs or sets `cancelRequested = true` on `PROCESSING` jobs. `CsvBatchImportService` checks `isCancellationRequested(jobId)` at batch boundaries and stops; `ImportJobWorkerService` transitions to `CANCELLED` via `cancelProcessingJob`, retaining committed rows.
- **Existing test:** `ImportCancellationTest` (8/8 unit), `ImportBatchProcessorIntegrationTest.shouldRetainCommittedCustomersAndStopProcessingOnCancellation` (MySQL).
- **Actual test result:** **PASS** — `ImportCancellationTest` (8/8), `ImportBatchProcessorIntegrationTest` (5/5).
- **Missing protection:** None.
- **Fix applied:** None.
- **Remaining risk:** Minimal.

### 15. Cancellation and recovery occurring simultaneously
- **Existing implementation:** `ImportJobRecoveryService.recoverExpiredJobs` runs `recoverExpiredCancelledJobs` (setting `PROCESSING` + `cancelRequested = true` + expired lease directly to `CANCELLED`) before `recoverExpiredJobs` (which explicitly filters `AND j.cancelRequested = FALSE`). `ImportJobService.claimJob` also rejects `CANCELLED` and `cancelRequested == true`.
- **Existing test:** `ImportCancellationTest.shouldPreventRetriesAndRecoveriesForCancelledJobs` (Mockito) + newly added `FailureScenarioIntegrationTest.shouldTransitionExpiredCancelRequestedJobToCancelledOnRecoveryAndPreventReclaim` (real MySQL 8).
- **Actual test result:** **PASS** — `FailureScenarioIntegrationTest` (5/5).
- **Missing protection:** None.
- **Fix applied:** Added real MySQL integration test verifying `recoverExpiredJobs` + `claimJob` rejection on `cancelRequested = true`.
- **Remaining risk:** Minimal.

### 16. Concurrent requests using the same idempotency key
- **Existing implementation:** `ImportService.createImport` checks `idempotencyRepository.findByTenantIdAndIdempotencyKey`, catches `DataIntegrityViolationException` from `uk_tenant_idempotency` on races, re-fetches the winner's `ImportIdempotency`, returns the winner's `CreateImportResponse`, and deletes the loser's uploaded `StoredFile`.
- **Existing test:** `ImportServiceEdgeCasesTest.shouldReturnExistingResponseAndDeleteOrphanedFileOnDataIntegrityViolationRace` (Mockito) + newly added `FailureScenarioIntegrationTest.shouldHandleConcurrentIdempotencyRaceAndDifferentPayloadConflictInMySql` (2 concurrent threads against real MySQL 8).
- **Actual test result:** Initially **FAILED** on real MySQL with `org.hibernate.LazyInitializationException: Could not initialize proxy [com.crm.importapi.entity.ImportJob] - no session` because `ImportIdempotency.job` is `FetchType.LAZY` and `spring.jpa.open-in-view=false`! After fixing, **PASS** (`FailureScenarioIntegrationTest` 5/5).
- **Missing protection (Defect Found):** `ImportIdempotencyRepository.findByTenantIdAndIdempotencyKey` returned a detached lazy `ImportJob` proxy to non-transactional `ImportService.getExistingResponse`, causing HTTP 500 on concurrent race replays and pre-upload idempotency hits!
- **Fix applied:** Added `@EntityGraph(attributePaths = "job")` to `ImportIdempotencyRepository.findByTenantIdAndIdempotencyKey` so `ImportJob` is fetched eagerly in the same query.
- **Remaining risk:** Minimal.

### 17. Same idempotency key with different payloads
- **Existing implementation:** `ImportService.calculateRequestHash` hashes `SHA-256(file) + mappingId + dryRun`. `getExistingResponse` compares `existing.getRequestHash().equals(requestHash)` and throws `ResponseStatusException(HttpStatus.CONFLICT)` on mismatch.
- **Existing test:** `ImportServiceEdgeCasesTest` (Mockito) + `FailureScenarioIntegrationTest.shouldHandleConcurrentIdempotencyRaceAndDifferentPayloadConflictInMySql` (real MySQL 8).
- **Actual test result:** **PASS** — `FailureScenarioIntegrationTest` (5/5).
- **Missing protection:** None.
- **Fix applied:** Benefit of `@EntityGraph(attributePaths = "job")` also applies cleanly here.
- **Remaining risk:** Minimal.

### 18. Cross-tenant access to imports, mappings and error CSV
- **Existing implementation:** `CurrentUserService` extracts `tenantId` from the authenticated JWT; repositories and services scope queries by `tenantId` (`findByIdAndTenantId`, `findByIdAndTenantIdForUpdate`); `SecurityConfig` enforces JWT auth on all `/api/**` endpoints.
- **Existing test:** `TenantIsolationSecurityTest` (4/4 MockMvc + MySQL) and `ImportJobRepositoryIntegrationTest` (5/5 DataJpaTest + MySQL).
- **Actual test result:** **PASS** — `TenantIsolationSecurityTest` (4/4), `ImportJobRepositoryIntegrationTest` (5/5).
- **Missing protection:** None.
- **Fix applied:** None.
- **Remaining risk:** Minimal.

### 19. Mapping changes after job submission
- **Existing implementation:** `ImportJobPersistenceService.createImportJob` snapshots `job.setMappingSnapshot(mapping.getMappingRules())` at creation time, and `ImportJobWorkerService` passes `claim.mappingSnapshot()` to `CsvBatchImportService`.
- **Existing test:** Newly added `FailureScenarioIntegrationTest.shouldUseOriginalMappingSnapshotEvenAfterMappingIsModifiedOrSoftDeleted` (real MySQL 8).
- **Actual test result:** **PASS** — `FailureScenarioIntegrationTest` (5/5).
- **Missing protection:** None.
- **Fix applied:** Added MySQL integration test mutating and soft-deleting `ColumnMapping` after job creation and verifying processing succeeds with the original snapshot.
- **Remaining risk:** Minimal.

### 20. DLQ redrive and duplicate event handling
- **Existing implementation:** `SqsMessageConsumer.processMessage` catches parsing/validation/processing failures without calling `sqsClient.deleteMessage`, allowing SQS redrive policy (`maxReceiveCount`) to move poison messages to the configured DLQ. Duplicate valid `jobId` events are deduplicated by `ImportJobService.claimJob`.
- **Existing test:** `SqsMessageConsumerEdgeCasesTest` (Mockito `SqsClient`).
- **Actual test result:** **PASS** (unit/mocked SQS) — `SqsMessageConsumerEdgeCasesTest` (13/13). Live AWS SQS DLQ redrive is **UNVERIFIED** locally without AWS.
- **Missing protection:** No UI/API DLQ replay endpoint (not part of core requirements, listed only as an optional stretch item in the capstone spec).
- **Fix applied:** None.
- **Remaining risk:** Needs end-to-end verification in AWS staging with real SQS + DLQ redrive policy.

---

## Files Modified / Added in This Audit
- **Fixed Defect:** [ImportIdempotencyRepository.java](file:///C:/Users/91936/Downloads/import-api/import-api/src/main/java/com/crm/importapi/repository/ImportIdempotencyRepository.java) — added `@EntityGraph(attributePaths = "job")` on `findByTenantIdAndIdempotencyKey` to prevent `LazyInitializationException` with `spring.jpa.open-in-view=false`.
- **Added Integration Tests:** [FailureScenarioIntegrationTest.java](file:///C:/Users/91936/Downloads/import-api/import-api/src/test/java/com/crm/importapi/service/FailureScenarioIntegrationTest.java) — 5 MySQL 8 integration tests covering Scenarios 1, 2, 13, 15, 16, 17, and 19.
- **Audit Report:** [ADVANCED_FAILURE_AUDIT.md](file:///C:/Users/91936/Downloads/import-api/import-api/ADVANCED_FAILURE_AUDIT.md).

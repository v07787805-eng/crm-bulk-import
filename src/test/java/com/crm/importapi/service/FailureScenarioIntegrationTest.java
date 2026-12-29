package com.crm.importapi.service;

import com.crm.importapi.csv.CsvBatchImportService;
import com.crm.importapi.dto.CreateImportResponse;
import com.crm.importapi.dto.ImportBatchRow;
import com.crm.importapi.dto.ImportJobClaim;
import com.crm.importapi.entity.AppUser;
import com.crm.importapi.entity.ColumnMapping;
import com.crm.importapi.entity.ImportCheckpoint;
import com.crm.importapi.entity.ImportJob;
import com.crm.importapi.entity.Tenant;
import com.crm.importapi.enums.ImportStatus;
import com.crm.importapi.messaging.MessagePublisher;
import com.crm.importapi.repository.AppUserRepository;
import com.crm.importapi.repository.ColumnMappingRepository;
import com.crm.importapi.repository.CustomerRepository;
import com.crm.importapi.repository.ImportCheckpointRepository;
import com.crm.importapi.repository.ImportJobRepository;
import com.crm.importapi.repository.TenantRepository;
import com.crm.importapi.storage.FileStorageService;
import com.crm.importapi.storage.StoredFile;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.server.ResponseStatusException;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SpringBootTest(properties = {
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.flyway.enabled=true",
        "app.scheduler.queued-jobs.enabled=false"
})
@ActiveProfiles("test")
class FailureScenarioIntegrationTest {

    @MockitoBean
    private FileStorageService fileStorageService;

    @MockitoBean
    private MessagePublisher messagePublisher;

    @Autowired
    private ImportJobService importJobService;

    @Autowired
    private ImportJobLeaseService importJobLeaseService;

    @Autowired
    private ImportJobRecoveryService importJobRecoveryService;

    @Autowired
    private ImportBatchProcessor batchProcessor;

    @Autowired
    private CsvBatchImportService csvBatchImportService;

    @Autowired
    private ImportService importService;

    @Autowired
    private TenantRepository tenantRepository;

    @Autowired
    private AppUserRepository appUserRepository;

    @Autowired
    private ColumnMappingRepository mappingRepository;

    @Autowired
    private ImportJobRepository jobRepository;

    @Autowired
    private CustomerRepository customerRepository;

    @Autowired
    private ImportCheckpointRepository checkpointRepository;

    private Tenant tenant;
    private AppUser user;
    private ColumnMapping mapping;

    private static final String MAPPING_JSON = """
            {
              "external_ref": "Customer ID",
              "full_name": "Name",
              "email": "Email",
              "phone": "Phone",
              "country_code": "Country"
            }
            """;

    @BeforeEach
    void setUp() {
        reset(fileStorageService, messagePublisher);
        String suffix = UUID.randomUUID().toString().substring(0, 8);

        tenant = new Tenant();
        tenant.setName("Audit Tenant " + suffix);
        tenant = tenantRepository.save(tenant);

        user = new AppUser();
        user.setTenant(tenant);
        user.setName("Audit User");
        user.setEmail("audit-" + suffix + "@example.com");
        user.setRole("USER");
        user = appUserRepository.save(user);

        mapping = new ColumnMapping();
        mapping.setTenant(tenant);
        mapping.setCreatedBy(user);
        mapping.setName("Audit Map " + suffix);
        mapping.setVersion(1);
        mapping.setMappingRules(MAPPING_JSON);
        mapping.setMappingFamilyId(UUID.randomUUID().toString());
        mapping.setDeleted(false);
        mapping = mappingRepository.save(mapping);
    }

    private ImportJob createQueuedJob(long totalRecords) {
        ImportJob job = new ImportJob();
        job.setTenant(tenant);
        job.setCreatedBy(user);
        job.setMapping(mapping);
        job.setMappingSnapshot(MAPPING_JSON);
        job.setOriginalFileName("audit.csv");
        job.setStorageKey("audit/" + UUID.randomUUID() + ".csv");
        job.setFileSizeBytes(512L);
        job.setStatus(ImportStatus.QUEUED);
        job.setDryRun(false);
        job.setTotalRecords(totalRecords);
        job.setProcessedRecords(0L);
        job.setCreatedRecords(0L);
        job.setFailedRecords(0L);
        job.setAttemptCount(0);
        return jobRepository.save(job);
    }

    @Test
    void shouldAllowOnlyOneConcurrentWorkerToClaimAndRejectStaleWorkerAfterLeaseExpiry() throws Exception {
        ImportJob job = createQueuedJob(2L);

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);

        Optional<ImportJobClaim> claim1;
        Optional<ImportJobClaim> claim2;
        try {
            Future<Optional<ImportJobClaim>> f1 = pool.submit(() -> {
                ready.countDown();
                assertThat(start.await(5, TimeUnit.SECONDS)).isTrue();
                return importJobService.claimJob(job.getId(), "worker-1");
            });
            Future<Optional<ImportJobClaim>> f2 = pool.submit(() -> {
                ready.countDown();
                assertThat(start.await(5, TimeUnit.SECONDS)).isTrue();
                return importJobService.claimJob(job.getId(), "worker-2");
            });

            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();

            claim1 = f1.get(15, TimeUnit.SECONDS);
            claim2 = f2.get(15, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }

        // Exactly one worker wins the pessimistic row lock.
        assertThat(claim1.isPresent() ^ claim2.isPresent()).isTrue();
        ImportJobClaim winner = claim1.orElseGet(claim2::orElseThrow);
        String loserWorker = winner.workerId().equals("worker-1") ? "worker-2" : "worker-1";

        // Loser cannot renew or write batches.
        assertThat(importJobLeaseService.renewLease(job.getId(), loserWorker, "wrong-token")).isFalse();
        assertThrows(IllegalStateException.class, () ->
                batchProcessor.processBatch(job.getId(), loserWorker, "wrong-token", List.of(
                        new ImportBatchRow(1L, "STALE-1", "Stale", "stale@example.com", "9190000001", "US", List.of())
                )));
        assertThat(customerRepository.existsByTenantIdAndExternalRef(tenant.getId(), "STALE-1")).isFalse();

        // Simulate lease expiration while winner was stalled; recovery resets to QUEUED.
        ImportJob active = jobRepository.findById(job.getId()).orElseThrow();
        active.setLeaseUntil(LocalDateTime.now().minusSeconds(10));
        active.setNextAttemptAt(null);
        jobRepository.save(active);

        int recovered = importJobRecoveryService.recoverExpiredJobs();
        assertThat(recovered).isGreaterThanOrEqualTo(1);

        ImportJob requeued = jobRepository.findById(job.getId()).orElseThrow();
        requeued.setNextAttemptAt(LocalDateTime.now().minusSeconds(1));
        jobRepository.save(requeued);

        // New worker claims with a new leaseToken; original winner is now stale and rejected.
        Optional<ImportJobClaim> newClaim = importJobService.claimJob(job.getId(), loserWorker);
        assertThat(newClaim).isPresent();
        assertThat(newClaim.get().leaseToken()).isNotEqualTo(winner.leaseToken());

        assertThat(importJobLeaseService.renewLease(job.getId(), winner.workerId(), winner.leaseToken())).isFalse();
        assertThrows(IllegalStateException.class, () ->
                batchProcessor.processBatch(job.getId(), winner.workerId(), winner.leaseToken(), List.of(
                        new ImportBatchRow(1L, "STALE-2", "Stale2", "stale2@example.com", "9190000002", "US", List.of())
                )));
        assertThat(customerRepository.existsByTenantIdAndExternalRef(tenant.getId(), "STALE-2")).isFalse();
    }

    @Test
    void shouldResumeLiveImportFromCheckpointAfterCrashWithoutDuplicatingCommittedBatches() throws Exception {
        ImportJob job = createQueuedJob(3L);
        ImportJobClaim firstClaim = importJobService.claimJob(job.getId(), "worker-crash").orElseThrow();

        // Batch 1 (records 1..2) commits before simulated crash.
        batchProcessor.processBatch(job.getId(), firstClaim.workerId(), firstClaim.leaseToken(), List.of(
                new ImportBatchRow(1L, "LIVE-1", "Alice", "alice@example.com", "9190000001", "US", List.of()),
                new ImportBatchRow(2L, "LIVE-2", "Bob", "bob@example.com", "9190000002", "IN", List.of())
        ));

        // Simulate worker crash + lease expiry + recovery.
        ImportJob crashed = jobRepository.findById(job.getId()).orElseThrow();
        crashed.setLeaseUntil(LocalDateTime.now().minusSeconds(10));
        jobRepository.save(crashed);

        importJobRecoveryService.recoverExpiredJobs();
        ImportJob requeued = jobRepository.findById(job.getId()).orElseThrow();
        requeued.setNextAttemptAt(LocalDateTime.now().minusSeconds(1));
        jobRepository.save(requeued);

        ImportJobClaim secondClaim = importJobService.claimJob(job.getId(), "worker-resume").orElseThrow();
        String csv = """
                Customer ID,Name,Email,Phone,Country
                LIVE-1,Alice,alice@example.com,9190000001,US
                LIVE-2,Bob,bob@example.com,9190000002,IN
                LIVE-3,Charlie,charlie@example.com,9190000003,GB
                """;

        csvBatchImportService.process(
                new ByteArrayInputStream(csv.getBytes(StandardCharsets.UTF_8)),
                secondClaim.mappingSnapshot(),
                secondClaim.jobId(),
                secondClaim.workerId(),
                secondClaim.leaseToken()
        );

        ImportJob completed = jobRepository.findById(job.getId()).orElseThrow();
        assertThat(completed.getProcessedRecords()).isEqualTo(3L);
        assertThat(completed.getCreatedRecords()).isEqualTo(3L);
        assertThat(completed.getFailedRecords()).isEqualTo(0L);
        assertThat(checkpointRepository.findByJobId(job.getId()))
                .get()
                .extracting(ImportCheckpoint::getLastCommittedRecordNumber)
                .isEqualTo(3L);
        assertThat(customerRepository.existsByTenantIdAndExternalRef(tenant.getId(), "LIVE-3")).isTrue();
    }

    @Test
    void shouldTransitionExpiredCancelRequestedJobToCancelledOnRecoveryAndPreventReclaim() {
        ImportJob job = createQueuedJob(10L);
        ImportJobClaim claim = importJobService.claimJob(job.getId(), "worker-1").orElseThrow();

        ImportJob processing = jobRepository.findById(job.getId()).orElseThrow();
        processing.setCancelRequested(true);
        processing.setCancelledBy(user.getId());
        processing.setCancellationReason("User cancelled during stall");
        processing.setLeaseUntil(LocalDateTime.now().minusSeconds(10));
        jobRepository.save(processing);

        int recovered = importJobRecoveryService.recoverExpiredJobs();
        assertThat(recovered).isGreaterThanOrEqualTo(1);

        ImportJob cancelled = jobRepository.findById(job.getId()).orElseThrow();
        assertThat(cancelled.getStatus()).isEqualTo(ImportStatus.CANCELLED);
        assertThat(cancelled.getWorkerId()).isNull();
        assertThat(cancelled.getLeaseToken()).isNull();

        // Cancelled job must never be re-claimed by another worker.
        assertThat(importJobService.claimJob(job.getId(), "worker-2")).isEmpty();
        assertThat(importJobLeaseService.renewLease(job.getId(), claim.workerId(), claim.leaseToken())).isFalse();
    }

    @Test
    void shouldHandleConcurrentIdempotencyRaceAndDifferentPayloadConflictInMySql() throws Exception {
        byte[] csvBytes = "Customer ID,Name,Email,Phone,Country\nIDEM-1,Alice,alice@example.com,9190000001,US\n"
                .getBytes(StandardCharsets.UTF_8);
        AtomicInteger uploadCounter = new AtomicInteger(0);
        when(fileStorageService.upload(any(InputStream.class), anyString(), any(), anyLong()))
                .thenAnswer(inv -> new StoredFile(
                        "idem-key-" + uploadCounter.incrementAndGet() + ".csv",
                        "customers.csv",
                        csvBytes.length,
                        "sha256-same"
                ));

        String idemKey = "race-key-" + UUID.randomUUID();
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);

        CreateImportResponse r1;
        CreateImportResponse r2;
        try {
            Future<CreateImportResponse> f1 = pool.submit(() -> {
                ready.countDown();
                assertThat(start.await(5, TimeUnit.SECONDS)).isTrue();
                return importService.createImport(
                        tenant.getId(),
                        user.getId(),
                        new MockMultipartFile("file", "customers.csv", "text/csv", csvBytes),
                        mapping.getId(),
                        false,
                        idemKey
                );
            });
            Future<CreateImportResponse> f2 = pool.submit(() -> {
                ready.countDown();
                assertThat(start.await(5, TimeUnit.SECONDS)).isTrue();
                return importService.createImport(
                        tenant.getId(),
                        user.getId(),
                        new MockMultipartFile("file", "customers.csv", "text/csv", csvBytes),
                        mapping.getId(),
                        false,
                        idemKey
                );
            });
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();

            r1 = f1.get(15, TimeUnit.SECONDS);
            r2 = f2.get(15, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }

        assertThat(r1.jobId()).isEqualTo(r2.jobId());
        if (uploadCounter.get() == 2) {
            // Both uploaded before DB insert: the loser's orphaned file must be deleted.
            verify(fileStorageService, atLeastOnce()).delete(anyString());
        }

        // Reusing the same idempotency key with a different payload must return 409 CONFLICT.
        byte[] differentBytes = "Customer ID,Name,Email,Phone,Country\nIDEM-2,Bob,bob@example.com,9190000002,US\n"
                .getBytes(StandardCharsets.UTF_8);
        ResponseStatusException conflict = assertThrows(ResponseStatusException.class, () ->
                importService.createImport(
                        tenant.getId(),
                        user.getId(),
                        new MockMultipartFile("file", "other.csv", "text/csv", differentBytes),
                        mapping.getId(),
                        false,
                        idemKey
                ));
        assertThat(conflict.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void shouldUseOriginalMappingSnapshotEvenAfterMappingIsModifiedOrSoftDeleted() throws Exception {
        byte[] csvBytes = "Customer ID,Name,Email,Phone,Country\nSNAP-1,Alice,alice@example.com,9190000001,US\n"
                .getBytes(StandardCharsets.UTF_8);
        when(fileStorageService.upload(any(InputStream.class), anyString(), any(), anyLong()))
                .thenReturn(new StoredFile("snap-1.csv", "customers.csv", csvBytes.length, "sha256-snap"));

        CreateImportResponse created = importService.createImport(
                tenant.getId(),
                user.getId(),
                new MockMultipartFile("file", "customers.csv", "text/csv", csvBytes),
                mapping.getId(),
                false,
                "snap-key-" + UUID.randomUUID()
        );

        // Modify and soft-delete the mapping after job submission.
        mapping.setMappingRules("{\"external_ref\":\"DifferentCol\",\"full_name\":\"OtherCol\",\"email\":\"OtherEmail\"}");
        mapping.setDeleted(true);
        mappingRepository.save(mapping);

        ImportJobClaim claim = importJobService.claimJob(created.jobId(), "worker-snap").orElseThrow();
        csvBatchImportService.process(
                new ByteArrayInputStream(csvBytes),
                claim.mappingSnapshot(),
                claim.jobId(),
                claim.workerId(),
                claim.leaseToken()
        );

        ImportJob processed = jobRepository.findById(created.jobId()).orElseThrow();
        assertThat(processed.getCreatedRecords()).isEqualTo(1L);
        assertThat(processed.getFailedRecords()).isEqualTo(0L);
        assertThat(customerRepository.existsByTenantIdAndExternalRef(tenant.getId(), "SNAP-1")).isTrue();
    }
}

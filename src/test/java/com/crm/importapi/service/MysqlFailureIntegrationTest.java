package com.crm.importapi.service;

import com.crm.importapi.csv.CsvBatchImportService;
import com.crm.importapi.dto.ImportBatchRow;
import com.crm.importapi.dto.ImportJobClaim;
import com.crm.importapi.entity.AppUser;
import com.crm.importapi.entity.ColumnMapping;
import com.crm.importapi.entity.ImportCheckpoint;
import com.crm.importapi.entity.ImportJob;
import com.crm.importapi.entity.Tenant;
import com.crm.importapi.enums.ImportFailureType;
import com.crm.importapi.enums.ImportStatus;
import com.crm.importapi.messaging.MessagePublisher;
import com.crm.importapi.repository.AppUserRepository;
import com.crm.importapi.repository.ColumnMappingRepository;
import com.crm.importapi.repository.CustomerRepository;
import com.crm.importapi.repository.ImportCheckpointRepository;
import com.crm.importapi.repository.ImportJobRepository;
import com.crm.importapi.repository.TenantRepository;
import com.crm.importapi.storage.FileStorageService;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataAccessException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLTransientConnectionException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;

@SpringBootTest(properties = {
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.flyway.enabled=true",
        "app.scheduler.queued-jobs.enabled=false"
})
@ActiveProfiles("test")
class MysqlFailureIntegrationTest {

    @MockitoBean
    private FileStorageService fileStorageService;

    @MockitoBean
    private MessagePublisher messagePublisher;

    @Autowired
    private ImportJobRepository jobRepository;

    @Autowired
    private TenantRepository tenantRepository;

    @Autowired
    private AppUserRepository appUserRepository;

    @Autowired
    private ColumnMappingRepository mappingRepository;

    @Autowired
    private CustomerRepository customerRepository;

    @Autowired
    private ImportCheckpointRepository checkpointRepository;

    @Autowired
    private ImportBatchProcessor batchProcessor;

    @Autowired
    private ImportJobService importJobService;

    @Autowired
    private ImportJobFailureService failureService;

    @Autowired
    private CsvBatchImportService csvBatchImportService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private Environment environment;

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
        tenant.setName("MySQL Fail Tenant " + suffix);
        tenant = tenantRepository.save(tenant);

        user = new AppUser();
        user.setTenant(tenant);
        user.setName("Fail User");
        user.setEmail("mysql-fail-" + suffix + "@example.com");
        user.setRole("USER");
        user = appUserRepository.save(user);

        mapping = new ColumnMapping();
        mapping.setTenant(tenant);
        mapping.setCreatedBy(user);
        mapping.setName("Fail Map " + suffix);
        mapping.setVersion(1);
        mapping.setMappingRules(MAPPING_JSON);
        mapping.setMappingFamilyId(UUID.randomUUID().toString());
        mapping.setDeleted(false);
        mapping = mappingRepository.save(mapping);
    }

    private ImportJob createJob(ImportStatus status, long totalRecords) {
        ImportJob job = new ImportJob();
        job.setTenant(tenant);
        job.setCreatedBy(user);
        job.setMapping(mapping);
        job.setMappingSnapshot(MAPPING_JSON);
        job.setOriginalFileName("mysql-fail.csv");
        job.setStorageKey("mysql-fail/" + UUID.randomUUID() + ".csv");
        job.setFileSizeBytes(256L);
        job.setStatus(status);
        job.setDryRun(false);
        job.setTotalRecords(totalRecords);
        job.setProcessedRecords(0L);
        job.setCreatedRecords(0L);
        job.setFailedRecords(0L);
        job.setAttemptCount(0);
        return jobRepository.save(job);
    }

    @Test
    void shouldDetectRealMysqlDeadlockAndRecoverSafelyOnRetry() throws Exception {
        ImportJob job1 = createJob(ImportStatus.PROCESSING, 1L);
        ImportJob job2 = createJob(ImportStatus.PROCESSING, 1L);

        job1.setWorkerId("w-dl-1");
        job1.setLeaseToken("t-dl-1");
        job1.setLeaseUntil(LocalDateTime.now().plusMinutes(5));
        job1.setAttemptCount(1);
        job1 = jobRepository.save(job1);

        job2.setWorkerId("w-dl-2");
        job2.setLeaseToken("t-dl-2");
        job2.setLeaseUntil(LocalDateTime.now().plusMinutes(5));
        job2.setAttemptCount(1);
        job2 = jobRepository.save(job2);

        TransactionTemplate txTemplate = new TransactionTemplate(transactionManager);
        CountDownLatch bothLockedFirstRow = new CountDownLatch(2);
        AtomicReference<Throwable> deadlockError = new AtomicReference<>();

        Long id1 = job1.getId();
        Long id2 = job2.getId();

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<?> f1 = pool.submit(() -> {
                try {
                    txTemplate.executeWithoutResult(status -> {
                        jobRepository.findByIdForUpdate(id1);
                        bothLockedFirstRow.countDown();
                        try {
                            assertThat(bothLockedFirstRow.await(10, TimeUnit.SECONDS)).isTrue();
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                        }
                        jobRepository.findByIdForUpdate(id2);
                    });
                } catch (Throwable t) {
                    deadlockError.compareAndSet(null, t);
                }
            });

            Future<?> f2 = pool.submit(() -> {
                try {
                    txTemplate.executeWithoutResult(status -> {
                        jobRepository.findByIdForUpdate(id2);
                        bothLockedFirstRow.countDown();
                        try {
                            assertThat(bothLockedFirstRow.await(10, TimeUnit.SECONDS)).isTrue();
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                        }
                        jobRepository.findByIdForUpdate(id1);
                    });
                } catch (Throwable t) {
                    deadlockError.compareAndSet(null, t);
                }
            });

            f1.get(30, TimeUnit.SECONDS);
            f2.get(30, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }

        Throwable detected = deadlockError.get();
        assertThat(detected)
                .isNotNull()
                .isInstanceOf(DataAccessException.class);
        assertThat(detected).isInstanceOf(CannotAcquireLockException.class);

        // Victim job handles deadlock as RETRYABLE and requeues safely.
        failureService.handleFailure(
                id2,
                "w-dl-2",
                "t-dl-2",
                (Exception) detected,
                ImportFailureType.RETRYABLE
        );

        ImportJob requeued = jobRepository.findById(id2).orElseThrow();
        assertThat(requeued.getStatus()).isEqualTo(ImportStatus.QUEUED);
        assertThat(requeued.getFailureReason()).isEqualTo("Database error occurred while processing import.");

        requeued.setNextAttemptAt(LocalDateTime.now().minusSeconds(1));
        jobRepository.save(requeued);

        ImportJobClaim retryClaim = importJobService.claimJob(id2, "w-dl-retry").orElseThrow();
        batchProcessor.processBatch(id2, retryClaim.workerId(), retryClaim.leaseToken(), List.of(
                new ImportBatchRow(1L, "DL-REC-1", "Deadlock Recovered", "dl@example.com", "9190000001", "US", List.of())
        ));

        ImportJob completed = jobRepository.findById(id2).orElseThrow();
        assertThat(completed.getCreatedRecords()).isEqualTo(1L);
        assertThat(customerRepository.existsByTenantIdAndExternalRef(tenant.getId(), "DL-REC-1")).isTrue();
    }

    @Test
    void shouldHandleHikariPoolExhaustionTimeoutAndRecoverWhenConnectionsFree() throws Exception {
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl(environment.getRequiredProperty("spring.datasource.url"));
        config.setUsername(environment.getRequiredProperty("spring.datasource.username"));
        config.setPassword(environment.getProperty("spring.datasource.password", ""));
        config.setMaximumPoolSize(2);
        config.setMinimumIdle(2);
        config.setConnectionTimeout(1000L);

        try (HikariDataSource boundedPool = new HikariDataSource(config)) {
            CountDownLatch holdConnections = new CountDownLatch(2);
            CountDownLatch releaseConnections = new CountDownLatch(1);
            ExecutorService pool = Executors.newFixedThreadPool(2);

            try {
                Future<?> h1 = pool.submit(() -> {
                    try (Connection c = boundedPool.getConnection()) {
                        c.setAutoCommit(false);
                        holdConnections.countDown();
                        releaseConnections.await(15, TimeUnit.SECONDS);
                        c.commit();
                    }
                    return null;
                });
                Future<?> h2 = pool.submit(() -> {
                    try (Connection c = boundedPool.getConnection()) {
                        c.setAutoCommit(false);
                        holdConnections.countDown();
                        releaseConnections.await(15, TimeUnit.SECONDS);
                        c.commit();
                    }
                    return null;
                });

                assertThat(holdConnections.await(10, TimeUnit.SECONDS)).isTrue();
                assertThat(boundedPool.getHikariPoolMXBean().getActiveConnections()).isEqualTo(2);

                // 3rd borrower must fail cleanly with SQLTransientConnectionException after 1s timeout.
                assertThrows(SQLTransientConnectionException.class, boundedPool::getConnection);

                releaseConnections.countDown();
                h1.get(15, TimeUnit.SECONDS);
                h2.get(15, TimeUnit.SECONDS);
            } finally {
                pool.shutdownNow();
            }

            // Once connections return, pool recovers immediately.
            try (Connection recovered = boundedPool.getConnection()) {
                assertThat(recovered.isValid(2)).isTrue();
            }
        }
    }

    @Test
    void shouldRollbackFailedBatchAndPreservePreviousCommittedBatchAndCheckpointOnRetry() {
        ImportJob job = createJob(ImportStatus.QUEUED, 4L);
        ImportJobClaim claim = importJobService.claimJob(job.getId(), "w-mid-fail").orElseThrow();

        // Batch 1 commits cleanly.
        batchProcessor.processBatch(job.getId(), claim.workerId(), claim.leaseToken(), List.of(
                new ImportBatchRow(1L, "MID-1", "One", "one@example.com", "9190000001", "US", List.of()),
                new ImportBatchRow(2L, "MID-2", "Two", "two@example.com", "9190000002", "US", List.of())
        ));

        // Batch 2 fails on NOT NULL email before checkpoint update.
        assertThrows(RuntimeException.class, () ->
                batchProcessor.processBatch(job.getId(), claim.workerId(), claim.leaseToken(), List.of(
                        new ImportBatchRow(3L, "MID-3", "Three", "three@example.com", "9190000003", "US", List.of()),
                        new ImportBatchRow(4L, "MID-4", "Four", null, "9190000004", "US", List.of())
                )));

        // Batch 1 preserved; Batch 2 rolled back; checkpoint still at 2.
        assertThat(customerRepository.existsByTenantIdAndExternalRef(tenant.getId(), "MID-1")).isTrue();
        assertThat(customerRepository.existsByTenantIdAndExternalRef(tenant.getId(), "MID-3")).isFalse();
        assertThat(checkpointRepository.findByJobId(job.getId()))
                .get()
                .extracting(ImportCheckpoint::getLastCommittedRecordNumber)
                .isEqualTo(2L);

        // Retry Batch 2 with corrected data -> succeeds with checkpoint 4.
        batchProcessor.processBatch(job.getId(), claim.workerId(), claim.leaseToken(), List.of(
                new ImportBatchRow(3L, "MID-3", "Three", "three@example.com", "9190000003", "US", List.of()),
                new ImportBatchRow(4L, "MID-4", "Four", "four@example.com", "9190000004", "US", List.of())
        ));

        ImportJob updated = jobRepository.findById(job.getId()).orElseThrow();
        assertThat(updated.getProcessedRecords()).isEqualTo(4L);
        assertThat(updated.getCreatedRecords()).isEqualTo(4L);
        assertThat(checkpointRepository.findByJobId(job.getId()))
                .get()
                .extracting(ImportCheckpoint::getLastCommittedRecordNumber)
                .isEqualTo(4L);
    }

    @Test
    void shouldEnforceBoundedWorkerConcurrencyAndKeepExcessJobsQueued() throws Exception {
        ImportJob job1 = createJob(ImportStatus.QUEUED, 1L);
        ImportJob job2 = createJob(ImportStatus.QUEUED, 1L);

        ImportJobWorkerService boundedWorker = new ImportJobWorkerService(
                importJobService,
                jobRepository,
                failureService,
                fileStorageService,
                csvBatchImportService
        );
        boundedWorker.configureConcurrency(1);

        CountDownLatch job1InsideDownload = new CountDownLatch(1);
        CountDownLatch releaseJob1 = new CountDownLatch(1);

        String csv1 = "Customer ID,Name,Email,Phone,Country\nLIM-1,One,one@example.com,9190000001,US\n";
        String csv2 = "Customer ID,Name,Email,Phone,Country\nLIM-2,Two,two@example.com,9190000002,US\n";

        when(fileStorageService.download(job1.getStorageKey())).thenAnswer(inv -> {
            job1InsideDownload.countDown();
            assertThat(releaseJob1.await(15, TimeUnit.SECONDS)).isTrue();
            return new ByteArrayInputStream(csv1.getBytes(StandardCharsets.UTF_8));
        });
        when(fileStorageService.download(job2.getStorageKey()))
                .thenReturn(new ByteArrayInputStream(csv2.getBytes(StandardCharsets.UTF_8)));

        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            Future<?> f1 = pool.submit(() -> boundedWorker.processJob(job1.getId()));
            assertThat(job1InsideDownload.await(10, TimeUnit.SECONDS)).isTrue();
            assertThat(boundedWorker.getActiveWorkerCount()).isEqualTo(1);

            // Second concurrent job is rejected before claiming, staying QUEUED with 0 attempts.
            assertThrows(WorkerCapacityExhaustedException.class, () -> boundedWorker.processJob(job2.getId()));
            ImportJob stillQueued = jobRepository.findById(job2.getId()).orElseThrow();
            assertThat(stillQueued.getStatus()).isEqualTo(ImportStatus.QUEUED);
            assertThat(stillQueued.getAttemptCount()).isEqualTo(0);

            releaseJob1.countDown();
            f1.get(15, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }

        // Once capacity frees up, job2 completes cleanly.
        assertThat(boundedWorker.getActiveWorkerCount()).isEqualTo(0);
        boundedWorker.processJob(job2.getId());

        assertThat(jobRepository.findById(job1.getId()).orElseThrow().getStatus()).isEqualTo(ImportStatus.COMPLETED);
        assertThat(jobRepository.findById(job2.getId()).orElseThrow().getStatus()).isEqualTo(ImportStatus.COMPLETED);
    }
}

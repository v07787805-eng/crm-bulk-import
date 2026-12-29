
package com.crm.importapi.service;

import com.crm.importapi.csv.CsvBatchImportService;
import com.crm.importapi.dto.ImportBatchRow;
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
import com.crm.importapi.repository.ImportErrorRepository;
import com.crm.importapi.repository.ImportJobRepository;
import com.crm.importapi.repository.ImportRowRepository;
import com.crm.importapi.repository.TenantRepository;
import com.crm.importapi.storage.FileStorageService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

@SpringBootTest(properties = {
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.flyway.enabled=true"
})
@ActiveProfiles("test")
class ImportBatchProcessorIntegrationTest {

    @MockitoBean
    private FileStorageService fileStorageService;

    @MockitoBean
    private MessagePublisher messagePublisher;

    @Autowired
    private ImportBatchProcessor batchProcessor;

    @Autowired
    private CsvBatchImportService csvBatchImportService;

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

    @MockitoSpyBean
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ImportRowRepository rowRepository;

    @Autowired
    private ImportErrorRepository errorRepository;

    @Autowired
    private ImportCheckpointRepository checkpointRepository;

    private Tenant tenantA;
    private Tenant tenantB;
    private AppUser userA;
    private AppUser userB;
    private ColumnMapping mappingA;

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
        String suffix = UUID.randomUUID().toString().substring(0, 8);

        tenantA = new Tenant();
        tenantA.setName("Perf Tenant A " + suffix);
        tenantA = tenantRepository.save(tenantA);

        tenantB = new Tenant();
        tenantB.setName("Perf Tenant B " + suffix);
        tenantB = tenantRepository.save(tenantB);

        userA = new AppUser();
        userA.setTenant(tenantA);
        userA.setName("User A");
        userA.setEmail("a-" + suffix + "@example.com");
        userA.setRole("USER");
        userA = appUserRepository.save(userA);

        userB = new AppUser();
        userB.setTenant(tenantB);
        userB.setName("User B");
        userB.setEmail("b-" + suffix + "@example.com");
        userB.setRole("USER");
        userB = appUserRepository.save(userB);

        mappingA = new ColumnMapping();
        mappingA.setTenant(tenantA);
        mappingA.setCreatedBy(userA);
        mappingA.setName("Map A " + suffix);
        mappingA.setVersion(1);
        mappingA.setMappingRules(MAPPING_JSON);
        mappingA.setMappingFamilyId(UUID.randomUUID().toString());
        mappingA.setDeleted(false);
        mappingA = mappingRepository.save(mappingA);
    }

    private ImportJob createProcessingJob(
            Tenant tenant,
            AppUser user,
            ColumnMapping mapping,
            boolean dryRun,
            long totalRecords,
            String workerId,
            String leaseToken
    ) {
        ImportJob job = new ImportJob();
        job.setTenant(tenant);
        job.setCreatedBy(user);
        job.setMapping(mapping);
        job.setMappingSnapshot(MAPPING_JSON);
        job.setOriginalFileName("test.csv");
        job.setStorageKey("test/" + UUID.randomUUID() + ".csv");
        job.setFileSizeBytes(1024L);
        job.setStatus(ImportStatus.PROCESSING);
        job.setDryRun(dryRun);
        job.setTotalRecords(totalRecords);
        job.setProcessedRecords(0L);
        job.setCreatedRecords(0L);
        job.setFailedRecords(0L);
        job.setWorkerId(workerId);
        job.setLeaseToken(leaseToken);
        job.setLeaseUntil(LocalDateTime.now().plusMinutes(10));
        job.setAttemptCount(1);

        return jobRepository.save(job);
    }

    @Test
    void shouldPersistLiveImportAndEnforceCrossBatchAndTenantIsolation() {
        String worker = "w-live";
        String token = "t-live";

        ImportJob jobA = createProcessingJob(
                tenantA, userA, mappingA, false, 3L, worker, token
        );

        batchProcessor.processBatch(jobA.getId(), worker, token, List.of(
                new ImportBatchRow(
                        1L, "REF-1", "Alice", "alice@example.com",
                        "9190000001", "US", List.of()
                ),
                new ImportBatchRow(
                        2L, "REF-2", "Bob", "bob@example.com",
                        "9190000002", "IN", List.of()
                )
        ));

        batchProcessor.processBatch(jobA.getId(), worker, token, List.of(
                new ImportBatchRow(
                        3L, "REF-1", "Alice Dup", "alice2@example.com",
                        "9190000003", "US", List.of()
                )
        ));

        ImportJob updatedA = jobRepository.findById(jobA.getId()).orElseThrow();

        assertThat(updatedA.getTotalRecords()).isEqualTo(3L);
        assertThat(updatedA.getProcessedRecords()).isEqualTo(3L);
        assertThat(updatedA.getCreatedRecords()).isEqualTo(2L);
        assertThat(updatedA.getFailedRecords()).isEqualTo(1L);

        assertThat(rowRepository.findAllByJobId(jobA.getId())).hasSize(3);

        assertThat(
                errorRepository.findAllByJobId(
                        jobA.getId(), PageRequest.of(0, 10)
                ).getTotalElements()
        ).isEqualTo(1L);

        // Tenant B can insert the same external reference independently.
        ImportJob jobB = createProcessingJob(
                tenantB, userB, null, false, 1L, worker, token
        );

        batchProcessor.processBatch(jobB.getId(), worker, token, List.of(
                new ImportBatchRow(
                        1L, "REF-1", "Tenant B Alice", "b@example.com",
                        "9190000009", "AU", List.of()
                )
        ));

        ImportJob updatedB = jobRepository.findById(jobB.getId()).orElseThrow();

        assertThat(updatedB.getCreatedRecords()).isEqualTo(1L);
        assertThat(updatedB.getFailedRecords()).isEqualTo(0L);

        assertThat(
                customerRepository.existsByTenantIdAndExternalRef(
                        tenantB.getId(), "REF-1"
                )
        ).isTrue();
    }

    @Test
    void shouldSkipCustomersAndImportRowsOnDryRunAndRecoverDuplicatesFromCheckpoint()
            throws Exception {

        String worker = "w-dry";
        String token = "t-dry";

        ImportJob job = createProcessingJob(
                tenantA, userA, mappingA, true, 3L, worker, token
        );

        // Simulate the first record being committed before a crash.
        ImportCheckpoint cp = new ImportCheckpoint();
        cp.setJob(job);
        cp.setLastCommittedRecordNumber(1L);
        checkpointRepository.save(cp);

        job.setProcessedRecords(1L);
        job = jobRepository.save(job);

        String csv = """
                Customer ID,Name,Email,Phone,Country
                DRY-1,Alice,alice@example.com,9190000001,US
                DRY-2,Bob,bob@example.com,9190000002,IN
                DRY-1,Alice Dup,alice2@example.com,9190000003,US
                """;

        csvBatchImportService.process(
                new ByteArrayInputStream(
                        csv.getBytes(StandardCharsets.UTF_8)
                ),
                MAPPING_JSON,
                job.getId(),
                worker,
                token
        );

        ImportJob updated = jobRepository.findById(job.getId()).orElseThrow();

        assertThat(updated.getTotalRecords()).isEqualTo(3L);
        assertThat(updated.getProcessedRecords()).isEqualTo(3L);
        assertThat(updated.getCreatedRecords()).isEqualTo(0L);
        assertThat(updated.getFailedRecords()).isEqualTo(1L);

        // Dry-run must not write customers or import rows.
        assertThat(
                customerRepository.existsByTenantIdAndExternalRef(
                        tenantA.getId(), "DRY-2"
                )
        ).isFalse();

        assertThat(rowRepository.findAllByJobId(job.getId())).isEmpty();

        assertThat(
                errorRepository.findAllByJobId(
                        job.getId(), PageRequest.of(0, 10)
                ).getTotalElements()
        ).isEqualTo(1L);
    }

    @Test
    void shouldRollbackBatchTransactionWhenDatabaseConstraintFails() {
        String worker = "w-rb";
        String token = "t-rb";

        ImportJob job = createProcessingJob(
                tenantA, userA, mappingA, false, 2L, worker, token
        );

        // Null email violates the database NOT NULL constraint.
        assertThrows(
                RuntimeException.class,
                () -> batchProcessor.processBatch(
                        job.getId(), worker, token, List.of(
                                new ImportBatchRow(
                                        1L, "RB-1", "Alice",
                                        "alice@example.com", "9190000001",
                                        "US", List.of()
                                ),
                                new ImportBatchRow(
                                        2L, "RB-2", "Bob",
                                        null, "9190000002",
                                        "IN", List.of()
                                )
                        )
                )
        );

        ImportJob unchanged = jobRepository.findById(job.getId()).orElseThrow();

        assertThat(unchanged.getProcessedRecords()).isEqualTo(0L);

        assertThat(
                customerRepository.existsByTenantIdAndExternalRef(
                        tenantA.getId(), "RB-1"
                )
        ).isFalse();

        assertThat(rowRepository.findAllByJobId(job.getId())).isEmpty();
        assertThat(checkpointRepository.findByJobId(job.getId())).isEmpty();
    }

    @Test
    void shouldRetainCommittedCustomersAndStopProcessingOnCancellation() {
        String worker = "w-cancel";
        String token = "t-cancel";
        ImportJob job = createProcessingJob(tenantA, userA, mappingA, false, 4L, worker, token);

        batchProcessor.processBatch(job.getId(), worker, token, List.of(
                new ImportBatchRow(1L, "CAN-1", "Alice", "alice@example.com", "9190000001", "US", List.of()),
                new ImportBatchRow(2L, "CAN-2", "Bob", "bob@example.com", "9190000002", "IN", List.of())
        ));

        ImportJob jobToCancel = jobRepository.findById(job.getId())
                .orElseThrow();

        jobToCancel.setCancelRequested(true);
        jobToCancel.setCancelledBy(userA.getId());
        jobToCancel.setCancellationReason("Stop after batch 1");

        jobRepository.save(jobToCancel);

        assertThat(jobRepository.isCancellationRequested(job.getId())).isTrue();

        int updated = jobRepository.cancelProcessingJob(
                job.getId(),
                worker,
                token,
                ImportStatus.PROCESSING,
                ImportStatus.CANCELLED,
                LocalDateTime.now()
        );
        assertThat(updated).isEqualTo(1);

        ImportJob cancelled = jobRepository.findById(job.getId()).orElseThrow();
        assertThat(cancelled.getStatus()).isEqualTo(ImportStatus.CANCELLED);
        assertThat(cancelled.getProcessedRecords()).isEqualTo(2L);
        assertThat(cancelled.getCreatedRecords()).isEqualTo(2L);
        assertThat(cancelled.getTotalRecords() - cancelled.getProcessedRecords()).isEqualTo(2L);
        assertThat(customerRepository.existsByTenantIdAndExternalRef(tenantA.getId(), "CAN-1")).isTrue();
        assertThat(customerRepository.existsByTenantIdAndExternalRef(tenantA.getId(), "CAN-2")).isTrue();
    }

    @Test
    void shouldHandleConcurrentDuplicateExternalRefAcrossJobsWithoutRollingBackValidRows() throws Exception {
        ImportJob job1 = createProcessingJob(tenantA, userA, mappingA, false, 1L, "w-conc-1", "t-conc-1");
        ImportJob job2 = createProcessingJob(tenantA, userA, mappingA, false, 3L, "w-conc-2", "t-conc-2");

        // Pre-create checkpoints so concurrent jobs lock distinct checkpoint rows rather than the gap
        ImportCheckpoint cp1 = new ImportCheckpoint();
        cp1.setJob(job1);
        cp1.setLastCommittedRecordNumber(0L);
        checkpointRepository.save(cp1);

        ImportCheckpoint cp2 = new ImportCheckpoint();
        cp2.setJob(job2);
        cp2.setLastCommittedRecordNumber(0L);
        checkpointRepository.save(cp2);

        CountDownLatch job2ReadyToInsert = new CountDownLatch(1);
        CountDownLatch job1Committed = new CountDownLatch(1);
        java.util.concurrent.atomic.AtomicBoolean job2HitDuplicateKey = new java.util.concurrent.atomic.AtomicBoolean(false);

        org.mockito.Mockito.doAnswer(inv -> {
            String sql = inv.getArgument(0);
            boolean isJob2CustomerInsert = Thread.currentThread().getName().startsWith("job2-thread")
                    && sql != null && sql.startsWith("INSERT INTO customer");
            if (isJob2CustomerInsert) {
                job2ReadyToInsert.countDown();
                assertThat(job1Committed.await(10, TimeUnit.SECONDS)).isTrue();
            }
            try {
                return inv.callRealMethod();
            } catch (Throwable t) {
                if (isJob2CustomerInsert && t instanceof org.springframework.dao.DataIntegrityViolationException) {
                    job2HitDuplicateKey.set(true);
                }
                throw t;
            }
        }).when(jdbcTemplate).batchUpdate(
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyCollection(),
                org.mockito.ArgumentMatchers.anyInt(),
                org.mockito.ArgumentMatchers.any()
        );

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<?> f2 = pool.submit(() -> {
                Thread.currentThread().setName("job2-thread");
                batchProcessor.processBatch(job2.getId(), "w-conc-2", "t-conc-2", List.of(
                        new ImportBatchRow(1L, "CONC-B1", "Beta", "beta@example.com", "9190000003", "US", List.of()),
                        new ImportBatchRow(2L, "CONC-DUP", "Second", "second@example.com", "9190000004", "US", List.of()),
                        new ImportBatchRow(3L, "CONC-B2", "Gamma", "gamma@example.com", "9190000005", "US", List.of())
                ));
                return null;
            });

            assertThat(job2ReadyToInsert.await(10, TimeUnit.SECONDS)).isTrue();

            Future<?> f1 = pool.submit(() -> {
                Thread.currentThread().setName("job1-thread");
                batchProcessor.processBatch(job1.getId(), "w-conc-1", "t-conc-1", List.of(
                        new ImportBatchRow(1L, "CONC-DUP", "First", "first@example.com", "9190000001", "US", List.of())
                ));
                return null;
            });
            f1.get(30, TimeUnit.SECONDS);
            job1Committed.countDown();
            f2.get(30, TimeUnit.SECONDS);
        } finally {
            org.mockito.Mockito.reset(jdbcTemplate);
            pool.shutdownNow();
        }

        assertThat(job2HitDuplicateKey.get()).isTrue();

        ImportJob reloaded1 = jobRepository.findById(job1.getId()).orElseThrow();
        ImportJob reloaded2 = jobRepository.findById(job2.getId()).orElseThrow();

        assertThat(reloaded1.getProcessedRecords()).isEqualTo(1L);
        assertThat(reloaded1.getCreatedRecords()).isEqualTo(1L);
        assertThat(reloaded1.getFailedRecords()).isEqualTo(0L);

        assertThat(reloaded2.getProcessedRecords()).isEqualTo(3L);
        assertThat(reloaded2.getCreatedRecords()).isEqualTo(2L);
        assertThat(reloaded2.getFailedRecords()).isEqualTo(1L);

        assertThat(customerRepository.existsByTenantIdAndExternalRef(tenantA.getId(), "CONC-DUP")).isTrue();
        assertThat(customerRepository.existsByTenantIdAndExternalRef(tenantA.getId(), "CONC-B1")).isTrue();
        assertThat(customerRepository.existsByTenantIdAndExternalRef(tenantA.getId(), "CONC-B2")).isTrue();

        assertThat(errorRepository.findAllByJobId(job1.getId(), PageRequest.of(0, 10)).getContent()).isEmpty();
        var job2Errors = errorRepository.findAllByJobId(job2.getId(), PageRequest.of(0, 10)).getContent();
        assertThat(job2Errors).hasSize(1);
        assertThat(job2Errors.get(0).getRecordNumber()).isEqualTo(2L);
        assertThat(job2Errors.get(0).getColumnName()).isEqualTo("external_ref");
        assertThat(job2Errors.get(0).getRejectedValue()).isEqualTo("CONC-DUP");
        assertThat(job2Errors.get(0).getErrorMessage()).isEqualTo("External reference already exists");

        // Tenant isolation: tenantB can still import CONC-DUP
        ImportJob jobTenantB = createProcessingJob(tenantB, userB, mappingRepository.findAllByTenantId(tenantB.getId()).stream().findFirst().orElseGet(() -> {
            ColumnMapping m = new ColumnMapping();
            m.setTenant(tenantB);
            m.setCreatedBy(userB);
            m.setName("Tenant B Map");
            m.setMappingFamilyId(UUID.randomUUID().toString());
            m.setVersion(1);
            m.setMappingRules(MAPPING_JSON);
            m.setDeleted(false);
            return mappingRepository.save(m);
        }), false, 1L, "w-b", "t-b");
        batchProcessor.processBatch(jobTenantB.getId(), "w-b", "t-b", List.of(
                new ImportBatchRow(1L, "CONC-DUP", "TenantB", "tb@example.com", "9190000009", "US", List.of())
        ));
        assertThat(customerRepository.existsByTenantIdAndExternalRef(tenantB.getId(), "CONC-DUP")).isTrue();
    }
}

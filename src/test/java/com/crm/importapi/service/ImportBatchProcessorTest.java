package com.crm.importapi.service;

import com.crm.importapi.dto.ImportBatchRow;
import com.crm.importapi.dto.RowValidationError;
import com.crm.importapi.entity.ImportCheckpoint;
import com.crm.importapi.entity.ImportJob;
import com.crm.importapi.entity.Tenant;
import com.crm.importapi.enums.ImportStatus;
import com.crm.importapi.repository.CustomerRepository;
import com.crm.importapi.repository.ImportCheckpointRepository;
import com.crm.importapi.repository.ImportErrorRepository;
import com.crm.importapi.repository.ImportJobRepository;
import com.crm.importapi.repository.ImportRowRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ParameterizedPreparedStatementSetter;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ImportBatchProcessorTest {

    @Mock
    private ImportJobRepository jobRepository;

    @Mock
    private CustomerRepository customerRepository;

    @Mock
    private ImportErrorRepository errorRepository;

    @Mock
    private ImportRowRepository rowRepository;

    @Mock
    private ImportCheckpointRepository checkpointRepository;

    @Mock
    private JdbcTemplate jdbcTemplate;

    @Mock
    private ImportJob job;

    @Mock
    private Tenant tenant;

    @Mock
    private ImportCheckpoint checkpoint;

    @InjectMocks
    private ImportBatchProcessor processor;

    private final Long jobId = 1L;
    private final String workerId = "worker-1";
    private final String leaseToken = "lease-token";

    @BeforeEach
    void setUp() {
        when(jobRepository.findByIdForUpdate(jobId)).thenReturn(Optional.of(job));
        when(job.getStatus()).thenReturn(ImportStatus.PROCESSING);
        when(job.getWorkerId()).thenReturn(workerId);
        when(job.getLeaseToken()).thenReturn(leaseToken);
        when(job.getLeaseUntil()).thenReturn(LocalDateTime.now().plusMinutes(5));
        when(job.getTenant()).thenReturn(tenant);

        javax.sql.DataSource ds = org.mockito.Mockito.mock(javax.sql.DataSource.class);
        java.sql.Connection con = org.mockito.Mockito.mock(java.sql.Connection.class);
        java.sql.Savepoint sp = org.mockito.Mockito.mock(java.sql.Savepoint.class);
        try {
            when(ds.getConnection()).thenReturn(con);
            when(con.setSavepoint(anyString())).thenReturn(sp);
        } catch (java.sql.SQLException e) {
            throw new RuntimeException(e);
        }
        when(jdbcTemplate.getDataSource()).thenReturn(ds);
        when(tenant.getId()).thenReturn(10L);
        when(job.getDryRun()).thenReturn(false);
        when(job.getTotalRecords()).thenReturn(10L);
        when(job.getProcessedRecords()).thenReturn(0L);
        when(job.getCreatedRecords()).thenReturn(0L);
        when(job.getFailedRecords()).thenReturn(0L);

        when(checkpointRepository.findByJobIdForUpdate(jobId))
                .thenReturn(Optional.of(checkpoint));
        when(checkpoint.getLastCommittedRecordNumber()).thenReturn(0L);

        when(customerRepository.findExistingExternalRefsByTenantIdAndExternalRefIn(
                anyLong(), anyCollection()))
                .thenReturn(Set.of());
        when(rowRepository.findExistingExternalRefsByJobIdAndExternalRefIn(
                anyLong(), anyCollection()))
                .thenReturn(Set.of());
    }

    @Test
    void shouldRejectNullBatch() {
        assertThrows(
                IllegalArgumentException.class,
                () -> processor.processBatch(jobId, workerId, leaseToken, null)
        );
        verifyNoInteractions(jobRepository);
    }

    @Test
    void shouldRejectEmptyBatch() {
        assertThrows(
                IllegalArgumentException.class,
                () -> processor.processBatch(jobId, workerId, leaseToken, List.of())
        );
        verifyNoInteractions(jobRepository);
    }

    @Test
    void shouldRejectUnknownJob() {
        when(jobRepository.findByIdForUpdate(jobId)).thenReturn(Optional.empty());
        assertThrows(
                IllegalArgumentException.class,
                () -> processor.processBatch(
                        jobId, workerId, leaseToken, List.of(validRow(1L)))
        );
        verifyNoInteractions(customerRepository);
    }

    @Test
    void shouldRejectWorkerWithInvalidLease() {
        when(job.getLeaseToken()).thenReturn("different-token");
        assertThrows(
                IllegalStateException.class,
                () -> processor.processBatch(
                        jobId, workerId, leaseToken, List.of(validRow(1L)))
        );
        verifyNoInteractions(customerRepository);
        verifyNoInteractions(jdbcTemplate);
    }

    @Test
    void shouldRejectExpiredLease() {
        when(job.getLeaseUntil()).thenReturn(LocalDateTime.now().minusMinutes(1));
        assertThrows(
                IllegalStateException.class,
                () -> processor.processBatch(
                        jobId, workerId, leaseToken, List.of(validRow(1L)))
        );
        verifyNoInteractions(customerRepository);
    }

    @Test
    void shouldRejectInvalidRecordSequence() {
        when(checkpoint.getLastCommittedRecordNumber()).thenReturn(5L);
        assertThrows(
                IllegalArgumentException.class,
                () -> processor.processBatch(
                        jobId, workerId, leaseToken, List.of(validRow(5L)))
        );
        verifyNoInteractions(customerRepository);
        verify(checkpointRepository, never()).save(any());
    }

    @Test
    void shouldRejectNullRecordNumber() {
        ImportBatchRow row = validRow(null);
        assertThrows(
                IllegalArgumentException.class,
                () -> processor.processBatch(
                        jobId, workerId, leaseToken, List.of(row))
        );
        verifyNoInteractions(customerRepository);
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldSaveValidCustomerAndUpdateCountersViaBatchInAndJdbcBatch() {
        ImportBatchRow row = validRow(1L);

        processor.processBatch(jobId, workerId, leaseToken, List.of(row));

        verify(customerRepository, times(1))
                .findExistingExternalRefsByTenantIdAndExternalRefIn(10L, Set.of("EXT-001"));
        verify(rowRepository, times(1))
                .findExistingExternalRefsByJobIdAndExternalRefIn(jobId, Set.of("EXT-001"));

        verify(jdbcTemplate).batchUpdate(
                contains("INSERT INTO customer"),
                anyCollection(),
                eq(500),
                any(ParameterizedPreparedStatementSetter.class)
        );
        verify(jdbcTemplate).batchUpdate(
                contains("INSERT INTO import_row"),
                anyCollection(),
                eq(500),
                any(ParameterizedPreparedStatementSetter.class)
        );
        verify(jdbcTemplate, never()).batchUpdate(
                contains("INSERT INTO import_error"),
                anyCollection(),
                anyInt(),
                any(ParameterizedPreparedStatementSetter.class)
        );

        verify(checkpointRepository).save(checkpoint);
        verify(job, never()).setTotalRecords(anyLong());
        verify(job).setProcessedRecords(1L);
        verify(job).setCreatedRecords(1L);
        verify(job).setFailedRecords(0L);
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldSaveValidationErrorsForInvalidRow() {
        ImportBatchRow row = new ImportBatchRow(
                1L,
                "EXT-001",
                "John",
                "invalid-email",
                "9876543210",
                "IN",
                List.of(new RowValidationError(
                        "email", "invalid-email", "Invalid email address"))
        );

        processor.processBatch(jobId, workerId, leaseToken, List.of(row));

        verify(jdbcTemplate).batchUpdate(
                contains("INSERT INTO import_error"),
                anyCollection(),
                eq(500),
                any(ParameterizedPreparedStatementSetter.class)
        );
        verify(jdbcTemplate).batchUpdate(
                contains("INSERT INTO import_row"),
                anyCollection(),
                eq(500),
                any(ParameterizedPreparedStatementSetter.class)
        );
        verify(jdbcTemplate, never()).batchUpdate(
                contains("INSERT INTO customer"),
                anyCollection(),
                anyInt(),
                any(ParameterizedPreparedStatementSetter.class)
        );

        verify(job, never()).setTotalRecords(anyLong());
        verify(job).setProcessedRecords(1L);
        verify(job).setCreatedRecords(0L);
        verify(job).setFailedRecords(1L);
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldSkipCustomerAndImportRowInsertsDuringDryRun() {
        when(job.getDryRun()).thenReturn(true);
        Set<String> seenRefs = new HashSet<>();

        processor.processBatch(
                jobId, workerId, leaseToken,
                List.of(validRow(1L)), seenRefs);

        verifyNoInteractions(rowRepository);
        verify(jdbcTemplate, never()).batchUpdate(
                contains("INSERT INTO customer"),
                anyCollection(),
                anyInt(),
                any(ParameterizedPreparedStatementSetter.class)
        );
        verify(jdbcTemplate, never()).batchUpdate(
                contains("INSERT INTO import_row"),
                anyCollection(),
                anyInt(),
                any(ParameterizedPreparedStatementSetter.class)
        );
        verify(checkpointRepository).save(checkpoint);
        verify(job).setProcessedRecords(1L);
        verify(job).setCreatedRecords(0L);
        verify(job).setFailedRecords(0L);
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldDetectDuplicateExternalReferenceAcrossBatchesDuringDryRun() {
        when(job.getDryRun()).thenReturn(true);
        Set<String> seenRefs = new HashSet<>();
        seenRefs.add("EXT-001");

        processor.processBatch(
                jobId, workerId, leaseToken,
                List.of(validRow(2L)), seenRefs);

        verify(jdbcTemplate).batchUpdate(
                contains("INSERT INTO import_error"),
                anyCollection(),
                eq(500),
                any(ParameterizedPreparedStatementSetter.class)
        );
        verify(job).setFailedRecords(1L);
        verify(job).setCreatedRecords(0L);
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldDetectDuplicateExternalReferenceWithinBatch() {
        List<ImportBatchRow> rows = List.of(validRow(1L), validRow(2L));

        processor.processBatch(jobId, workerId, leaseToken, rows);

        verify(jdbcTemplate).batchUpdate(
                contains("INSERT INTO customer"),
                anyCollection(),
                eq(500),
                any(ParameterizedPreparedStatementSetter.class)
        );
        verify(jdbcTemplate).batchUpdate(
                contains("INSERT INTO import_error"),
                anyCollection(),
                eq(500),
                any(ParameterizedPreparedStatementSetter.class)
        );
        verify(job).setCreatedRecords(1L);
        verify(job).setFailedRecords(1L);
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldDetectDuplicateFromPreviousBatchUsingBatchInQuery() {
        when(rowRepository.findExistingExternalRefsByJobIdAndExternalRefIn(
                jobId, Set.of("EXT-001")))
                .thenReturn(Set.of("EXT-001"));

        processor.processBatch(jobId, workerId, leaseToken, List.of(validRow(1L)));

        verify(jdbcTemplate).batchUpdate(
                contains("INSERT INTO import_error"),
                anyCollection(),
                eq(500),
                any(ParameterizedPreparedStatementSetter.class)
        );
        verify(jdbcTemplate, never()).batchUpdate(
                contains("INSERT INTO customer"),
                anyCollection(),
                anyInt(),
                any(ParameterizedPreparedStatementSetter.class)
        );
        verify(job).setFailedRecords(1L);
        verify(job).setCreatedRecords(0L);
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldDetectCustomerAlreadyExistingInCrmUsingBatchInQuery() {
        when(customerRepository.findExistingExternalRefsByTenantIdAndExternalRefIn(
                10L, Set.of("EXT-001")))
                .thenReturn(Set.of("EXT-001"));

        processor.processBatch(jobId, workerId, leaseToken, List.of(validRow(1L)));

        verify(jdbcTemplate).batchUpdate(
                contains("INSERT INTO import_error"),
                anyCollection(),
                eq(500),
                any(ParameterizedPreparedStatementSetter.class)
        );
        verify(jdbcTemplate, never()).batchUpdate(
                contains("INSERT INTO customer"),
                anyCollection(),
                anyInt(),
                any(ParameterizedPreparedStatementSetter.class)
        );
        verify(job).setFailedRecords(1L);
    }

    @Test
    void shouldAdvanceCheckpointAfterSuccessfulBatch() {
        processor.processBatch(
                jobId, workerId, leaseToken,
                List.of(validRow(1L), validRow(2L)));

        verify(checkpoint).setLastCommittedRecordNumber(2L);
        verify(checkpointRepository).save(checkpoint);
    }

    @Test
    void shouldContinueCumulativeCountersFromPreviousBatchWithoutMutatingTotalRecords() {
        when(job.getTotalRecords()).thenReturn(20L);
        when(job.getProcessedRecords()).thenReturn(10L);
        when(job.getCreatedRecords()).thenReturn(8L);
        when(job.getFailedRecords()).thenReturn(2L);

        processor.processBatch(jobId, workerId, leaseToken, List.of(validRow(11L)));

        verify(job, never()).setTotalRecords(anyLong());
        verify(job).setProcessedRecords(11L);
        verify(job).setCreatedRecords(9L);
        verify(job).setFailedRecords(2L);
    }

    @Test
    void shouldHandleNullCountersAsZero() {
        when(job.getProcessedRecords()).thenReturn(null);
        when(job.getCreatedRecords()).thenReturn(null);
        when(job.getFailedRecords()).thenReturn(null);

        processor.processBatch(jobId, workerId, leaseToken, List.of(validRow(1L)));

        verify(job).setProcessedRecords(1L);
        verify(job).setCreatedRecords(1L);
        verify(job).setFailedRecords(0L);
    }

    private ImportBatchRow validRow(Long recordNumber) {
        return new ImportBatchRow(
                recordNumber,
                "EXT-001",
                "John Doe",
                "john@example.com",
                "9876543210",
                "IN",
                List.of()
        );
    }
}

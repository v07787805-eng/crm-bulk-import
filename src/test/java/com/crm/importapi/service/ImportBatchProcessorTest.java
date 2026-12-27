
package com.crm.importapi.service;

import com.crm.importapi.dto.ImportBatchRow;
import com.crm.importapi.dto.RowValidationError;
import com.crm.importapi.entity.*;
import com.crm.importapi.enums.ImportRowStatus;
import com.crm.importapi.enums.ImportStatus;
import com.crm.importapi.repository.*;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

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

        when(jobRepository.findByIdForUpdate(jobId))
                .thenReturn(Optional.of(job));

        when(job.getStatus())
                .thenReturn(ImportStatus.PROCESSING);

        when(job.getWorkerId())
                .thenReturn(workerId);

        when(job.getLeaseToken())
                .thenReturn(leaseToken);

        when(job.getLeaseUntil())
                .thenReturn(LocalDateTime.now().plusMinutes(5));

        when(job.getTenant()).thenReturn(tenant);
        when(tenant.getId()).thenReturn(10L);

        when(job.getDryRun()).thenReturn(false);

        when(job.getTotalRecords()).thenReturn(0L);
        when(job.getProcessedRecords()).thenReturn(0L);
        when(job.getCreatedRecords()).thenReturn(0L);
        when(job.getFailedRecords()).thenReturn(0L);

        when(checkpointRepository.findByJobIdForUpdate(jobId))
                .thenReturn(Optional.of(checkpoint));

        when(checkpoint.getLastCommittedRecordNumber())
                .thenReturn(0L);

        when(customerRepository.existsByTenantIdAndExternalRef(
                anyLong(), anyString()))
                .thenReturn(false);

        when(rowRepository.existsByJobIdAndExternalRef(
                anyLong(), anyString()))
                .thenReturn(false);
    }

    @Test
    void shouldRejectNullBatch() {

        assertThrows(
                IllegalArgumentException.class,
                () -> processor.processBatch(
                        jobId, workerId, leaseToken, null)
        );

        verifyNoInteractions(jobRepository);
    }

    @Test
    void shouldRejectEmptyBatch() {

        assertThrows(
                IllegalArgumentException.class,
                () -> processor.processBatch(
                        jobId, workerId, leaseToken, List.of())
        );

        verifyNoInteractions(jobRepository);
    }

    @Test
    void shouldRejectUnknownJob() {

        when(jobRepository.findByIdForUpdate(jobId))
                .thenReturn(Optional.empty());

        assertThrows(
                IllegalArgumentException.class,
                () -> processor.processBatch(
                        jobId, workerId, leaseToken,
                        List.of(validRow(1L)))
        );

        verifyNoInteractions(customerRepository);
    }

    @Test
    void shouldRejectWorkerWithInvalidLease() {

        when(job.getLeaseToken()).thenReturn("different-token");

        assertThrows(
                IllegalStateException.class,
                () -> processor.processBatch(
                        jobId, workerId, leaseToken,
                        List.of(validRow(1L)))
        );

        verifyNoInteractions(customerRepository);
        verifyNoInteractions(errorRepository);
    }

    @Test
    void shouldRejectExpiredLease() {

        when(job.getLeaseUntil())
                .thenReturn(LocalDateTime.now().minusMinutes(1));

        assertThrows(
                IllegalStateException.class,
                () -> processor.processBatch(
                        jobId, workerId, leaseToken,
                        List.of(validRow(1L)))
        );

        verifyNoInteractions(customerRepository);
    }

    @Test
    void shouldRejectInvalidRecordSequence() {

        when(checkpoint.getLastCommittedRecordNumber())
                .thenReturn(5L);

        assertThrows(
                IllegalArgumentException.class,
                () -> processor.processBatch(
                        jobId, workerId, leaseToken,
                        List.of(validRow(5L)))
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
                        jobId, workerId, leaseToken,
                        List.of(row))
        );

        verifyNoInteractions(customerRepository);
    }

    @Test
    void shouldSaveValidCustomerAndUpdateCounters() {

        ImportBatchRow row = validRow(1L);

        processor.processBatch(
                jobId, workerId, leaseToken, List.of(row));

        verify(customerRepository).saveAll(anyList());
        verify(rowRepository).saveAll(anyList());
        verify(checkpointRepository).save(checkpoint);

        verify(job).setTotalRecords(1L);
        verify(job).setProcessedRecords(1L);
        verify(job).setCreatedRecords(1L);
        verify(job).setFailedRecords(0L);

        verify(errorRepository, never()).saveAll(anyList());
    }

    @Test
    void shouldSaveValidationErrorsForInvalidRow() {

        ImportBatchRow row = new ImportBatchRow(
                1L,
                "EXT-001",
                "John",
                "invalid-email",
                "9876543210",
                "IN",
                List.of(new RowValidationError(
                        "email",
                        "invalid-email",
                        "Invalid email address"))
        );

        processor.processBatch(
                jobId, workerId, leaseToken, List.of(row));

        verify(errorRepository).saveAll(anyList());
        verify(rowRepository).saveAll(anyList());

        verify(customerRepository, never()).saveAll(anyList());

        verify(job).setTotalRecords(1L);
        verify(job).setProcessedRecords(1L);
        verify(job).setCreatedRecords(0L);
        verify(job).setFailedRecords(1L);
    }

    @Test
    void shouldNotCreateCustomersDuringDryRun() {

        when(job.getDryRun()).thenReturn(true);

        processor.processBatch(
                jobId, workerId, leaseToken,
                List.of(validRow(1L)));

        verify(customerRepository, never()).saveAll(anyList());

        verify(rowRepository).saveAll(anyList());
        verify(checkpointRepository).save(checkpoint);

        verify(job).setProcessedRecords(1L);
        verify(job).setCreatedRecords(0L);
        verify(job).setFailedRecords(0L);
    }

    @Test
    void shouldDetectDuplicateExternalReferenceWithinBatch() {

        List<ImportBatchRow> rows = List.of(
                validRow(1L),
                validRow(2L)
        );

        processor.processBatch(
                jobId, workerId, leaseToken, rows);

        verify(customerRepository).saveAll(anyList());
        verify(errorRepository).saveAll(anyList());

        verify(job).setCreatedRecords(1L);
        verify(job).setFailedRecords(1L);
    }

    @Test
    void shouldDetectDuplicateFromPreviousBatch() {

        when(rowRepository.existsByJobIdAndExternalRef(
                jobId, "EXT-001"))
                .thenReturn(true);

        processor.processBatch(
                jobId, workerId, leaseToken,
                List.of(validRow(1L)));

        verify(errorRepository).saveAll(anyList());
        verify(customerRepository, never()).saveAll(anyList());

        verify(job).setFailedRecords(1L);
        verify(job).setCreatedRecords(0L);
    }

    @Test
    void shouldDetectCustomerAlreadyExistingInCrm() {

        when(customerRepository.existsByTenantIdAndExternalRef(
                10L, "EXT-001"))
                .thenReturn(true);

        processor.processBatch(
                jobId, workerId, leaseToken,
                List.of(validRow(1L)));

        verify(errorRepository).saveAll(anyList());
        verify(customerRepository, never()).saveAll(anyList());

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
    void shouldContinueCumulativeCountersFromPreviousBatch() {

        when(job.getTotalRecords()).thenReturn(10L);
        when(job.getProcessedRecords()).thenReturn(10L);
        when(job.getCreatedRecords()).thenReturn(8L);
        when(job.getFailedRecords()).thenReturn(2L);

        processor.processBatch(
                jobId, workerId, leaseToken,
                List.of(validRow(11L)));

        verify(job).setTotalRecords(11L);
        verify(job).setProcessedRecords(11L);
        verify(job).setCreatedRecords(9L);
        verify(job).setFailedRecords(2L);
    }

    @Test
    void shouldHandleNullCountersAsZero() {

        when(job.getTotalRecords()).thenReturn(null);
        when(job.getProcessedRecords()).thenReturn(null);
        when(job.getCreatedRecords()).thenReturn(null);
        when(job.getFailedRecords()).thenReturn(null);

        processor.processBatch(
                jobId, workerId, leaseToken,
                List.of(validRow(1L)));

        verify(job).setTotalRecords(1L);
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

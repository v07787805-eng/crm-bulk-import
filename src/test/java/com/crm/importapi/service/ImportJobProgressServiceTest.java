
package com.crm.importapi.service;

import com.crm.importapi.dto.BatchProgressRequest;
import com.crm.importapi.entity.ImportCheckpoint;
import com.crm.importapi.entity.ImportJob;
import com.crm.importapi.enums.ImportStatus;
import com.crm.importapi.repository.ImportCheckpointRepository;
import com.crm.importapi.repository.ImportJobRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ImportJobProgressServiceTest {

    @Mock
    private ImportJobRepository importJobRepository;

    @Mock
    private ImportCheckpointRepository checkpointRepository;

    @Mock
    private ImportJob job;

    @Mock
    private ImportCheckpoint checkpoint;

    @InjectMocks
    private ImportJobProgressService importJobProgressService;

    private final Long jobId = 1L;
    private final String workerId = "worker-1";
    private final String leaseToken = "lease-token-123";

    @BeforeEach
    void setUp() {

        lenient().when(importJobRepository.findByIdForUpdate(jobId))
                .thenReturn(Optional.of(job));
    }

    private BatchProgressRequest validRequest() {

        return new BatchProgressRequest(
                100L,
                90L,
                10L,
                100L
        );
    }

    private void mockValidOwnership() {

        lenient().when(job.getStatus())
                .thenReturn(ImportStatus.PROCESSING);

        lenient().when(job.getWorkerId())
                .thenReturn(workerId);

        lenient().when(job.getLeaseToken())
                .thenReturn(leaseToken);

        lenient().when(job.getLeaseUntil())
                .thenReturn(LocalDateTime.now().plusMinutes(10));
    }

    private void mockExistingCheckpoint(Long lastRecordNumber) {

        when(checkpointRepository.findByJobIdForUpdate(jobId))
                .thenReturn(Optional.of(checkpoint));

        when(checkpoint.getLastCommittedRecordNumber())
                .thenReturn(lastRecordNumber);
    }

    @Test
    void shouldUpdateBatchProgressSuccessfully() {

        mockValidOwnership();
        mockExistingCheckpoint(50L);

        when(job.getProcessedRecords()).thenReturn(100L);
        when(job.getCreatedRecords()).thenReturn(80L);
        when(job.getFailedRecords()).thenReturn(20L);

        BatchProgressRequest request = validRequest();

        importJobProgressService.updateBatchProgress(
                jobId,
                workerId,
                leaseToken,
                request
        );

        verify(job).setProcessedRecords(200L);
        verify(job).setCreatedRecords(170L);
        verify(job).setFailedRecords(30L);

        verify(checkpoint).setLastCommittedRecordNumber(100L);

        verify(checkpointRepository).save(checkpoint);
    }

    @Test
    void shouldCreateCheckpointWhenCheckpointDoesNotExist() {

        mockValidOwnership();

        when(checkpointRepository.findByJobIdForUpdate(jobId))
                .thenReturn(Optional.empty());

        when(job.getProcessedRecords()).thenReturn(0L);
        when(job.getCreatedRecords()).thenReturn(0L);
        when(job.getFailedRecords()).thenReturn(0L);

        importJobProgressService.updateBatchProgress(
                jobId,
                workerId,
                leaseToken,
                validRequest()
        );

        ArgumentCaptor<ImportCheckpoint> captor =
                ArgumentCaptor.forClass(ImportCheckpoint.class);

        verify(checkpointRepository).save(captor.capture());

        ImportCheckpoint savedCheckpoint = captor.getValue();

        assertNotNull(savedCheckpoint);
        assertEquals(100L, savedCheckpoint.getLastCommittedRecordNumber());
        assertSame(job, savedCheckpoint.getJob());
    }

    @Test
    void shouldThrowExceptionWhenJobDoesNotExist() {

        when(importJobRepository.findByIdForUpdate(jobId))
                .thenReturn(Optional.empty());

        assertThrows(
                IllegalArgumentException.class,
                () -> importJobProgressService.updateBatchProgress(
                        jobId,
                        workerId,
                        leaseToken,
                        validRequest()
                )
        );

        verifyNoInteractions(checkpointRepository);
    }

    @Test
    void shouldRejectJobWhenStatusIsNotProcessing() {

        mockValidOwnership();

        when(job.getStatus()).thenReturn(ImportStatus.QUEUED);

        assertThrows(
                IllegalStateException.class,
                () -> importJobProgressService.updateBatchProgress(
                        jobId,
                        workerId,
                        leaseToken,
                        validRequest()
                )
        );

        verifyNoInteractions(checkpointRepository);
    }

    @Test
    void shouldRejectIncorrectWorkerId() {

        mockValidOwnership();

        assertThrows(
                IllegalStateException.class,
                () -> importJobProgressService.updateBatchProgress(
                        jobId,
                        "different-worker",
                        leaseToken,
                        validRequest()
                )
        );

        verifyNoInteractions(checkpointRepository);
    }

    @Test
    void shouldRejectIncorrectLeaseToken() {

        mockValidOwnership();

        assertThrows(
                IllegalStateException.class,
                () -> importJobProgressService.updateBatchProgress(
                        jobId,
                        workerId,
                        "wrong-token",
                        validRequest()
                )
        );

        verifyNoInteractions(checkpointRepository);
    }

    @Test
    void shouldRejectJobWhenLeaseUntilIsNull() {

        mockValidOwnership();

        when(job.getLeaseUntil()).thenReturn(null);

        assertThrows(
                IllegalStateException.class,
                () -> importJobProgressService.updateBatchProgress(
                        jobId,
                        workerId,
                        leaseToken,
                        validRequest()
                )
        );

        verifyNoInteractions(checkpointRepository);
    }

    @Test
    void shouldRejectJobWhenLeaseHasExpired() {

        mockValidOwnership();

        when(job.getLeaseUntil())
                .thenReturn(LocalDateTime.now().minusMinutes(5));

        assertThrows(
                IllegalStateException.class,
                () -> importJobProgressService.updateBatchProgress(
                        jobId,
                        workerId,
                        leaseToken,
                        validRequest()
                )
        );

        verifyNoInteractions(checkpointRepository);
    }

    @Test
    void shouldRejectNullRequest() {

        assertThrows(
                IllegalArgumentException.class,
                () -> importJobProgressService.updateBatchProgress(
                        jobId,
                        workerId,
                        leaseToken,
                        null
                )
        );

        verifyNoInteractions(importJobRepository);
    }

    @Test
    void shouldRejectNullProgressValues() {

        BatchProgressRequest request = new BatchProgressRequest(
                null,
                10L,
                0L,
                10L
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> importJobProgressService.updateBatchProgress(
                        jobId,
                        workerId,
                        leaseToken,
                        request
                )
        );

        verifyNoInteractions(importJobRepository);
    }

    @Test
    void shouldRejectNullCreatedRecords() {

        BatchProgressRequest request = new BatchProgressRequest(
                10L,
                null,
                0L,
                10L
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> importJobProgressService.updateBatchProgress(
                        jobId,
                        workerId,
                        leaseToken,
                        request
                )
        );

        verifyNoInteractions(importJobRepository);
    }

    @Test
    void shouldRejectNullFailedRecords() {

        BatchProgressRequest request = new BatchProgressRequest(
                10L,
                5L,
                null,
                10L
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> importJobProgressService.updateBatchProgress(
                        jobId,
                        workerId,
                        leaseToken,
                        request
                )
        );

        verifyNoInteractions(importJobRepository);
    }

    @Test
    void shouldRejectNullCheckpointNumber() {

        BatchProgressRequest request = new BatchProgressRequest(
                10L,
                5L,
                5L,
                null
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> importJobProgressService.updateBatchProgress(
                        jobId,
                        workerId,
                        leaseToken,
                        request
                )
        );

        verifyNoInteractions(importJobRepository);
    }

    @Test
    void shouldRejectZeroProcessedRecords() {

        BatchProgressRequest request = new BatchProgressRequest(
                0L,
                0L,
                0L,
                10L
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> importJobProgressService.updateBatchProgress(
                        jobId,
                        workerId,
                        leaseToken,
                        request
                )
        );
    }

    @Test
    void shouldRejectNegativeCreatedRecords() {

        BatchProgressRequest request = new BatchProgressRequest(
                10L,
                -1L,
                0L,
                10L
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> importJobProgressService.updateBatchProgress(
                        jobId,
                        workerId,
                        leaseToken,
                        request
                )
        );
    }

    @Test
    void shouldRejectNegativeFailedRecords() {

        BatchProgressRequest request = new BatchProgressRequest(
                10L,
                5L,
                -1L,
                10L
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> importJobProgressService.updateBatchProgress(
                        jobId,
                        workerId,
                        leaseToken,
                        request
                )
        );
    }

    @Test
    void shouldRejectZeroCheckpointNumber() {

        BatchProgressRequest request = new BatchProgressRequest(
                10L,
                5L,
                5L,
                0L
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> importJobProgressService.updateBatchProgress(
                        jobId,
                        workerId,
                        leaseToken,
                        request
                )
        );
    }

    @Test
    void shouldRejectWhenCreatedAndFailedExceedProcessed() {

        BatchProgressRequest request = new BatchProgressRequest(
                10L,
                8L,
                5L,
                10L
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> importJobProgressService.updateBatchProgress(
                        jobId,
                        workerId,
                        leaseToken,
                        request
                )
        );
    }

    @Test
    void shouldRejectCheckpointThatDoesNotMoveForward() {

        mockValidOwnership();
        mockExistingCheckpoint(100L);

        BatchProgressRequest request = new BatchProgressRequest(
                10L,
                8L,
                2L,
                100L
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> importJobProgressService.updateBatchProgress(
                        jobId,
                        workerId,
                        leaseToken,
                        request
                )
        );

        verify(checkpointRepository, never()).save(any());
    }

    @Test
    void shouldTreatNullExistingCountersAsZero() {

        mockValidOwnership();
        mockExistingCheckpoint(10L);

        when(job.getProcessedRecords()).thenReturn(null);
        when(job.getCreatedRecords()).thenReturn(null);
        when(job.getFailedRecords()).thenReturn(null);

        BatchProgressRequest request = new BatchProgressRequest(
                10L,
                8L,
                2L,
                20L
        );

        importJobProgressService.updateBatchProgress(
                jobId,
                workerId,
                leaseToken,
                request
        );

        verify(job).setProcessedRecords(10L);
        verify(job).setCreatedRecords(8L);
        verify(job).setFailedRecords(2L);

        verify(checkpointRepository).save(checkpoint);
    }
}

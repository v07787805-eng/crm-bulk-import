
package com.crm.importapi.service;

import com.crm.importapi.entity.ImportJob;
import com.crm.importapi.enums.ImportFailureType;
import com.crm.importapi.enums.ImportStatus;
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
class ImportJobFailureServiceTest {

    @Mock
    private ImportJobRepository importJobRepository;

    @InjectMocks
    private ImportJobFailureService failureService;

    private static final Long JOB_ID = 10L;
    private static final String WORKER_ID = "worker-1";
    private static final String LEASE_TOKEN = "lease-token-123";

    private ImportJob createJob(int attempts) {
        ImportJob job = new ImportJob();
        job.setAttemptCount(attempts);
        return job;
    }

    @BeforeEach
    void setUp() {
        when(importJobRepository.findById(JOB_ID))
                .thenReturn(Optional.of(createJob(1)));
    }

    @Test
    void handleFailureShouldMarkPermanentFailure() {

        failureService.handleFailure(
                JOB_ID,
                WORKER_ID,
                LEASE_TOKEN,
                new RuntimeException("Invalid CSV format"),
                ImportFailureType.PERMANENT
        );

        verify(importJobRepository).markJobFailed(
                eq(JOB_ID),
                eq(ImportStatus.PROCESSING),
                eq(ImportStatus.FAILED),
                eq(WORKER_ID),
                eq(LEASE_TOKEN),
                eq("Invalid CSV format"),
                any(LocalDateTime.class)
        );

        verify(importJobRepository, never()).failJob(
                anyLong(),
                anyString(),
                anyString(),
                any(ImportStatus.class),
                any(ImportStatus.class),
                anyString(),
                any(LocalDateTime.class),
                any(LocalDateTime.class)
        );
    }

    @Test
    void handleFailureShouldRequeueRetryableFailure() {

        failureService.handleFailure(
                JOB_ID,
                WORKER_ID,
                LEASE_TOKEN,
                new RuntimeException("Database temporarily unavailable"),
                ImportFailureType.RETRYABLE
        );

        verify(importJobRepository).failJob(
                eq(JOB_ID),
                eq(WORKER_ID),
                eq(LEASE_TOKEN),
                eq(ImportStatus.PROCESSING),
                eq(ImportStatus.QUEUED),
                eq("Database temporarily unavailable"),
                any(LocalDateTime.class),
                any(LocalDateTime.class)
        );

        verify(importJobRepository, never()).markJobFailed(
                anyLong(),
                any(ImportStatus.class),
                any(ImportStatus.class),
                anyString(),
                anyString(),
                anyString(),
                any(LocalDateTime.class)
        );
    }

    @Test
    void handleFailureShouldMarkJobFailedWhenMaximumAttemptsReached() {

        when(importJobRepository.findById(JOB_ID))
                .thenReturn(Optional.of(createJob(5)));

        failureService.handleFailure(
                JOB_ID,
                WORKER_ID,
                LEASE_TOKEN,
                new RuntimeException("Repeated database failure"),
                ImportFailureType.RETRYABLE
        );

        verify(importJobRepository).markJobFailed(
                eq(JOB_ID),
                eq(ImportStatus.PROCESSING),
                eq(ImportStatus.FAILED),
                eq(WORKER_ID),
                eq(LEASE_TOKEN),
                eq("Repeated database failure"),
                any(LocalDateTime.class)
        );

        verify(importJobRepository, never()).failJob(
                anyLong(),
                anyString(),
                anyString(),
                any(ImportStatus.class),
                any(ImportStatus.class),
                anyString(),
                any(LocalDateTime.class),
                any(LocalDateTime.class)
        );
    }

    @Test
    void handleFailureShouldUseExceptionClassWhenMessageIsNull() {

        Exception exception = new RuntimeException((String) null);

        failureService.handleFailure(
                JOB_ID,
                WORKER_ID,
                LEASE_TOKEN,
                exception,
                ImportFailureType.PERMANENT
        );

        verify(importJobRepository).markJobFailed(
                eq(JOB_ID),
                eq(ImportStatus.PROCESSING),
                eq(ImportStatus.FAILED),
                eq(WORKER_ID),
                eq(LEASE_TOKEN),
                eq("RuntimeException"),
                any(LocalDateTime.class)
        );
    }

    @Test
    void handleFailureShouldUseExceptionClassWhenMessageIsBlank() {

        Exception exception = new RuntimeException("   ");

        failureService.handleFailure(
                JOB_ID,
                WORKER_ID,
                LEASE_TOKEN,
                exception,
                ImportFailureType.PERMANENT
        );

        verify(importJobRepository).markJobFailed(
                eq(JOB_ID),
                eq(ImportStatus.PROCESSING),
                eq(ImportStatus.FAILED),
                eq(WORKER_ID),
                eq(LEASE_TOKEN),
                eq("RuntimeException"),
                any(LocalDateTime.class)
        );
    }

    @Test
    void handleFailureShouldTruncateLongFailureReason() {

        String longMessage = "A".repeat(1500);

        failureService.handleFailure(
                JOB_ID,
                WORKER_ID,
                LEASE_TOKEN,
                new RuntimeException(longMessage),
                ImportFailureType.PERMANENT
        );

        ArgumentCaptor<String> reasonCaptor =
                ArgumentCaptor.forClass(String.class);

        verify(importJobRepository).markJobFailed(
                eq(JOB_ID),
                eq(ImportStatus.PROCESSING),
                eq(ImportStatus.FAILED),
                eq(WORKER_ID),
                eq(LEASE_TOKEN),
                reasonCaptor.capture(),
                any(LocalDateTime.class)
        );

        assertEquals(1000, reasonCaptor.getValue().length());
    }

    @Test
    void handleFailureShouldThrowWhenJobDoesNotExist() {

        when(importJobRepository.findById(JOB_ID))
                .thenReturn(Optional.empty());

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> failureService.handleFailure(
                        JOB_ID,
                        WORKER_ID,
                        LEASE_TOKEN,
                        new RuntimeException("Failure"),
                        ImportFailureType.RETRYABLE
                )
        );

        assertEquals(
                "Import job not found: " + JOB_ID,
                exception.getMessage()
        );

        verify(importJobRepository, never()).failJob(
                anyLong(),
                anyString(),
                anyString(),
                any(ImportStatus.class),
                any(ImportStatus.class),
                anyString(),
                any(LocalDateTime.class),
                any(LocalDateTime.class)
        );
    }
}

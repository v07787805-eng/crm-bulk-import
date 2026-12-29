package com.crm.importapi.service;

import com.crm.importapi.repository.ImportJobRepository;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Pageable;

import java.time.LocalDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ImportJobSchedulerTest {

    @Test
    void shouldDoNothingWhenNoQueuedJobsFound() {
        ImportJobWorkerService workerService = mock(ImportJobWorkerService.class);
        ImportJobRepository jobRepository = mock(ImportJobRepository.class);
        when(jobRepository.findQueuedJobIds(any(LocalDateTime.class), any(Pageable.class)))
                .thenReturn(List.of());

        ImportJobScheduler scheduler = new ImportJobScheduler(workerService, jobRepository);
        scheduler.processQueuedJobs();

        verifyNoInteractions(workerService);
    }

    @Test
    void shouldContinueProcessingRemainingJobsWhenOneThrowsException() {
        ImportJobWorkerService workerService = mock(ImportJobWorkerService.class);
        ImportJobRepository jobRepository = mock(ImportJobRepository.class);
        when(jobRepository.findQueuedJobIds(any(LocalDateTime.class), any(Pageable.class)))
                .thenReturn(List.of(10L, 20L));
        doThrow(new RuntimeException("boom")).when(workerService).processJob(10L);

        ImportJobScheduler scheduler = new ImportJobScheduler(workerService, jobRepository);
        scheduler.processQueuedJobs();

        verify(workerService).processJob(10L);
        verify(workerService).processJob(20L);
    }

    @Test
    void shouldStopProcessingJobsWhenShutdownInitiated() {
        ImportJobWorkerService workerService = mock(ImportJobWorkerService.class);
        ImportJobRepository jobRepository = mock(ImportJobRepository.class);
        when(jobRepository.findQueuedJobIds(any(LocalDateTime.class), any(Pageable.class)))
                .thenReturn(List.of(10L, 20L));

        ImportJobScheduler scheduler = new ImportJobScheduler(workerService, jobRepository);
        doAnswer(inv -> {
            scheduler.onShutdown();
            return null;
        }).when(workerService).processJob(10L);

        scheduler.processQueuedJobs();

        verify(workerService).processJob(10L);
        verify(workerService, never()).processJob(20L);

        scheduler.processQueuedJobs();
        verify(jobRepository, org.mockito.Mockito.times(1)).findQueuedJobIds(any(LocalDateTime.class), any(Pageable.class));
    }

    @Test
    void shouldBeEnabledAcrossProfilesIncludingAwsForRecoveredQueuedJobs() {
        org.springframework.context.annotation.Profile profileAnnotation =
                ImportJobScheduler.class.getAnnotation(org.springframework.context.annotation.Profile.class);
        org.junit.jupiter.api.Assertions.assertNull(
                profileAnnotation,
                "ImportJobScheduler must not be restricted to local profile so recovered/retried QUEUED jobs in AWS are picked up without a new SQS message"
        );
    }
}

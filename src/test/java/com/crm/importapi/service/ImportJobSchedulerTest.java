package com.crm.importapi.service;

import com.crm.importapi.repository.ImportJobRepository;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Pageable;

import java.time.LocalDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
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
}

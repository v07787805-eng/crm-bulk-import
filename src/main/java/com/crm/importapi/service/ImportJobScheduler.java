package com.crm.importapi.service;

import com.crm.importapi.repository.ImportJobRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;
import org.springframework.context.annotation.Profile;
@Component
@Profile("local")
public class ImportJobScheduler {

    private final ImportJobWorkerService workerService;
    private final ImportJobRepository importJobRepository;

    public ImportJobScheduler(
            ImportJobWorkerService workerService,
            ImportJobRepository importJobRepository
    ) {
        this.workerService = workerService;
        this.importJobRepository = importJobRepository;
    }

    @Scheduled(fixedDelay = 5000)
    public void processQueuedJobs() {

        List<Long> jobIds =
                importJobRepository.findQueuedJobIds(
                        LocalDateTime.now(),
                        PageRequest.of(0, 5)
                );

        for (Long jobId : jobIds) {
            try {
                workerService.processJob(jobId);
            } catch (Exception exception) {
                // One failed job must not stop other jobs.
            }
        }
    }
}
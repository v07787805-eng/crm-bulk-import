package com.crm.importapi.service;

import com.crm.importapi.repository.ImportJobRepository;
import jakarta.annotation.PreDestroy;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

@Component
@ConditionalOnProperty(
        name = "app.scheduler.queued-jobs.enabled",
        havingValue = "true",
        matchIfMissing = true
)
public class ImportJobScheduler {

    private final ImportJobWorkerService workerService;
    private final ImportJobRepository importJobRepository;
    private volatile boolean acceptingWork = true;

    public ImportJobScheduler(
            ImportJobWorkerService workerService,
            ImportJobRepository importJobRepository
    ) {
        this.workerService = workerService;
        this.importJobRepository = importJobRepository;
    }

    @PreDestroy
    public void onShutdown() {
        this.acceptingWork = false;
    }

    @Scheduled(fixedDelay = 5000)
    public void processQueuedJobs() {
        if (!acceptingWork) {
            return;
        }

        List<Long> jobIds =
                importJobRepository.findQueuedJobIds(
                        LocalDateTime.now(),
                        PageRequest.of(0, 5)
                );

        for (Long jobId : jobIds) {
            if (!acceptingWork) {
                break;
            }
            try {
                workerService.processJob(jobId);
            } catch (Exception exception) {
                // One failed job must not stop other jobs.
            }
        }
    }
}
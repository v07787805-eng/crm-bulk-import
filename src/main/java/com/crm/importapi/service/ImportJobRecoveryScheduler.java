package com.crm.importapi.service;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class ImportJobRecoveryScheduler {

    private final ImportJobRecoveryService recoveryService;

    public ImportJobRecoveryScheduler(
            ImportJobRecoveryService recoveryService
    ) {
        this.recoveryService = recoveryService;
    }

    @Scheduled(fixedDelay = 30000)
    public void recoverJobs() {
        recoveryService.recoverExpiredJobs();
    }
}
package com.crm.importapi.service;

import com.crm.importapi.enums.ImportStatus;
import com.crm.importapi.repository.ImportJobRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

@Service
public class ImportJobRecoveryService {

    private static final int MAX_ATTEMPTS = 5;
    private static final long RETRY_DELAY_SECONDS = 30;

    private final ImportJobRepository importJobRepository;

    public ImportJobRecoveryService(
            ImportJobRepository importJobRepository
    ) {
        this.importJobRepository = importJobRepository;
    }

    @Transactional
    public int recoverExpiredJobs() {

        LocalDateTime now = LocalDateTime.now();

        int cancelledRecovered = importJobRepository.recoverExpiredCancelledJobs(
                ImportStatus.PROCESSING,
                ImportStatus.CANCELLED,
                now
        );

        int recovered = importJobRepository.recoverExpiredJobs(
                ImportStatus.PROCESSING,
                ImportStatus.QUEUED,
                ImportStatus.FAILED,
                MAX_ATTEMPTS,
                "Worker lease expired before job completion.",
                now.plusSeconds(RETRY_DELAY_SECONDS),
                now
        );

        return cancelledRecovered + recovered;
    }
}
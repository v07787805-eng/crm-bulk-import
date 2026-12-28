
package com.crm.importapi.service;

import com.crm.importapi.entity.ImportJob;
import com.crm.importapi.enums.ImportFailureType;
import com.crm.importapi.enums.ImportStatus;
import com.crm.importapi.repository.ImportJobRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

@Service
public class ImportJobFailureService {

    private static final int MAX_ATTEMPTS = 5;
    private static final long INITIAL_RETRY_DELAY_SECONDS = 30;
    private static final long MAX_RETRY_DELAY_SECONDS = 900;

    private final ImportJobRepository importJobRepository;

    public ImportJobFailureService(
            ImportJobRepository importJobRepository
    ) {
        this.importJobRepository = importJobRepository;
    }

    @Transactional
    public void handleFailure(
            Long jobId,
            String workerId,
            String leaseToken,
            Exception exception,
            ImportFailureType failureType
    ) {
        LocalDateTime now = LocalDateTime.now();

        String failureReason = exception.getMessage();

        if (failureReason == null || failureReason.isBlank()) {
            failureReason = exception.getClass().getSimpleName();
        }

        failureReason = failureReason.length() > 1000
                ? failureReason.substring(0, 1000)
                : failureReason;

        ImportJob job = importJobRepository.findById(jobId)
                .orElseThrow(() ->
                        new IllegalStateException(
                                "Import job not found: " + jobId
                        )
                );

        if (job.getStatus() == ImportStatus.CANCELLED
                || Boolean.TRUE.equals(job.getCancelRequested())) {
            importJobRepository.cancelProcessingJob(
                    jobId,
                    workerId,
                    leaseToken,
                    ImportStatus.PROCESSING,
                    ImportStatus.CANCELLED,
                    now
            );
            return;
        }

        boolean attemptsExhausted =
                job.getAttemptCount() >= MAX_ATTEMPTS;

        if (failureType == ImportFailureType.PERMANENT
                || attemptsExhausted) {

            int updated = importJobRepository.markJobFailed(
                    jobId,
                    ImportStatus.PROCESSING,
                    ImportStatus.FAILED,
                    workerId,
                    leaseToken,
                    failureReason,
                    now
            );

            if (updated == 0) {
                // The worker no longer owns a valid lease.
                return;
            }

            return;
        }

        long retryDelay = INITIAL_RETRY_DELAY_SECONDS
                * (1L << Math.min(job.getAttemptCount() - 1, 5));

        retryDelay = Math.min(
                retryDelay,
                MAX_RETRY_DELAY_SECONDS
        );

        LocalDateTime nextAttemptAt =
                now.plusSeconds(retryDelay);

        int updated = importJobRepository.failJob(
                jobId,
                workerId,
                leaseToken,
                ImportStatus.PROCESSING,
                ImportStatus.QUEUED,
                failureReason,
                nextAttemptAt,
                now
        );

        if (updated == 0) {
            // The worker no longer owns a valid lease.
            return;
        }
    }
}

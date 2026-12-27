
package com.crm.importapi.service;

import com.crm.importapi.dto.ImportJobClaim;
import com.crm.importapi.entity.ImportJob;
import com.crm.importapi.enums.ImportStatus;
import com.crm.importapi.repository.ImportJobRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

@Service
public class ImportJobService {

    private static final Duration LEASE_DURATION =
            Duration.ofMinutes(2);

    private final ImportJobRepository importJobRepository;

    public ImportJobService(
            ImportJobRepository importJobRepository
    ) {
        this.importJobRepository = importJobRepository;
    }

    @Transactional
    public Optional<ImportJobClaim> claimJob(
            Long jobId,
            String workerId
    ) {
        if (workerId == null || workerId.isBlank()) {
            throw new IllegalArgumentException(
                    "Worker ID cannot be empty"
            );
        }

        Optional<ImportJob> optionalJob =
                importJobRepository.findByIdForUpdate(jobId);

        if (optionalJob.isEmpty()) {
            return Optional.empty();
        }

        ImportJob job = optionalJob.get();

        if (job.getStatus() == ImportStatus.CANCELLED
                || Boolean.TRUE.equals(job.getCancelRequested())) {
            return Optional.empty();
        }

        LocalDateTime now = LocalDateTime.now();

        boolean queued =
                job.getStatus() == ImportStatus.QUEUED
                        && (job.getNextAttemptAt() == null
                        || !job.getNextAttemptAt().isAfter(now));

        boolean expiredProcessing =
                job.getStatus() == ImportStatus.PROCESSING
                        && (job.getLeaseUntil() == null
                        || !job.getLeaseUntil().isAfter(now));

        if (!queued && !expiredProcessing) {
            return Optional.empty();
        }

        String leaseToken = UUID.randomUUID().toString();

        job.setWorkerId(workerId);
        job.setLeaseToken(leaseToken);
        job.setLeaseUntil(now.plus(LEASE_DURATION));
        job.setStatus(ImportStatus.PROCESSING);

        job.setAttemptCount(
                job.getAttemptCount() == null
                        ? 1
                        : job.getAttemptCount() + 1
        );

        if (job.getStartedAt() == null) {
            job.setStartedAt(now);
        }

        return Optional.of(
                new ImportJobClaim(
                        job.getId(),
                        job.getTenant().getId(),
                        job.getStorageKey(),
                        job.getMappingSnapshot(),
                        Boolean.TRUE.equals(job.getDryRun()),
                        workerId,
                        leaseToken
                )
        );
    }
}

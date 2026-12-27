
package com.crm.importapi.service;

import com.crm.importapi.dto.BatchProgressRequest;
import com.crm.importapi.entity.ImportCheckpoint;
import com.crm.importapi.entity.ImportJob;
import com.crm.importapi.enums.ImportStatus;
import com.crm.importapi.repository.ImportCheckpointRepository;
import com.crm.importapi.repository.ImportJobRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

@Service
public class ImportJobProgressService {

    private final ImportJobRepository importJobRepository;
    private final ImportCheckpointRepository checkpointRepository;

    public ImportJobProgressService(
            ImportJobRepository importJobRepository,
            ImportCheckpointRepository checkpointRepository
    ) {
        this.importJobRepository = importJobRepository;
        this.checkpointRepository = checkpointRepository;
    }

    @Transactional
    public void updateBatchProgress(
            Long jobId,
            String workerId,
            String leaseToken,
            BatchProgressRequest request
    ) {
        validateRequest(request);

        ImportJob job = importJobRepository
                .findByIdForUpdate(jobId)
                .orElseThrow(() ->
                        new IllegalArgumentException(
                                "Import job not found: " + jobId
                        )
                );

        LocalDateTime now = LocalDateTime.now();

        // Verify that this worker still owns the job.
        if (job.getStatus() != ImportStatus.PROCESSING
                || !java.util.Objects.equals(workerId, job.getWorkerId())
                || !java.util.Objects.equals(leaseToken, job.getLeaseToken())
                || job.getLeaseUntil() == null
                || !job.getLeaseUntil().isAfter(now)) {

            throw new IllegalStateException(
                    "Worker no longer owns this import job"
            );
        }

        ImportCheckpoint checkpoint = checkpointRepository
                .findByJobIdForUpdate(jobId)
                .orElseGet(() -> {
                    ImportCheckpoint newCheckpoint =
                            new ImportCheckpoint();

                    newCheckpoint.setJob(job);
                    return newCheckpoint;
                });

        Long previousRecord =
                checkpoint.getLastCommittedRecordNumber();

        if (request.lastCommittedRecordNumber()
                <= previousRecord) {

            throw new IllegalArgumentException(
                    "Checkpoint must move forward"
            );
        }

        // Update cumulative job counters.
        job.setProcessedRecords(
                safeCount(job.getProcessedRecords())
                        + request.processedRecords()
        );

        job.setCreatedRecords(
                safeCount(job.getCreatedRecords())
                        + request.createdRecords()
        );

        job.setFailedRecords(
                safeCount(job.getFailedRecords())
                        + request.failedRecords()
        );

        // Update checkpoint.
        checkpoint.setLastCommittedRecordNumber(
                request.lastCommittedRecordNumber()
        );

        checkpointRepository.save(checkpoint);

        // Job and checkpoint commit together.
        // JPA dirty checking persists the job changes.
    }

    private void validateRequest(BatchProgressRequest request) {

        if (request == null) {
            throw new IllegalArgumentException(
                    "Batch progress request cannot be null"
            );
        }

        if (request.processedRecords() == null
                || request.createdRecords() == null
                || request.failedRecords() == null
                || request.lastCommittedRecordNumber() == null) {

            throw new IllegalArgumentException(
                    "Batch progress values cannot be null"
            );
        }

        if (request.processedRecords() <= 0
                || request.createdRecords() < 0
                || request.failedRecords() < 0
                || request.lastCommittedRecordNumber() <= 0) {

            throw new IllegalArgumentException(
                    "Invalid batch progress values"
            );
        }

        if (request.createdRecords()
                + request.failedRecords()
                > request.processedRecords()) {

            throw new IllegalArgumentException(
                    "Created and failed records cannot exceed processed records"
            );
        }
    }

    private long safeCount(Long count) {
        return count == null ? 0L : count;
    }
}

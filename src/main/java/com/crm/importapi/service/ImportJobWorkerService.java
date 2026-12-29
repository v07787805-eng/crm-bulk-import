package com.crm.importapi.service;

import com.crm.importapi.csv.CsvBatchImportService;
import com.crm.importapi.enums.ImportFailureType;
import com.crm.importapi.repository.ImportJobRepository;
import com.crm.importapi.storage.FileStorageService;
import com.crm.importapi.storage.PermanentStorageException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import com.crm.importapi.enums.ImportStatus;
import java.io.InputStream;
import java.time.LocalDateTime;
import java.util.UUID;
import java.util.concurrent.Semaphore;

@Service
public class ImportJobWorkerService {

    private final ImportJobService importJobService;
    private final ImportJobRepository importJobRepository;
    private final ImportJobFailureService failureService;
    private final FileStorageService fileStorageService;
    private final CsvBatchImportService csvBatchImportService;
    private volatile int maxConcurrentJobs = 1;
    private volatile Semaphore concurrencySemaphore = new Semaphore(1);

    private final String workerId =
            "import-worker-" + UUID.randomUUID();

    @Autowired
    public ImportJobWorkerService(
            ImportJobService importJobService,
            ImportJobRepository importJobRepository,
            ImportJobFailureService failureService,
            FileStorageService fileStorageService,
            CsvBatchImportService csvBatchImportService
    ) {
        this.importJobService = importJobService;
        this.importJobRepository = importJobRepository;
        this.failureService = failureService;
        this.fileStorageService = fileStorageService;
        this.csvBatchImportService = csvBatchImportService;
    }

    @Autowired
    public void configureConcurrency(
            @Value("${app.worker.max-concurrent-jobs:1}") int maxConcurrentJobs
    ) {
        this.maxConcurrentJobs = Math.max(1, maxConcurrentJobs);
        this.concurrencySemaphore = new Semaphore(this.maxConcurrentJobs);
    }

    public int getMaxConcurrentJobs() {
        return maxConcurrentJobs;
    }

    public int getActiveWorkerCount() {
        return maxConcurrentJobs - concurrencySemaphore.availablePermits();
    }

    public void processJob(Long jobId) {
        if (!concurrencySemaphore.tryAcquire()) {
            throw new WorkerCapacityExhaustedException(
                    "Worker concurrency limit reached (" + maxConcurrentJobs + "); job " + jobId + " remains queued"
            );
        }

        try {
            processJobWithPermit(jobId);
        } finally {
            concurrencySemaphore.release();
        }
    }

    private void processJobWithPermit(Long jobId) {

        var claimOptional =
                importJobService.claimJob(jobId, workerId);

        if (claimOptional.isEmpty()) {
            return;
        }

        var claim = claimOptional.get();

        try (InputStream inputStream =
                     fileStorageService.download(claim.storageKey())) {

            csvBatchImportService.process(
                    inputStream,
                    claim.mappingSnapshot(),
                    claim.jobId(),
                    claim.workerId(),
                    claim.leaseToken()
            );

            LocalDateTime now = LocalDateTime.now();

            if (importJobRepository.isCancellationRequested(claim.jobId())) {
                importJobRepository.cancelProcessingJob(
                        claim.jobId(),
                        claim.workerId(),
                        claim.leaseToken(),
                        ImportStatus.PROCESSING,
                        ImportStatus.CANCELLED,
                        now
                );
                return;
            }

            int updated = importJobRepository.completeJob(
                    claim.jobId(),
                    claim.workerId(),
                    claim.leaseToken(),
                    ImportStatus.PROCESSING,
                    ImportStatus.COMPLETED,
                    now
            );

            if (updated != 1) {
                if (importJobRepository.isCancellationRequested(claim.jobId())) {
                    importJobRepository.cancelProcessingJob(
                            claim.jobId(),
                            claim.workerId(),
                            claim.leaseToken(),
                            ImportStatus.PROCESSING,
                            ImportStatus.CANCELLED,
                            LocalDateTime.now()
                    );
                    return;
                }
                throw new IllegalStateException(
                        "Could not complete import job because worker lease was lost."
                );
            }

        } catch (Exception exception) {

            failureService.handleFailure(
                    claim.jobId(),
                    claim.workerId(),
                    claim.leaseToken(),
                    exception,
                    classifyFailure(exception)
            );

            throw new IllegalStateException(
                    "Import job processing failed: " + jobId,
                    exception
            );
        }
    }


    private ImportFailureType classifyFailure(Exception exception) {

        if (exception instanceof IllegalArgumentException
                || exception instanceof PermanentStorageException) {
            return ImportFailureType.PERMANENT;
        }

        return ImportFailureType.RETRYABLE;
    }

}

package com.crm.importapi.service;

import com.crm.importapi.dto.CreateImportResponse;
import com.crm.importapi.dto.ImportErrorResponse;
import com.crm.importapi.dto.ImportHistoryResponse;
import com.crm.importapi.dto.ImportJobDetailsResponse;
import com.crm.importapi.entity.ImportJob;
import com.crm.importapi.entity.ImportIdempotency;
import com.crm.importapi.enums.ImportStatus;
import com.crm.importapi.repository.ImportErrorRepository;
import com.crm.importapi.repository.ImportJobRepository;
import com.crm.importapi.repository.ImportIdempotencyRepository;
import com.crm.importapi.storage.FileStorageService;
import com.crm.importapi.storage.StoredFile;
import com.crm.importapi.validation.CsvEncodingValidator;
import com.crm.importapi.validation.CsvFileValidator;

import jakarta.persistence.EntityNotFoundException;

import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.HexFormat;

@Service
public class ImportService {

    private static final Logger log = LoggerFactory.getLogger(ImportService.class);

    private final ImportErrorCsvExportService importErrorCsvExportService;
    private final FileStorageService fileStorageService;
    private final CsvFileValidator csvFileValidator;
    private final CsvEncodingValidator csvEncodingValidator;
    private final ImportJobPersistenceService persistenceService;
    private final ImportJobRepository importJobRepository;
    private final ImportErrorRepository importErrorRepository;
    private final ImportIdempotencyRepository idempotencyRepository;

    public ImportService(
            FileStorageService fileStorageService,
            CsvFileValidator csvFileValidator,
            CsvEncodingValidator csvEncodingValidator,
            ImportJobPersistenceService persistenceService,
            ImportJobRepository importJobRepository,
            ImportErrorRepository importErrorRepository,
            ImportErrorCsvExportService importErrorCsvExportService,
            ImportIdempotencyRepository idempotencyRepository
    ) {
        this.fileStorageService = fileStorageService;
        this.csvFileValidator = csvFileValidator;
        this.csvEncodingValidator = csvEncodingValidator;
        this.persistenceService = persistenceService;
        this.importJobRepository = importJobRepository;
        this.importErrorRepository = importErrorRepository;
        this.importErrorCsvExportService = importErrorCsvExportService;
        this.idempotencyRepository = idempotencyRepository;
    }

    public CreateImportResponse createImport(
            Long tenantId,
            Long userId,
            MultipartFile file,
            Long mappingId,
            Boolean dryRun,
            String idempotencyKey
    ) {

        csvFileValidator.validate(file);
        csvEncodingValidator.validateUtf8(file);

        String requestHash = calculateRequestHash(
                file,
                mappingId,
                dryRun
        );

        String normalizedKey = normalizeIdempotencyKey(idempotencyKey);

        // Check whether this request was already processed.
        if (normalizedKey != null) {

            var existing = idempotencyRepository
                    .findByTenantIdAndIdempotencyKey(
                            tenantId,
                            normalizedKey
                    );

            if (existing.isPresent()) {
                return getExistingResponse(
                        existing.get(),
                        requestHash
                );
            }
        }

        // Validate mapping ownership before counting/uploading to S3.
        persistenceService.validateMappingForTenant(tenantId, mappingId);

        long totalRecords = countCsvRecords(file);

        StoredFile storedFile;

        try (InputStream inputStream = file.getInputStream()) {

            storedFile = fileStorageService.upload(
                    inputStream,
                    file.getOriginalFilename(),
                    file.getContentType(),
                    file.getSize()
            );

        } catch (IOException exception) {

            throw new IllegalStateException(
                    "Unable to read uploaded CSV file",
                    exception
            );
        }

        try {

            ImportJob job = persistenceService.createImportJob(
                    tenantId,
                    userId,
                    mappingId,
                    storedFile,
                    dryRun,
                    normalizedKey,
                    requestHash,
                    totalRecords
            );

            return toCreateImportResponse(job);

        } catch (DataIntegrityViolationException exception) {

            // Another simultaneous request may have claimed this key.
            if (normalizedKey != null) {

                var existing = idempotencyRepository
                        .findByTenantIdAndIdempotencyKey(
                                tenantId,
                                normalizedKey
                        );

                if (existing.isPresent()) {
                    try {
                        CreateImportResponse response = getExistingResponse(
                                existing.get(),
                                requestHash
                        );
                        deleteOrphanedFileQuietly(storedFile);
                        return response;
                    } catch (RuntimeException conflictException) {
                        deleteStoredFileAfterFailure(storedFile, conflictException);
                        throw conflictException;
                    }
                }
            }

            deleteStoredFileAfterFailure(storedFile, exception);
            throw exception;

        } catch (RuntimeException exception) {

            deleteStoredFileAfterFailure(storedFile, exception);
            throw exception;
        }
    }

    private long countCsvRecords(MultipartFile file) {
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(file.getInputStream(), StandardCharsets.UTF_8));
             CSVParser parser = CSVFormat.RFC4180.builder()
                     .setHeader()
                     .setSkipHeaderRecord(true)
                     .setIgnoreEmptyLines(true)
                     .get()
                     .parse(reader)) {
            long count = 0;
            for (CSVRecord ignored : parser) {
                count++;
            }
            return count;
        } catch (IOException exception) {
            throw new IllegalStateException(
                    "Unable to count records in uploaded CSV file",
                    exception
            );
        }
    }

    private CreateImportResponse getExistingResponse(
            ImportIdempotency existing,
            String requestHash
    ) {

        if (!existing.getRequestHash().equals(requestHash)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Idempotency key has already been used with a different request"
            );
        }

        ImportJob existingJob = existing.getJob();

        if (existingJob == null) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "An import request with this key is already being processed"
            );
        }

        return toCreateImportResponse(existingJob);
    }

    private CreateImportResponse toCreateImportResponse(
            ImportJob job
    ) {
        return new CreateImportResponse(
                job.getId(),
                job.getStatus(),
                job.getDryRun()
        );
    }

    private String normalizeIdempotencyKey(String key) {

        if (key == null || key.isBlank()) {
            return null;
        }

        String normalized = key.trim();

        if (normalized.length() > 150) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Idempotency-Key cannot exceed 150 characters"
            );
        }

        return normalized;
    }

    private String calculateRequestHash(
            MultipartFile file,
            Long mappingId,
            Boolean dryRun
    ) {

        try {

            MessageDigest digest = MessageDigest.getInstance("SHA-256");

            try (InputStream inputStream = file.getInputStream()) {

                byte[] buffer = new byte[8192];
                int bytesRead;

                while ((bytesRead = inputStream.read(buffer)) != -1) {
                    digest.update(buffer, 0, bytesRead);
                }
            }

            String fileHash = HexFormat.of().formatHex(digest.digest());

            String requestFingerprint =
                    fileHash
                            + "|mappingId=" + mappingId
                            + "|dryRun=" + Boolean.TRUE.equals(dryRun);

            MessageDigest fingerprintDigest =
                    MessageDigest.getInstance("SHA-256");

            byte[] fingerprint = fingerprintDigest.digest(
                    requestFingerprint.getBytes(
                            java.nio.charset.StandardCharsets.UTF_8
                    )
            );

            return HexFormat.of().formatHex(fingerprint);

        } catch (IOException exception) {

            throw new IllegalStateException(
                    "Unable to calculate uploaded file hash",
                    exception
            );

        } catch (NoSuchAlgorithmException exception) {

            throw new IllegalStateException(
                    "SHA-256 algorithm is unavailable",
                    exception
            );
        }
    }

    private void deleteStoredFileAfterFailure(
            StoredFile storedFile,
            RuntimeException originalException
    ) {

        try {
            fileStorageService.delete(storedFile.storageKey());

        } catch (RuntimeException cleanupException) {
            log.error(
                    "Failed to delete stored file {} during failure cleanup",
                    storedFile.storageKey(),
                    cleanupException
            );
            originalException.addSuppressed(cleanupException);
        }
    }

    private void deleteOrphanedFileQuietly(StoredFile storedFile) {
        try {
            fileStorageService.delete(storedFile.storageKey());
        } catch (RuntimeException cleanupException) {
            log.error(
                    "Failed to delete orphaned file {} after concurrent idempotency race",
                    storedFile.storageKey(),
                    cleanupException
            );
        }
    }

    @Transactional(readOnly = true)
    public Page<ImportHistoryResponse> getImportHistory(
            Long tenantId,
            ImportStatus status,
            LocalDateTime fromDate,
            LocalDateTime toDate,
            int page,
            int size
    ) {

        if (page < 0) {
            throw new IllegalArgumentException(
                    "Page number cannot be negative"
            );
        }

        if (size < 1 || size > 100) {
            throw new IllegalArgumentException(
                    "Page size must be between 1 and 100"
            );
        }

        if (fromDate != null && toDate != null
                && fromDate.isAfter(toDate)) {
            throw new IllegalArgumentException(
                    "From date cannot be after to date"
            );
        }

        Pageable pageable = PageRequest.of(
                page,
                size,
                Sort.by(Sort.Direction.DESC, "createdAt")
        );

        return importJobRepository.findImportHistory(
                tenantId,
                status,
                fromDate,
                toDate,
                pageable
        ).map(this::toHistoryResponse);
    }

    @Transactional
    public ImportJobDetailsResponse cancelImport(
            Long tenantId,
            Long userId,
            Long jobId,
            String reason
    ) {
        if (tenantId == null || userId == null || jobId == null) {
            throw new IllegalArgumentException(
                    "Tenant ID, user ID, and job ID are required"
            );
        }

        ImportJob job = importJobRepository.findByIdAndTenantIdForUpdate(jobId, tenantId)
                .orElseThrow(() -> new EntityNotFoundException("Import job not found"));

        if (job.getStatus() == ImportStatus.COMPLETED
                || job.getStatus() == ImportStatus.FAILED) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Cannot cancel an import job that is already " + job.getStatus()
            );
        }

        // Idempotent: already cancelled or cancellation already requested.
        if (job.getStatus() == ImportStatus.CANCELLED
                || Boolean.TRUE.equals(job.getCancelRequested())) {
            return toJobDetailsResponse(job);
        }

        LocalDateTime now = LocalDateTime.now();
        String normalizedReason = (reason != null && !reason.isBlank())
                ? reason.trim()
                : "Cancelled by user";
        if (normalizedReason.length() > 500) {
            normalizedReason = normalizedReason.substring(0, 500);
        }

        job.setCancelRequested(true);
        job.setCancelledBy(userId);
        job.setCancellationReason(normalizedReason);

        if (job.getStatus() == ImportStatus.QUEUED) {
            job.setStatus(ImportStatus.CANCELLED);
            job.setCancelledAt(now);
            job.setCompletedAt(now);
            job.setNextAttemptAt(null);
            job.setWorkerId(null);
            job.setLeaseToken(null);
            job.setLeaseUntil(null);
        }

        ImportJob saved = importJobRepository.save(job);
        return toJobDetailsResponse(saved);
    }

    @Transactional(readOnly = true)
    public ImportJobDetailsResponse getImportJobDetails(
            Long tenantId,
            Long jobId
    ) {

        if (tenantId == null || jobId == null) {
            throw new IllegalArgumentException(
                    "Tenant ID and job ID are required"
            );
        }

        ImportJob job = findTenantJob(tenantId, jobId);

        return toJobDetailsResponse(job);
    }

    @Transactional(readOnly = true)
    public Page<ImportErrorResponse> getImportErrors(
            Long tenantId,
            Long jobId,
            int page,
            int size
    ) {

        if (tenantId == null || jobId == null) {
            throw new IllegalArgumentException(
                    "Tenant ID and job ID are required"
            );
        }

        if (page < 0) {
            throw new IllegalArgumentException(
                    "Page number cannot be negative"
            );
        }

        if (size < 1 || size > 100) {
            throw new IllegalArgumentException(
                    "Page size must be between 1 and 100"
            );
        }

        findTenantJob(tenantId, jobId);

        Pageable pageable = PageRequest.of(
                page,
                size,
                Sort.by(
                        Sort.Direction.ASC,
                        "recordNumber"
                ).and(
                        Sort.by(Sort.Direction.ASC, "id")
                )
        );

        return importErrorRepository
                .findAllByJobId(jobId, pageable)
                .map(error -> new ImportErrorResponse(
                        error.getId(),
                        error.getRecordNumber(),
                        error.getColumnName(),
                        error.getRejectedValue(),
                        error.getErrorMessage(),
                        error.getCreatedAt()
                ));
    }

    private ImportJob findTenantJob(
            Long tenantId,
            Long jobId
    ) {

        return importJobRepository.findByIdAndTenantId(jobId, tenantId)
                .orElseThrow(() -> new EntityNotFoundException(
                        "Import job not found"
                ));
    }

    private ImportHistoryResponse toHistoryResponse(ImportJob job) {
        long total = safeLong(job.getTotalRecords());
        long processed = safeLong(job.getProcessedRecords());
        long unprocessed = Math.max(0L, total - processed);

        return new ImportHistoryResponse(
                job.getId(),
                job.getOriginalFileName(),
                job.getStatus(),
                Boolean.TRUE.equals(job.getDryRun()),
                Boolean.TRUE.equals(job.getCancelRequested()),
                total,
                processed,
                safeLong(job.getCreatedRecords()),
                safeLong(job.getFailedRecords()),
                unprocessed,
                job.getCreatedAt(),
                job.getCompletedAt(),
                job.getCancelledAt()
        );
    }

    private ImportJobDetailsResponse toJobDetailsResponse(
            ImportJob job
    ) {
        long total = safeLong(job.getTotalRecords());
        long processed = safeLong(job.getProcessedRecords());
        long unprocessed = Math.max(0L, total - processed);

        return new ImportJobDetailsResponse(
                job.getId(),
                job.getOriginalFileName(),
                job.getStatus(),
                Boolean.TRUE.equals(job.getDryRun()),
                Boolean.TRUE.equals(job.getCancelRequested()),
                total,
                processed,
                safeLong(job.getCreatedRecords()),
                safeLong(job.getFailedRecords()),
                unprocessed,
                job.getFailureReason(),
                job.getAttemptCount(),
                job.getCreatedAt(),
                job.getStartedAt(),
                job.getCompletedAt(),
                job.getCancelledAt(),
                job.getCancelledBy(),
                job.getCancellationReason()
        );
    }

    private long safeLong(Long value) {
        return value == null ? 0L : value;
    }

    @Transactional(readOnly = true)
    public void validateImportErrorsExport(
            Long tenantId,
            Long jobId
    ) {

        if (tenantId == null || jobId == null) {
            throw new IllegalArgumentException(
                    "Tenant ID and job ID are required"
            );
        }

        findTenantJob(tenantId, jobId);
    }

    public void writeImportErrorsCsv(
            Long jobId,
            OutputStream outputStream
    ) throws IOException {

        importErrorCsvExportService.writeErrors(
                jobId,
                outputStream
        );
    }
}


package com.crm.importapi.service;

import com.crm.importapi.entity.*;
import com.crm.importapi.enums.ImportStatus;
import com.crm.importapi.repository.*;
import com.crm.importapi.storage.StoredFile;

import jakarta.persistence.EntityNotFoundException;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDateTime;
import java.util.Map;

@Service
public class ImportJobPersistenceService {

    private final ImportJobRepository importJobRepository;
    private final ImportOutboxRepository importOutboxRepository;
    private final TenantRepository tenantRepository;
    private final AppUserRepository appUserRepository;
    private final ColumnMappingRepository mappingRepository;
    private final ImportIdempotencyRepository idempotencyRepository;
    private final ObjectMapper objectMapper;

    public ImportJobPersistenceService(
            ImportJobRepository importJobRepository,
            ImportOutboxRepository importOutboxRepository,
            TenantRepository tenantRepository,
            AppUserRepository appUserRepository,
            ColumnMappingRepository mappingRepository,
            ImportIdempotencyRepository idempotencyRepository,
            ObjectMapper objectMapper
    ) {
        this.importJobRepository = importJobRepository;
        this.importOutboxRepository = importOutboxRepository;
        this.tenantRepository = tenantRepository;
        this.appUserRepository = appUserRepository;
        this.mappingRepository = mappingRepository;
        this.idempotencyRepository = idempotencyRepository;
        this.objectMapper = objectMapper;
    }

    @Transactional(readOnly = true)
    public void validateMappingForTenant(Long tenantId, Long mappingId) {
        if (tenantId == null || mappingId == null) {
            throw new IllegalArgumentException("Tenant ID and mapping ID are required");
        }

        ColumnMapping mapping = mappingRepository.findByIdAndTenantId(mappingId, tenantId)
                .orElseThrow(() -> new EntityNotFoundException("Mapping not found"));

        if (Boolean.TRUE.equals(mapping.getDeleted())) {
            throw new EntityNotFoundException("Mapping not found");
        }
    }

    @Transactional
    public ImportJob createImportJob(
            Long tenantId,
            Long userId,
            Long mappingId,
            StoredFile storedFile,
            Boolean dryRun,
            String idempotencyKey,
            String requestHash
    ) {
        return createImportJob(
                tenantId,
                userId,
                mappingId,
                storedFile,
                dryRun,
                idempotencyKey,
                requestHash,
                0L
        );
    }

    @Transactional
    public ImportJob createImportJob(
            Long tenantId,
            Long userId,
            Long mappingId,
            StoredFile storedFile,
            Boolean dryRun,
            String idempotencyKey,
            String requestHash,
            long totalRecords
    ) {

        // 1. Find and validate the tenant.
        Tenant tenant = tenantRepository.findById(tenantId)
                .orElseThrow(() ->
                        new EntityNotFoundException("Tenant not found"));

        // 2. Find and validate the user.
        AppUser user = appUserRepository.findById(userId)
                .orElseThrow(() ->
                        new EntityNotFoundException("User not found"));

        if (user.getTenant() == null ||
                !user.getTenant().getId().equals(tenantId)) {

            throw new IllegalArgumentException(
                    "User does not belong to this tenant"
            );
        }

        // 3. Find a mapping belonging to this tenant.
        ColumnMapping mapping = mappingRepository
                .findByIdAndTenantId(mappingId, tenantId)
                .orElseThrow(() ->
                        new EntityNotFoundException("Mapping not found"));

        if (Boolean.TRUE.equals(mapping.getDeleted())) {
            throw new EntityNotFoundException("Mapping not found");
        }

        // 4. Create the import job.
        ImportJob job = new ImportJob();

        job.setTenant(tenant);
        job.setCreatedBy(user);
        job.setMapping(mapping);

        // Preserve the mapping rules used for this import.
        job.setMappingSnapshot(mapping.getMappingRules());

        // Store CSV file metadata.
        job.setOriginalFileName(storedFile.originalFileName());
        job.setStorageKey(storedFile.storageKey());
        job.setFileSizeBytes(storedFile.fileSizeBytes());
        job.setFileSha256(storedFile.sha256());

        job.setStatus(ImportStatus.QUEUED);
        job.setDryRun(Boolean.TRUE.equals(dryRun));

        job.setTotalRecords(Math.max(0L, totalRecords));
        job.setProcessedRecords(0L);
        job.setCreatedRecords(0L);
        job.setFailedRecords(0L);

        ImportJob savedJob = importJobRepository.save(job);

        // 5. Create the outbox event in the same transaction.
        ImportOutbox outbox = new ImportOutbox();

        outbox.setEventType("IMPORT_REQUESTED");
        outbox.setAggregateId(savedJob.getId());

        try {
            outbox.setPayload(
                    objectMapper.writeValueAsString(
                            Map.of("jobId", savedJob.getId())
                    )
            );
        } catch (JacksonException exception) {
            throw new IllegalStateException(
                    "Unable to create import outbox payload",
                    exception
            );
        }

        outbox.setStatus("PENDING");
        outbox.setAttemptCount(0);
        outbox.setNextAttemptAt(LocalDateTime.now());

        importOutboxRepository.save(outbox);

        // 6. Save the idempotency record when a key is supplied.
        if (idempotencyKey != null) {

            ImportIdempotency idempotency = new ImportIdempotency();

            idempotency.setTenant(tenant);
            idempotency.setIdempotencyKey(idempotencyKey);
            idempotency.setRequestHash(requestHash);
            idempotency.setJob(savedJob);

            // Flush immediately so concurrent duplicate keys
            // are detected by the database unique constraint.
            idempotencyRepository.saveAndFlush(idempotency);
        }

        return savedJob;
    }
}

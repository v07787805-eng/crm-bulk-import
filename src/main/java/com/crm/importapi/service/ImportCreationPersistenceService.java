
package com.crm.importapi.service;

import com.crm.importapi.dto.ImportAcceptedResponse;
import com.crm.importapi.entity.AppUser;
import com.crm.importapi.entity.ColumnMapping;
import com.crm.importapi.entity.ImportJob;
import com.crm.importapi.entity.ImportOutbox;
import com.crm.importapi.entity.Tenant;
import com.crm.importapi.enums.ImportStatus;
import com.crm.importapi.repository.AppUserRepository;
import com.crm.importapi.repository.ColumnMappingRepository;
import com.crm.importapi.repository.ImportJobRepository;
import com.crm.importapi.repository.ImportOutboxRepository;
import com.crm.importapi.repository.TenantRepository;
import com.crm.importapi.storage.StoredFile;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ImportCreationPersistenceService {

    private final TenantRepository tenantRepository;
    private final AppUserRepository appUserRepository;
    private final ColumnMappingRepository columnMappingRepository;
    private final ImportJobRepository importJobRepository;
    private final ImportOutboxRepository importOutboxRepository;

    public ImportCreationPersistenceService(
            TenantRepository tenantRepository,
            AppUserRepository appUserRepository,
            ColumnMappingRepository columnMappingRepository,
            ImportJobRepository importJobRepository,
            ImportOutboxRepository importOutboxRepository
    ) {
        this.tenantRepository = tenantRepository;
        this.appUserRepository = appUserRepository;
        this.columnMappingRepository = columnMappingRepository;
        this.importJobRepository = importJobRepository;
        this.importOutboxRepository = importOutboxRepository;
    }

    @Transactional(readOnly = true)
    public String getMappingSnapshot(
            Long tenantId,
            Long userId,
            Long mappingId
    ) {
        Tenant tenant = tenantRepository.findById(tenantId)
                .orElseThrow(() ->
                        new IllegalArgumentException("Tenant not found.")
                );

        AppUser user = appUserRepository.findById(userId)
                .orElseThrow(() ->
                        new IllegalArgumentException("User not found.")
                );

        if (!user.getTenant().getId().equals(tenant.getId())) {
            throw new IllegalArgumentException(
                    "User does not belong to this tenant."
            );
        }

        ColumnMapping mapping = columnMappingRepository
                .findByIdAndTenantId(mappingId, tenantId)
                .orElseThrow(() ->
                        new IllegalArgumentException(
                                "Mapping not found for this tenant."
                        )
                );

        if (mapping.getMappingRules() == null
                || mapping.getMappingRules().isBlank()) {
            throw new IllegalArgumentException(
                    "Mapping rules cannot be empty."
            );
        }

        return mapping.getMappingRules();
    }

    @Transactional
    public ImportAcceptedResponse persistImport(
            Long tenantId,
            Long userId,
            Long mappingId,
            String mappingSnapshot,
            StoredFile storedFile,
            boolean dryRun
    ) {
        Tenant tenant = tenantRepository.findById(tenantId)
                .orElseThrow(() ->
                        new IllegalArgumentException("Tenant not found.")
                );

        AppUser user = appUserRepository.findById(userId)
                .orElseThrow(() ->
                        new IllegalArgumentException("User not found.")
                );

        if (!user.getTenant().getId().equals(tenant.getId())) {
            throw new IllegalArgumentException(
                    "User does not belong to this tenant."
            );
        }

        ColumnMapping mapping = columnMappingRepository
                .findByIdAndTenantId(mappingId, tenantId)
                .orElseThrow(() ->
                        new IllegalArgumentException(
                                "Mapping not found for this tenant."
                        )
                );

        ImportJob job = new ImportJob();

        job.setTenant(tenant);
        job.setCreatedBy(user);
        job.setMapping(mapping);
        job.setMappingSnapshot(mappingSnapshot);

        job.setOriginalFileName(storedFile.originalFileName());
        job.setStorageKey(storedFile.storageKey());
        job.setFileSizeBytes(storedFile.fileSizeBytes());
        job.setFileSha256(storedFile.sha256());

        job.setStatus(ImportStatus.QUEUED);
        job.setDryRun(dryRun);

        ImportJob savedJob = importJobRepository.save(job);

        ImportOutbox outbox = new ImportOutbox();

        outbox.setEventType("IMPORT_REQUESTED");
        outbox.setAggregateId(savedJob.getId());
        outbox.setPayload(
                "{\"jobId\":" + savedJob.getId() + "}"
        );
        outbox.setStatus("PENDING");

        importOutboxRepository.save(outbox);

        return new ImportAcceptedResponse(
                savedJob.getId(),
                savedJob.getStatus(),
                "Import accepted and queued for processing."
        );
    }
}

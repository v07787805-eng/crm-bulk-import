
package com.crm.importapi.service;

import com.crm.importapi.dto.ImportAcceptedResponse;
import com.crm.importapi.storage.FileStorageService;
import com.crm.importapi.storage.StoredFile;
import com.crm.importapi.validation.CsvUploadValidator;

import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;

@Service
public class ImportCreationService {

    private final CsvUploadValidator csvUploadValidator;
    private final FileStorageService fileStorageService;
    private final ImportCreationPersistenceService persistenceService;

    public ImportCreationService(
            CsvUploadValidator csvUploadValidator,
            FileStorageService fileStorageService,
            ImportCreationPersistenceService persistenceService
    ) {
        this.csvUploadValidator = csvUploadValidator;
        this.fileStorageService = fileStorageService;
        this.persistenceService = persistenceService;
    }

    public ImportAcceptedResponse createImport(
            MultipartFile file,
            Long tenantId,
            Long userId,
            Long mappingId,
            boolean dryRun
    ) {
        csvUploadValidator.validate(file);

        // Validate ownership and capture an immutable mapping snapshot.
        String mappingSnapshot = persistenceService.getMappingSnapshot(
                tenantId,
                userId,
                mappingId
        );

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
                    "Unable to read the uploaded CSV file.",
                    exception
            );
        }

        try {
            return persistenceService.persistImport(
                    tenantId,
                    userId,
                    mappingId,
                    mappingSnapshot,
                    storedFile,
                    dryRun
            );

        } catch (RuntimeException exception) {

            // Database persistence failed. Attempt to remove
            // the file that was already uploaded.
            try {
                fileStorageService.delete(storedFile.storageKey());
            } catch (RuntimeException cleanupException) {
                exception.addSuppressed(cleanupException);
            }

            throw exception;
        }
    }
}

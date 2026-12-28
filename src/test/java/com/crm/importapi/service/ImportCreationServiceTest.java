
package com.crm.importapi.service;

import com.crm.importapi.dto.ImportAcceptedResponse;
import com.crm.importapi.storage.FileStorageService;
import com.crm.importapi.storage.StoredFile;
import com.crm.importapi.validation.CsvUploadValidator;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ImportCreationServiceTest {

    private CsvUploadValidator csvUploadValidator;
    private FileStorageService fileStorageService;
    private ImportCreationPersistenceService persistenceService;

    private ImportCreationService importCreationService;

    private static final Long TENANT_ID = 1L;
    private static final Long USER_ID = 2L;
    private static final Long MAPPING_ID = 3L;

    private static final String MAPPING_SNAPSHOT =
            "{\"externalRef\":\"Customer ID\",\"fullName\":\"Name\",\"email\":\"Email\"}";

    private StoredFile storedFile;
    private ImportAcceptedResponse acceptedResponse;

    @BeforeEach
    void setUp() {
        csvUploadValidator = mock(CsvUploadValidator.class);
        fileStorageService = mock(FileStorageService.class);
        persistenceService = mock(ImportCreationPersistenceService.class);

        importCreationService = new ImportCreationService(
                csvUploadValidator,
                fileStorageService,
                persistenceService
        );

        storedFile = new StoredFile(
                "imports/test.csv",
                "test.csv",
                100L,
                "test-sha256"
        );

        acceptedResponse = mock(ImportAcceptedResponse.class);
    }

    @Test
    void shouldCreateImportSuccessfully() throws Exception {
        MultipartFile file = mock(MultipartFile.class);
        InputStream inputStream =
                new ByteArrayInputStream("customer data".getBytes());

        when(persistenceService.getMappingSnapshot(
                TENANT_ID, USER_ID, MAPPING_ID
        )).thenReturn(MAPPING_SNAPSHOT);

        when(file.getInputStream()).thenReturn(inputStream);
        when(file.getOriginalFilename()).thenReturn("customers.csv");
        when(file.getContentType()).thenReturn("text/csv");
        when(file.getSize()).thenReturn(100L);

        when(fileStorageService.upload(
                any(InputStream.class),
                eq("customers.csv"),
                eq("text/csv"),
                eq(100L)
        )).thenReturn(storedFile);

        when(persistenceService.persistImport(
                TENANT_ID,
                USER_ID,
                MAPPING_ID,
                MAPPING_SNAPSHOT,
                storedFile,
                false
        )).thenReturn(acceptedResponse);

        ImportAcceptedResponse result =
                importCreationService.createImport(
                        file,
                        TENANT_ID,
                        USER_ID,
                        MAPPING_ID,
                        false
                );

        assertSame(acceptedResponse, result);

        verify(csvUploadValidator).validate(file);

        verify(persistenceService).getMappingSnapshot(
                TENANT_ID, USER_ID, MAPPING_ID
        );

        verify(fileStorageService).upload(
                any(InputStream.class),
                eq("customers.csv"),
                eq("text/csv"),
                eq(100L)
        );

        verify(persistenceService).persistImport(
                TENANT_ID,
                USER_ID,
                MAPPING_ID,
                MAPPING_SNAPSHOT,
                storedFile,
                false
        );

        verify(fileStorageService, never()).delete(anyString());
    }

    @Test
    void shouldCreateDryRunImportSuccessfully() throws Exception {
        MultipartFile file = mock(MultipartFile.class);

        when(persistenceService.getMappingSnapshot(
                TENANT_ID, USER_ID, MAPPING_ID
        )).thenReturn(MAPPING_SNAPSHOT);

        when(file.getInputStream())
                .thenReturn(new ByteArrayInputStream(new byte[0]));

        when(fileStorageService.upload(
                any(InputStream.class),
                isNull(),
                isNull(),
                eq(0L)
        )).thenReturn(storedFile);

        when(persistenceService.persistImport(
                TENANT_ID,
                USER_ID,
                MAPPING_ID,
                MAPPING_SNAPSHOT,
                storedFile,
                true
        )).thenReturn(acceptedResponse);

        ImportAcceptedResponse result =
                importCreationService.createImport(
                        file,
                        TENANT_ID,
                        USER_ID,
                        MAPPING_ID,
                        true
                );

        assertSame(acceptedResponse, result);

        verify(persistenceService).persistImport(
                TENANT_ID,
                USER_ID,
                MAPPING_ID,
                MAPPING_SNAPSHOT,
                storedFile,
                true
        );
    }

    @Test
    void shouldStopWhenCsvValidationFails() {
        MultipartFile file = mock(MultipartFile.class);

        doThrow(new IllegalArgumentException("Invalid CSV"))
                .when(csvUploadValidator).validate(file);

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> importCreationService.createImport(
                        file,
                        TENANT_ID,
                        USER_ID,
                        MAPPING_ID,
                        false
                )
        );

        assertEquals("Invalid CSV", exception.getMessage());

        verifyNoInteractions(fileStorageService, persistenceService);
    }

    @Test
    void shouldStopWhenMappingSnapshotCannotBeLoaded() {
        MultipartFile file = mock(MultipartFile.class);

        RuntimeException expected =
                new RuntimeException("Mapping not found");

        when(persistenceService.getMappingSnapshot(
                TENANT_ID, USER_ID, MAPPING_ID
        )).thenThrow(expected);

        RuntimeException actual = assertThrows(
                RuntimeException.class,
                () -> importCreationService.createImport(
                        file,
                        TENANT_ID,
                        USER_ID,
                        MAPPING_ID,
                        false
                )
        );

        assertSame(expected, actual);

        verify(csvUploadValidator).validate(file);
        verify(fileStorageService, never()).upload(
                any(InputStream.class),
                any(),
                any(),
                anyLong()
        );
    }

    @Test
    void shouldWrapIOExceptionWhenReadingUploadedFile() throws Exception {
        MultipartFile file = mock(MultipartFile.class);

        IOException expected =
                new IOException("Unable to read file");

        when(persistenceService.getMappingSnapshot(
                TENANT_ID, USER_ID, MAPPING_ID
        )).thenReturn(MAPPING_SNAPSHOT);

        when(file.getInputStream()).thenThrow(expected);

        IllegalStateException actual = assertThrows(
                IllegalStateException.class,
                () -> importCreationService.createImport(
                        file,
                        TENANT_ID,
                        USER_ID,
                        MAPPING_ID,
                        false
                )
        );

        assertEquals(
                "Unable to read the uploaded CSV file.",
                actual.getMessage()
        );

        assertSame(expected, actual.getCause());

        verify(fileStorageService, never()).delete(anyString());
        verifyNoInteractionsAfterUploadNotReached();
    }

    @Test
    void shouldDeleteUploadedFileWhenPersistenceFails() throws Exception {
        MultipartFile file = mock(MultipartFile.class);

        RuntimeException expected =
                new RuntimeException("Database persistence failed");

        when(persistenceService.getMappingSnapshot(
                TENANT_ID, USER_ID, MAPPING_ID
        )).thenReturn(MAPPING_SNAPSHOT);

        when(file.getInputStream())
                .thenReturn(new ByteArrayInputStream(new byte[0]));

        when(fileStorageService.upload(
                any(InputStream.class),
                any(),
                any(),
                anyLong()
        )).thenReturn(storedFile);

        when(persistenceService.persistImport(
                TENANT_ID,
                USER_ID,
                MAPPING_ID,
                MAPPING_SNAPSHOT,
                storedFile,
                false
        )).thenThrow(expected);

        RuntimeException actual = assertThrows(
                RuntimeException.class,
                () -> importCreationService.createImport(
                        file,
                        TENANT_ID,
                        USER_ID,
                        MAPPING_ID,
                        false
                )
        );

        assertSame(expected, actual);

        verify(fileStorageService).delete(storedFile.storageKey());
    }

    @Test
    void shouldPreserveOriginalExceptionWhenFileCleanupFails()
            throws Exception {

        MultipartFile file = mock(MultipartFile.class);

        RuntimeException persistenceException =
                new RuntimeException("Database persistence failed");

        RuntimeException cleanupException =
                new RuntimeException("File cleanup failed");

        when(persistenceService.getMappingSnapshot(
                TENANT_ID, USER_ID, MAPPING_ID
        )).thenReturn(MAPPING_SNAPSHOT);

        when(file.getInputStream())
                .thenReturn(new ByteArrayInputStream(new byte[0]));

        when(fileStorageService.upload(
                any(InputStream.class),
                any(),
                any(),
                anyLong()
        )).thenReturn(storedFile);

        when(persistenceService.persistImport(
                TENANT_ID,
                USER_ID,
                MAPPING_ID,
                MAPPING_SNAPSHOT,
                storedFile,
                false
        )).thenThrow(persistenceException);

        doThrow(cleanupException)
                .when(fileStorageService)
                .delete(storedFile.storageKey());

        RuntimeException actual = assertThrows(
                RuntimeException.class,
                () -> importCreationService.createImport(
                        file,
                        TENANT_ID,
                        USER_ID,
                        MAPPING_ID,
                        false
                )
        );

        assertSame(persistenceException, actual);

        assertEquals(1, actual.getSuppressed().length);
        assertSame(cleanupException, actual.getSuppressed()[0]);

        verify(fileStorageService).delete(storedFile.storageKey());
    }

    private void verifyNoInteractionsAfterUploadNotReached() {
        verifyNoInteractions(fileStorageService);
        verify(persistenceService).getMappingSnapshot(
                TENANT_ID, USER_ID, MAPPING_ID
        );
    }
}

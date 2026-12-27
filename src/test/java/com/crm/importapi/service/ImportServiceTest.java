
package com.crm.importapi.service;

import com.crm.importapi.dto.CreateImportResponse;
import com.crm.importapi.dto.ImportErrorResponse;
import com.crm.importapi.dto.ImportHistoryResponse;
import com.crm.importapi.dto.ImportJobDetailsResponse;
import com.crm.importapi.entity.ImportError;
import com.crm.importapi.entity.ImportJob;
import com.crm.importapi.enums.ImportStatus;
import com.crm.importapi.repository.ImportErrorRepository;
import com.crm.importapi.repository.ImportIdempotencyRepository;
import com.crm.importapi.repository.ImportJobRepository;
import com.crm.importapi.storage.FileStorageService;
import com.crm.importapi.storage.StoredFile;
import com.crm.importapi.validation.CsvEncodingValidator;
import com.crm.importapi.validation.CsvFileValidator;
import jakarta.persistence.EntityNotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ImportServiceTest {

    @Mock
    private ImportErrorCsvExportService importErrorCsvExportService;

    @Mock
    private FileStorageService fileStorageService;

    @Mock
    private CsvFileValidator csvFileValidator;

    @Mock
    private CsvEncodingValidator csvEncodingValidator;

    @Mock
    private ImportJobPersistenceService persistenceService;

    @Mock
    private ImportJobRepository importJobRepository;

    @Mock
    private ImportErrorRepository importErrorRepository;

    @Mock
    private ImportIdempotencyRepository importIdempotencyRepository;

    @Mock
    private StoredFile storedFile;

    @InjectMocks
    private ImportService importService;

    private MockMultipartFile file;

    private static final Long TENANT_ID = 4L;
    private static final Long USER_ID = 5L;
    private static final Long JOB_ID = 8L;
    private static final Long MAPPING_ID = 4L;

    @BeforeEach
    void setUp() {
        file = new MockMultipartFile(
                "file",
                "customers.csv",
                "text/csv",
                "external_ref,full_name,email\nC001,John,john@example.com"
                        .getBytes()
        );
    }

    // --------------------------------------------------
    // 1. CREATE IMPORT TESTS
    // --------------------------------------------------

    @Test
    void shouldCreateImportSuccessfully() {

        ImportJob job = mock(ImportJob.class);

        when(fileStorageService.upload(
                any(),
                eq("customers.csv"),
                eq("text/csv"),
                eq((long) file.getSize())
        )).thenReturn(storedFile);

        when(persistenceService.createImportJob(
                eq(TENANT_ID),
                eq(USER_ID),
                eq(MAPPING_ID),
                eq(storedFile),
                eq(false),
                isNull(),
                anyString(),
                eq(1L)
        )).thenReturn(job);

        when(job.getId()).thenReturn(JOB_ID);
        when(job.getStatus()).thenReturn(ImportStatus.QUEUED);
        when(job.getDryRun()).thenReturn(false);

        CreateImportResponse response =
                importService.createImport(
                        TENANT_ID,
                        USER_ID,
                        file,
                        MAPPING_ID,
                        false,
                        null
                );

        assertEquals(JOB_ID, response.jobId());
        assertEquals(ImportStatus.QUEUED, response.status());
        assertFalse(response.dryRun());

        verify(csvFileValidator).validate(file);
        verify(csvEncodingValidator).validateUtf8(file);

        verify(persistenceService).createImportJob(
                eq(TENANT_ID),
                eq(USER_ID),
                eq(MAPPING_ID),
                eq(storedFile),
                eq(false),
                isNull(),
                anyString(),
                eq(1L)
        );

        verify(fileStorageService, never()).delete(anyString());
    }

    @Test
    void shouldCreateDryRunImportSuccessfully() {

        ImportJob job = mock(ImportJob.class);

        when(fileStorageService.upload(
                any(),
                anyString(),
                anyString(),
                anyLong()
        )).thenReturn(storedFile);

        when(persistenceService.createImportJob(
                eq(TENANT_ID),
                eq(USER_ID),
                eq(MAPPING_ID),
                eq(storedFile),
                eq(true),
                isNull(),
                anyString(),
                eq(1L)
        )).thenReturn(job);

        when(job.getId()).thenReturn(JOB_ID);
        when(job.getStatus()).thenReturn(ImportStatus.QUEUED);
        when(job.getDryRun()).thenReturn(true);

        CreateImportResponse response =
                importService.createImport(
                        TENANT_ID,
                        USER_ID,
                        file,
                        MAPPING_ID,
                        true,
                        null
                );

        assertTrue(response.dryRun());
        assertEquals(JOB_ID, response.jobId());
    }

    @Test
    void shouldStopWhenCsvValidationFails() {

        doThrow(new IllegalArgumentException("Invalid CSV file"))
                .when(csvFileValidator).validate(file);

        assertThrows(
                IllegalArgumentException.class,
                () -> importService.createImport(
                        TENANT_ID,
                        USER_ID,
                        file,
                        MAPPING_ID,
                        false,
                        null
                )
        );

        verifyNoInteractions(fileStorageService);
        verifyNoInteractions(persistenceService);
    }

    @Test
    void shouldStopWhenUtf8ValidationFails() {

        doThrow(new IllegalArgumentException("Invalid UTF-8 encoding"))
                .when(csvEncodingValidator).validateUtf8(file);

        assertThrows(
                IllegalArgumentException.class,
                () -> importService.createImport(
                        TENANT_ID,
                        USER_ID,
                        file,
                        MAPPING_ID,
                        false,
                        null
                )
        );

        verifyNoInteractions(fileStorageService);
        verifyNoInteractions(persistenceService);
    }

    @Test
    void shouldThrowIllegalStateWhenUploadedFileCannotBeRead()
            throws IOException {

        MultipartFile unreadableFile = mock(MultipartFile.class);

        when(unreadableFile.getInputStream())
                .thenThrow(new IOException("File read failed"));

        assertThrows(
                IllegalStateException.class,
                () -> importService.createImport(
                        TENANT_ID,
                        USER_ID,
                        unreadableFile,
                        MAPPING_ID,
                        false,
                        null
                )
        );

        verifyNoInteractions(persistenceService);
    }

    @Test
    void shouldDeleteUploadedFileWhenJobCreationFails() {

        when(storedFile.storageKey())
                .thenReturn("imports/test-file.csv");

        when(fileStorageService.upload(
                any(),
                anyString(),
                anyString(),
                anyLong()
        )).thenReturn(storedFile);

        when(persistenceService.createImportJob(
                eq(TENANT_ID),
                eq(USER_ID),
                eq(MAPPING_ID),
                eq(storedFile),
                eq(false),
                isNull(),
                anyString(),
                eq(1L)
        )).thenThrow(new IllegalStateException("Database failure"));

        assertThrows(
                IllegalStateException.class,
                () -> importService.createImport(
                        TENANT_ID,
                        USER_ID,
                        file,
                        MAPPING_ID,
                        false,
                        null
                )
        );

        verify(fileStorageService).delete("imports/test-file.csv");
    }

    @Test
    void shouldCountCsvRecordsWithQuotedNewlinesAndEmptyData() {
        MockMultipartFile quotedFile = new MockMultipartFile(
                "file",
                "quoted.csv",
                "text/csv",
                "external_ref,full_name,email\nC001,\"John\nDoe\",john@example.com\nC002,Jane,jane@example.com\n"
                        .getBytes()
        );
        ImportJob job = mock(ImportJob.class);
        when(job.getId()).thenReturn(JOB_ID);
        when(job.getStatus()).thenReturn(ImportStatus.QUEUED);
        when(job.getDryRun()).thenReturn(true);
        when(fileStorageService.upload(any(), anyString(), anyString(), anyLong()))
                .thenReturn(storedFile);
        when(persistenceService.createImportJob(
                eq(TENANT_ID), eq(USER_ID), eq(MAPPING_ID), eq(storedFile),
                eq(true), isNull(), anyString(), eq(2L)
        )).thenReturn(job);

        importService.createImport(TENANT_ID, USER_ID, quotedFile, MAPPING_ID, true, null);
        verify(persistenceService).createImportJob(
                eq(TENANT_ID), eq(USER_ID), eq(MAPPING_ID), eq(storedFile),
                eq(true), isNull(), anyString(), eq(2L)
        );

        MockMultipartFile headerOnlyFile = new MockMultipartFile(
                "file",
                "empty-data.csv",
                "text/csv",
                "external_ref,full_name,email\n".getBytes()
        );
        when(persistenceService.createImportJob(
                eq(TENANT_ID), eq(USER_ID), eq(MAPPING_ID), eq(storedFile),
                eq(true), isNull(), anyString(), eq(0L)
        )).thenReturn(job);

        importService.createImport(TENANT_ID, USER_ID, headerOnlyFile, MAPPING_ID, true, null);
        verify(persistenceService).createImportJob(
                eq(TENANT_ID), eq(USER_ID), eq(MAPPING_ID), eq(storedFile),
                eq(true), isNull(), anyString(), eq(0L)
        );
    }

    // --------------------------------------------------
    // 2. IMPORT HISTORY TESTS
    // --------------------------------------------------

    @Test
    void shouldReturnImportHistory() {

        ImportJob job = mock(ImportJob.class);

        LocalDateTime createdAt = LocalDateTime.now();

        when(job.getId()).thenReturn(JOB_ID);
        when(job.getOriginalFileName()).thenReturn("customers.csv");
        when(job.getStatus()).thenReturn(ImportStatus.COMPLETED);
        when(job.getDryRun()).thenReturn(false);
        when(job.getTotalRecords()).thenReturn(100L);
        when(job.getProcessedRecords()).thenReturn(100L);
        when(job.getCreatedRecords()).thenReturn(95L);
        when(job.getFailedRecords()).thenReturn(5L);
        when(job.getCreatedAt()).thenReturn(createdAt);
        when(job.getCompletedAt()).thenReturn(createdAt);

        Page<ImportJob> jobs =
                new PageImpl<>(List.of(job));

        when(importJobRepository.findImportHistory(
                eq(TENANT_ID),
                eq(ImportStatus.COMPLETED),
                isNull(),
                isNull(),
                any(Pageable.class)
        )).thenReturn(jobs);

        Page<ImportHistoryResponse> response =
                importService.getImportHistory(
                        TENANT_ID,
                        ImportStatus.COMPLETED,
                        null,
                        null,
                        0,
                        20
                );

        assertEquals(1, response.getTotalElements());

        ImportHistoryResponse history =
                response.getContent().getFirst();

        assertEquals(JOB_ID, history.jobId());
        assertEquals("customers.csv", history.originalFileName());
        assertEquals(ImportStatus.COMPLETED, history.status());
        assertEquals(100L, history.totalRecords());
        assertEquals(95L, history.createdRecords());
        assertEquals(5L, history.failedRecords());

        verify(importJobRepository).findImportHistory(
                eq(TENANT_ID),
                eq(ImportStatus.COMPLETED),
                isNull(),
                isNull(),
                any(Pageable.class)
        );
    }

    @Test
    void shouldRejectNegativeHistoryPage() {

        assertThrows(
                IllegalArgumentException.class,
                () -> importService.getImportHistory(
                        TENANT_ID, null, null, null, -1, 20
                )
        );

        verifyNoInteractions(importJobRepository);
    }

    @Test
    void shouldRejectInvalidHistoryPageSize() {

        assertThrows(
                IllegalArgumentException.class,
                () -> importService.getImportHistory(
                        TENANT_ID, null, null, null, 0, 101
                )
        );

        verifyNoInteractions(importJobRepository);
    }

    @Test
    void shouldRejectInvalidHistoryDateRange() {

        LocalDateTime fromDate =
                LocalDateTime.of(2026, 12, 26, 12, 0);

        LocalDateTime toDate =
                LocalDateTime.of(2026, 12, 25, 12, 0);

        assertThrows(
                IllegalArgumentException.class,
                () -> importService.getImportHistory(
                        TENANT_ID,
                        null,
                        fromDate,
                        toDate,
                        0,
                        20
                )
        );

        verifyNoInteractions(importJobRepository);
    }

    // --------------------------------------------------
    // 3. IMPORT JOB DETAILS TESTS
    // --------------------------------------------------

    @Test
    void shouldReturnImportJobDetails() {

        ImportJob job = createTenantJob();

        LocalDateTime createdAt = LocalDateTime.now();

        when(job.getId()).thenReturn(JOB_ID);
        when(job.getOriginalFileName()).thenReturn("customers.csv");
        when(job.getStatus()).thenReturn(ImportStatus.COMPLETED);
        when(job.getDryRun()).thenReturn(false);
        when(job.getTotalRecords()).thenReturn(100L);
        when(job.getProcessedRecords()).thenReturn(100L);
        when(job.getCreatedRecords()).thenReturn(95L);
        when(job.getFailedRecords()).thenReturn(5L);
        when(job.getFailureReason()).thenReturn(null);
        when(job.getAttemptCount()).thenReturn(1);
        when(job.getCreatedAt()).thenReturn(createdAt);
        when(job.getStartedAt()).thenReturn(createdAt);
        when(job.getCompletedAt()).thenReturn(createdAt);

        when(importJobRepository.findByIdAndTenantId(JOB_ID, TENANT_ID))
                .thenReturn(Optional.of(job));

        ImportJobDetailsResponse response =
                importService.getImportJobDetails(
                        TENANT_ID,
                        JOB_ID
                );

        assertEquals(JOB_ID, response.jobId());
        assertEquals(ImportStatus.COMPLETED, response.status());
        assertEquals(100L, response.processedRecords());
        assertEquals(95L, response.createdRecords());
        assertEquals(5L, response.failedRecords());
        assertEquals(1, response.attemptCount());
    }

    @Test
    void shouldRejectAccessToAnotherTenantsJob() {

        when(importJobRepository.findByIdAndTenantId(JOB_ID, TENANT_ID))
                .thenReturn(Optional.empty());

        assertThrows(
                EntityNotFoundException.class,
                () -> importService.getImportJobDetails(
                        TENANT_ID,
                        JOB_ID
                )
        );
    }

    @Test
    void shouldThrowWhenImportJobDoesNotExist() {

        when(importJobRepository.findByIdAndTenantId(JOB_ID, TENANT_ID))
                .thenReturn(Optional.empty());

        assertThrows(
                EntityNotFoundException.class,
                () -> importService.getImportJobDetails(
                        TENANT_ID,
                        JOB_ID
                )
        );
    }

    // --------------------------------------------------
    // 4. IMPORT ERROR TESTS
    // --------------------------------------------------

    @Test
    void shouldReturnPaginatedImportErrors() {

        ImportJob job = createTenantJob();

        ImportError error = mock(ImportError.class);

        LocalDateTime createdAt = LocalDateTime.now();

        when(error.getId()).thenReturn(11L);
        when(error.getRecordNumber()).thenReturn(4L);
        when(error.getColumnName()).thenReturn("email");
        when(error.getRejectedValue()).thenReturn("invalid-email");
        when(error.getErrorMessage()).thenReturn("Invalid email address");
        when(error.getCreatedAt()).thenReturn(createdAt);

        when(importJobRepository.findByIdAndTenantId(JOB_ID, TENANT_ID))
                .thenReturn(Optional.of(job));

        when(importErrorRepository.findAllByJobId(
                eq(JOB_ID),
                any(Pageable.class)
        )).thenReturn(new PageImpl<>(List.of(error)));

        Page<ImportErrorResponse> response =
                importService.getImportErrors(
                        TENANT_ID,
                        JOB_ID,
                        0,
                        20
                );

        assertEquals(1, response.getTotalElements());

        ImportErrorResponse errorResponse =
                response.getContent().getFirst();

        assertEquals(11L, errorResponse.errorId());
        assertEquals(4L, errorResponse.recordNumber());
        assertEquals("email", errorResponse.columnName());
        assertEquals("Invalid email address", errorResponse.errorMessage());
    }

    @Test
    void shouldRejectInvalidErrorPagination() {

        assertThrows(
                IllegalArgumentException.class,
                () -> importService.getImportErrors(
                        TENANT_ID,
                        JOB_ID,
                        -1,
                        20
                )
        );

        verifyNoInteractions(importJobRepository);
        verifyNoInteractions(importErrorRepository);
    }

    @Test
    void shouldRejectErrorPageSizeAboveLimit() {

        assertThrows(
                IllegalArgumentException.class,
                () -> importService.getImportErrors(
                        TENANT_ID,
                        JOB_ID,
                        0,
                        101
                )
        );

        verifyNoInteractions(importJobRepository);
        verifyNoInteractions(importErrorRepository);
    }

    @Test
    void shouldPreventAnotherTenantFromReadingErrors() {

        when(importJobRepository.findByIdAndTenantId(JOB_ID, TENANT_ID))
                .thenReturn(Optional.empty());

        assertThrows(
                EntityNotFoundException.class,
                () -> importService.getImportErrors(
                        TENANT_ID,
                        JOB_ID,
                        0,
                        20
                )
        );

        verifyNoInteractions(importErrorRepository);
    }

    // --------------------------------------------------
    // 5. CSV EXPORT TESTS
    // --------------------------------------------------

    @Test
    void shouldValidateImportErrorsExport() {

        ImportJob job = createTenantJob();

        when(importJobRepository.findByIdAndTenantId(JOB_ID, TENANT_ID))
                .thenReturn(Optional.of(job));

        assertDoesNotThrow(
                () -> importService.validateImportErrorsExport(
                        TENANT_ID,
                        JOB_ID
                )
        );

        verify(importJobRepository).findByIdAndTenantId(JOB_ID, TENANT_ID);
    }

    @Test
    void shouldPreventAnotherTenantFromExportingErrors() {

        when(importJobRepository.findByIdAndTenantId(JOB_ID, TENANT_ID))
                .thenReturn(Optional.empty());

        assertThrows(
                EntityNotFoundException.class,
                () -> importService.validateImportErrorsExport(
                        TENANT_ID,
                        JOB_ID
                )
        );

        verifyNoInteractions(importErrorCsvExportService);
    }

    @Test
    void shouldRejectCsvExportWhenTenantIdIsNull() {

        assertThrows(
                IllegalArgumentException.class,
                () -> importService.validateImportErrorsExport(null, JOB_ID)
        );

        verifyNoInteractions(importJobRepository);
    }

    @Test
    void shouldRejectCsvExportWhenJobIdIsNull() {

        assertThrows(
                IllegalArgumentException.class,
                () -> importService.validateImportErrorsExport(TENANT_ID, null)
        );

        verifyNoInteractions(importJobRepository);
    }

    // --------------------------------------------------
    // HELPER METHODS
    // --------------------------------------------------

    private ImportJob createTenantJob() {
        return mock(ImportJob.class);
    }
}

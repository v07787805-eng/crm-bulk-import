package com.crm.importapi.service;

import com.crm.importapi.dto.CreateImportResponse;
import com.crm.importapi.dto.ImportJobDetailsResponse;
import com.crm.importapi.entity.ImportIdempotency;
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
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ImportServiceEdgeCasesTest {

    private FileStorageService fileStorageService;
    private CsvFileValidator csvFileValidator;
    private CsvEncodingValidator csvEncodingValidator;
    private ImportJobPersistenceService persistenceService;
    private ImportJobRepository importJobRepository;
    private ImportErrorRepository importErrorRepository;
    private ImportErrorCsvExportService exportService;
    private ImportIdempotencyRepository idempotencyRepository;
    private ImportService importService;

    @BeforeEach
    void setUp() {
        fileStorageService = mock(FileStorageService.class);
        csvFileValidator = mock(CsvFileValidator.class);
        csvEncodingValidator = mock(CsvEncodingValidator.class);
        persistenceService = mock(ImportJobPersistenceService.class);
        importJobRepository = mock(ImportJobRepository.class);
        importErrorRepository = mock(ImportErrorRepository.class);
        exportService = mock(ImportErrorCsvExportService.class);
        idempotencyRepository = mock(ImportIdempotencyRepository.class);

        importService = new ImportService(
                fileStorageService,
                csvFileValidator,
                csvEncodingValidator,
                persistenceService,
                importJobRepository,
                importErrorRepository,
                exportService,
                idempotencyRepository
        );
    }

    private MockMultipartFile sampleCsv() {
        return new MockMultipartFile(
                "file",
                "customers.csv",
                "text/csv",
                "Customer ID,Name,Email\nC1,Alice,a@example.com\n".getBytes(StandardCharsets.UTF_8)
        );
    }

    @Test
    void shouldRejectIdempotencyKeyOver150CharactersAndTreatBlankAsNull() {
        MockMultipartFile file = sampleCsv();
        String longKey = "k".repeat(151);

        ResponseStatusException ex = assertThrows(
                ResponseStatusException.class,
                () -> importService.createImport(1L, 2L, file, 7L, false, longKey)
        );
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());

        ImportJob saved = new ImportJob();
        ReflectionTestUtils.setField(saved, "id", 9L);
        saved.setStatus(ImportStatus.QUEUED);
        saved.setDryRun(false);
        when(fileStorageService.upload(any(), any(), any(), anyLong()))
                .thenReturn(new StoredFile("k", "customers.csv", 10L, "abc"));
        when(persistenceService.createImportJob(eq(1L), eq(2L), eq(7L), any(), eq(false), eq(null), anyString(), eq(1L)))
                .thenReturn(saved);

        CreateImportResponse response = importService.createImport(1L, 2L, file, 7L, false, "   ");
        assertEquals(9L, response.jobId());
    }

    @Test
    void shouldHandleExistingIdempotencyKeyScenarios() {
        MockMultipartFile file = sampleCsv();

        ImportIdempotency mismatched = new ImportIdempotency();
        mismatched.setRequestHash("different-hash");
        when(idempotencyRepository.findByTenantIdAndIdempotencyKey(1L, "k1"))
                .thenReturn(Optional.of(mismatched));

        ResponseStatusException conflictHash = assertThrows(
                ResponseStatusException.class,
                () -> importService.createImport(1L, 2L, file, 7L, false, " k1 ")
        );
        assertEquals(HttpStatus.CONFLICT, conflictHash.getStatusCode());

        // Compute real hash by letting one pass or matching existing via DataIntegrityViolationException
        ImportIdempotency nullJob = new ImportIdempotency();
        nullJob.setJob(null);
        when(fileStorageService.upload(any(), any(), any(), anyLong()))
                .thenReturn(new StoredFile("k", "customers.csv", 10L, "abc"));
        when(persistenceService.createImportJob(any(), any(), any(), any(), any(), eq("k2"), anyString(), anyLong()))
                .thenThrow(new DataIntegrityViolationException("dup"));
        when(idempotencyRepository.findByTenantIdAndIdempotencyKey(1L, "k2"))
                .thenReturn(Optional.empty())
                .thenAnswer(inv -> {
                    // Use the hash generated by createImport? Capture it via persistenceService instead
                    return Optional.empty();
                });

        assertThrows(DataIntegrityViolationException.class,
                () -> importService.createImport(1L, 2L, file, 7L, false, "k2"));
        verify(fileStorageService).delete("k");
    }

    @Test
    void shouldRejectInvalidOrCrossTenantMappingBeforeUploadingToS3() {
        MockMultipartFile file = sampleCsv();
        doThrow(new EntityNotFoundException("Mapping not found"))
                .when(persistenceService).validateMappingForTenant(1L, 999L);

        assertThrows(EntityNotFoundException.class,
                () -> importService.createImport(1L, 2L, file, 999L, false, null));

        verifyNoInteractions(fileStorageService);
    }

    @Test
    void shouldReturnExistingResponseAndDeleteOrphanedFileOnDataIntegrityViolationRace() {
        MockMultipartFile file = sampleCsv();
        when(fileStorageService.upload(any(), any(), any(), anyLong()))
                .thenReturn(new StoredFile("k-race", "customers.csv", 10L, "abc"))
                .thenReturn(new StoredFile("k-diff", "customers.csv", 10L, "abc"))
                .thenReturn(new StoredFile("k-null-job", "customers.csv", 10L, "abc"));

        final String[] capturedHash = new String[1];
        when(persistenceService.createImportJob(any(), any(), any(), any(), any(), eq("k-race"), anyString(), anyLong()))
                .thenAnswer(inv -> {
                    capturedHash[0] = inv.getArgument(6);
                    throw new DataIntegrityViolationException("race");
                });

        ImportJob existingJob = new ImportJob();
        ReflectionTestUtils.setField(existingJob, "id", 77L);
        existingJob.setStatus(ImportStatus.QUEUED);
        existingJob.setDryRun(true);

        when(idempotencyRepository.findByTenantIdAndIdempotencyKey(1L, "k-race"))
                .thenReturn(Optional.empty())
                .thenAnswer(inv -> {
                    ImportIdempotency idem = new ImportIdempotency();
                    idem.setRequestHash(capturedHash[0]);
                    idem.setJob(existingJob);
                    return Optional.of(idem);
                });

        CreateImportResponse response = importService.createImport(1L, 2L, file, 7L, true, "k-race");
        assertEquals(77L, response.jobId());
        verify(fileStorageService).delete("k-race");

        // Same key + different payload during race -> 409 CONFLICT + second uploaded file deleted
        when(idempotencyRepository.findByTenantIdAndIdempotencyKey(1L, "k-diff"))
                .thenReturn(Optional.empty())
                .thenAnswer(inv -> {
                    ImportIdempotency idem = new ImportIdempotency();
                    idem.setRequestHash("different-payload-hash");
                    idem.setJob(existingJob);
                    return Optional.of(idem);
                });
        when(persistenceService.createImportJob(any(), any(), any(), any(), any(), eq("k-diff"), anyString(), anyLong()))
                .thenThrow(new DataIntegrityViolationException("race-diff"));

        ResponseStatusException diffConflict = assertThrows(
                ResponseStatusException.class,
                () -> importService.createImport(1L, 2L, file, 7L, true, "k-diff")
        );
        assertEquals(HttpStatus.CONFLICT, diffConflict.getStatusCode());
        verify(fileStorageService).delete("k-diff");

        // Also test existingJob == null branch -> 409 CONFLICT + second uploaded file deleted
        when(idempotencyRepository.findByTenantIdAndIdempotencyKey(1L, "k-null-job"))
                .thenReturn(Optional.empty())
                .thenAnswer(inv -> {
                    ImportIdempotency idem = new ImportIdempotency();
                    idem.setRequestHash(capturedHash[0]);
                    idem.setJob(null);
                    return Optional.of(idem);
                });
        when(persistenceService.createImportJob(any(), any(), any(), any(), any(), eq("k-null-job"), anyString(), anyLong()))
                .thenThrow(new DataIntegrityViolationException("race2"));

        ResponseStatusException inProgress = assertThrows(
                ResponseStatusException.class,
                () -> importService.createImport(1L, 2L, file, 7L, true, "k-null-job")
        );
        assertEquals(HttpStatus.CONFLICT, inProgress.getStatusCode());
        verify(fileStorageService).delete("k-null-job");
    }

    @Test
    void shouldPreserveResponseOrExceptionWhenOrphanCleanupFailsOnIdempotencyRace() {
        MockMultipartFile file = sampleCsv();
        when(fileStorageService.upload(any(), any(), any(), anyLong()))
                .thenReturn(new StoredFile("k-clean-fail", "customers.csv", 10L, "abc"))
                .thenReturn(new StoredFile("k-conflict-clean-fail", "customers.csv", 10L, "abc"));

        final String[] capturedHash = new String[1];
        when(persistenceService.createImportJob(any(), any(), any(), any(), any(), eq("k-clean-fail"), anyString(), anyLong()))
                .thenAnswer(inv -> {
                    capturedHash[0] = inv.getArgument(6);
                    throw new DataIntegrityViolationException("race");
                });

        ImportJob existingJob = new ImportJob();
        ReflectionTestUtils.setField(existingJob, "id", 88L);
        existingJob.setStatus(ImportStatus.QUEUED);
        existingJob.setDryRun(false);

        when(idempotencyRepository.findByTenantIdAndIdempotencyKey(1L, "k-clean-fail"))
                .thenReturn(Optional.empty())
                .thenAnswer(inv -> {
                    ImportIdempotency idem = new ImportIdempotency();
                    idem.setRequestHash(capturedHash[0]);
                    idem.setJob(existingJob);
                    return Optional.of(idem);
                });
        doThrow(new RuntimeException("s3 delete failed")).when(fileStorageService).delete("k-clean-fail");

        CreateImportResponse response = importService.createImport(1L, 2L, file, 7L, false, "k-clean-fail");
        assertEquals(88L, response.jobId());

        when(idempotencyRepository.findByTenantIdAndIdempotencyKey(1L, "k-conflict-clean-fail"))
                .thenReturn(Optional.empty())
                .thenAnswer(inv -> {
                    ImportIdempotency idem = new ImportIdempotency();
                    idem.setRequestHash("other-hash");
                    idem.setJob(existingJob);
                    return Optional.of(idem);
                });
        when(persistenceService.createImportJob(any(), any(), any(), any(), any(), eq("k-conflict-clean-fail"), anyString(), anyLong()))
                .thenThrow(new DataIntegrityViolationException("race-conflict"));
        doThrow(new RuntimeException("s3 delete failed 2")).when(fileStorageService).delete("k-conflict-clean-fail");

        ResponseStatusException conflict = assertThrows(
                ResponseStatusException.class,
                () -> importService.createImport(1L, 2L, file, 7L, false, "k-conflict-clean-fail")
        );
        assertEquals(HttpStatus.CONFLICT, conflict.getStatusCode());
        assertEquals(1, conflict.getSuppressed().length);
    }

    @Test
    void shouldDeleteStoredFileAndAttachSuppressedExceptionWhenPersistenceFails() {
        MockMultipartFile file = sampleCsv();
        when(fileStorageService.upload(any(), any(), any(), anyLong()))
                .thenReturn(new StoredFile("k-fail", "customers.csv", 10L, "abc"));
        when(persistenceService.createImportJob(any(), any(), any(), any(), any(), eq(null), anyString(), anyLong()))
                .thenThrow(new DataIntegrityViolationException("db fail"))
                .thenThrow(new RuntimeException("runtime fail"));
        doThrow(new RuntimeException("cleanup fail")).when(fileStorageService).delete("k-fail");

        assertThrows(DataIntegrityViolationException.class,
                () -> importService.createImport(1L, 2L, file, 7L, false, null));

        RuntimeException runtimeEx = assertThrows(RuntimeException.class,
                () -> importService.createImport(1L, 2L, file, 7L, false, null));
        assertEquals(1, runtimeEx.getSuppressed().length);
    }

    @Test
    void shouldThrowIllegalStateWhenFileStreamsThrowIOException() throws Exception {
        MultipartFile badCount = mock(MultipartFile.class);
        when(badCount.getInputStream())
                .thenReturn(new ByteArrayInputStream("a\n1\n".getBytes(StandardCharsets.UTF_8)))
                .thenThrow(new IOException("count fail"));
        assertThrows(IllegalStateException.class,
                () -> importService.createImport(1L, 2L, badCount, 7L, false, null));

        MultipartFile badUpload = mock(MultipartFile.class);
        when(badUpload.getInputStream())
                .thenReturn(new ByteArrayInputStream("a\n1\n".getBytes(StandardCharsets.UTF_8)))
                .thenReturn(new ByteArrayInputStream("a\n1\n".getBytes(StandardCharsets.UTF_8)))
                .thenThrow(new IOException("upload fail"));
        assertThrows(IllegalStateException.class,
                () -> importService.createImport(1L, 2L, badUpload, 7L, false, null));
    }

    @Test
    void shouldValidateHistoryAndErrorsPaginationAndDateRanges() {
        assertThrows(IllegalArgumentException.class,
                () -> importService.getImportHistory(1L, null, null, null, -1, 10));
        assertThrows(IllegalArgumentException.class,
                () -> importService.getImportHistory(1L, null, null, null, 0, 0));
        assertThrows(IllegalArgumentException.class,
                () -> importService.getImportHistory(1L, null, null, null, 0, 101));

        LocalDateTime now = LocalDateTime.now();
        assertThrows(IllegalArgumentException.class,
                () -> importService.getImportHistory(1L, null, now.plusDays(1), now, 0, 10));

        when(importJobRepository.findImportHistory(any(), any(), any(), any(), any()))
                .thenReturn(new PageImpl<>(List.of()));

        Page<?> fromOnly = importService.getImportHistory(1L, null, now, null, 0, 10);
        Page<?> toOnly = importService.getImportHistory(1L, null, null, now, 0, 10);
        Page<?> validRange = importService.getImportHistory(1L, null, now.minusDays(1), now, 0, 10);
        assertNotNull(fromOnly);
        assertNotNull(toOnly);
        assertNotNull(validRange);

        assertThrows(IllegalArgumentException.class, () -> importService.getImportJobDetails(null, 1L));
        assertThrows(IllegalArgumentException.class, () -> importService.getImportJobDetails(1L, null));

        assertThrows(IllegalArgumentException.class, () -> importService.getImportErrors(null, 1L, 0, 10));
        assertThrows(IllegalArgumentException.class, () -> importService.getImportErrors(1L, null, 0, 10));
        assertThrows(IllegalArgumentException.class, () -> importService.getImportErrors(1L, 1L, -1, 10));
        assertThrows(IllegalArgumentException.class, () -> importService.getImportErrors(1L, 1L, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> importService.getImportErrors(1L, 1L, 0, 101));
    }

    @Test
    void shouldHandleCancelImportValidationReasonTruncationAndNullCounters() {
        assertThrows(IllegalArgumentException.class, () -> importService.cancelImport(null, 1L, 1L, null));
        assertThrows(IllegalArgumentException.class, () -> importService.cancelImport(1L, null, 1L, null));
        assertThrows(IllegalArgumentException.class, () -> importService.cancelImport(1L, 1L, null, null));

        ImportJob processingCancelReq = new ImportJob();
        ReflectionTestUtils.setField(processingCancelReq, "id", 10L);
        processingCancelReq.setStatus(ImportStatus.PROCESSING);
        processingCancelReq.setCancelRequested(true);
        processingCancelReq.setTotalRecords(null);
        processingCancelReq.setProcessedRecords(null);
        processingCancelReq.setCreatedRecords(null);
        processingCancelReq.setFailedRecords(null);
        when(importJobRepository.findByIdAndTenantIdForUpdate(10L, 1L))
                .thenReturn(Optional.of(processingCancelReq));

        ImportJobDetailsResponse idempotent = importService.cancelImport(1L, 2L, 10L, null);
        assertEquals(0L, idempotent.totalRecords());
        assertEquals(0L, idempotent.unprocessedRecords());

        ImportJob queued = new ImportJob();
        ReflectionTestUtils.setField(queued, "id", 11L);
        queued.setStatus(ImportStatus.QUEUED);
        queued.setCancelRequested(false);
        when(importJobRepository.findByIdAndTenantIdForUpdate(11L, 1L)).thenReturn(Optional.of(queued));
        when(importJobRepository.save(any(ImportJob.class))).thenAnswer(inv -> inv.getArgument(0));

        ImportJobDetailsResponse blankReason = importService.cancelImport(1L, 2L, 11L, "   ");
        assertEquals("Cancelled by user", blankReason.cancellationReason());

        ImportJob queued2 = new ImportJob();
        ReflectionTestUtils.setField(queued2, "id", 12L);
        queued2.setStatus(ImportStatus.QUEUED);
        queued2.setCancelRequested(false);
        when(importJobRepository.findByIdAndTenantIdForUpdate(12L, 1L)).thenReturn(Optional.of(queued2));

        String longReason = "r".repeat(600);
        ImportJobDetailsResponse truncated = importService.cancelImport(1L, 2L, 12L, longReason);
        assertEquals(500, truncated.cancellationReason().length());
    }

    @Test
    void shouldDelegateWriteImportErrorsCsv() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        importService.writeImportErrorsCsv(42L, out);
        verify(exportService).writeErrors(42L, out);
    }

    @Test
    void shouldReturnExistingResponseImmediatelyWhenIdempotencyAlreadyExistsBeforeUpload() {
        MockMultipartFile file = sampleCsv();
        when(fileStorageService.upload(any(), any(), any(), anyLong()))
                .thenReturn(new StoredFile("k", "customers.csv", 10L, "abc"));

        final String[] capturedHash = new String[1];
        ImportJob saved = new ImportJob();
        ReflectionTestUtils.setField(saved, "id", 88L);
        saved.setStatus(ImportStatus.QUEUED);
        saved.setDryRun(false);
        when(persistenceService.createImportJob(any(), any(), any(), any(), any(), eq("k-dup"), anyString(), anyLong()))
                .thenAnswer(inv -> {
                    capturedHash[0] = inv.getArgument(6);
                    return saved;
                });
        when(idempotencyRepository.findByTenantIdAndIdempotencyKey(1L, "k-dup"))
                .thenReturn(Optional.empty());
        importService.createImport(1L, 2L, file, 7L, false, "k-dup");

        ImportIdempotency existing = new ImportIdempotency();
        existing.setRequestHash(capturedHash[0]);
        existing.setJob(saved);
        when(idempotencyRepository.findByTenantIdAndIdempotencyKey(1L, "k-dup"))
                .thenReturn(Optional.of(existing));

        CreateImportResponse second = importService.createImport(1L, 2L, file, 7L, false, "k-dup");
        assertEquals(88L, second.jobId());
    }

    @Test
    void shouldThrowIllegalStateWhenSha256AlgorithmIsUnavailable() {
        MockMultipartFile file = sampleCsv();
        try (var mocked = mockStatic(MessageDigest.class)) {
            mocked.when(() -> MessageDigest.getInstance("SHA-256"))
                    .thenThrow(new NoSuchAlgorithmException("missing"));
            assertThrows(IllegalStateException.class,
                    () -> importService.createImport(1L, 2L, file, 7L, false, null));
        }
    }
}

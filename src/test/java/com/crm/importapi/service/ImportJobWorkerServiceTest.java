
package com.crm.importapi.service;

import com.crm.importapi.dto.ImportJobClaim;
import com.crm.importapi.enums.ImportFailureType;
import com.crm.importapi.enums.ImportStatus;
import com.crm.importapi.repository.ImportJobRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import com.crm.importapi.storage.FileStorageService;
import com.crm.importapi.storage.PermanentStorageException;
import com.crm.importapi.csv.CsvBatchImportService;
import java.io.ByteArrayInputStream;
import java.time.LocalDateTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ImportJobWorkerServiceTest {

    @Mock
    private ImportJobService importJobService;

    @Mock
    private ImportJobRepository importJobRepository;

    @Mock
    private ImportJobFailureService failureService;

    @Mock
    private FileStorageService fileStorageService;

    @Mock
    private CsvBatchImportService csvBatchImportService;

    @InjectMocks
    private ImportJobWorkerService workerService;

    private ImportJobClaim claim;

    @BeforeEach
    void setUp() {
        claim = new ImportJobClaim(
                1L,
                10L,
                "imports/test.csv",
                "{\"external_ref\":\"External Ref\"}",
                false,
                "worker-1",
                "lease-token-1"
        );
    }

    @Test
    void shouldProcessAndCompleteClaimedJob() throws Exception {

        when(importJobService.claimJob(eq(1L), anyString()))
                .thenReturn(Optional.of(claim));

        when(fileStorageService.download("imports/test.csv"))
                .thenReturn(new ByteArrayInputStream("data".getBytes()));

        when(importJobRepository.completeJob(
                eq(1L),
                anyString(),
                eq("lease-token-1"),
                eq(ImportStatus.PROCESSING),
                eq(ImportStatus.COMPLETED),
                any(LocalDateTime.class)
        )).thenReturn(1);

        assertDoesNotThrow(() -> workerService.processJob(1L));

        verify(csvBatchImportService).process(
                any(),
                eq(claim.mappingSnapshot()),
                eq(1L),
                anyString(),
                eq("lease-token-1")
        );

        verify(importJobRepository).completeJob(
                eq(1L),
                anyString(),
                eq("lease-token-1"),
                eq(ImportStatus.PROCESSING),
                eq(ImportStatus.COMPLETED),
                any(LocalDateTime.class)
        );

        verifyNoInteractions(failureService);
    }

    @Test
    void shouldNotProcessWhenJobCannotBeClaimed() {

        when(importJobService.claimJob(eq(1L), anyString()))
                .thenReturn(Optional.empty());

        assertDoesNotThrow(() -> workerService.processJob(1L));

        verifyNoInteractions(fileStorageService);
        verifyNoInteractions(csvBatchImportService);
        verifyNoInteractions(failureService);
        verify(importJobRepository, never()).completeJob(
                anyLong(), anyString(), anyString(),
                any(), any(), any()
        );
    }

    @Test
    void shouldHandleFailureWhenFileDownloadFails() throws Exception {

        when(importJobService.claimJob(eq(1L), anyString()))
                .thenReturn(Optional.of(claim));

        when(fileStorageService.download("imports/test.csv"))
                .thenThrow(new IllegalStateException("Storage unavailable"));

        assertThrows(
                IllegalStateException.class,
                () -> workerService.processJob(1L)
        );

        verify(failureService).handleFailure(
                eq(1L),
                anyString(),
                eq("lease-token-1"),
                any(IllegalStateException.class),
                eq(ImportFailureType.RETRYABLE)
        );

        verify(csvBatchImportService, never()).process(
                any(), anyString(), anyLong(), anyString(), anyString()
        );
    }

    @Test
    void shouldHandleFailureWhenCsvProcessingFails() throws Exception {

        when(importJobService.claimJob(eq(1L), anyString()))
                .thenReturn(Optional.of(claim));

        when(fileStorageService.download("imports/test.csv"))
                .thenReturn(new ByteArrayInputStream("data".getBytes()));

        doThrow(new IllegalArgumentException("Invalid CSV"))
                .when(csvBatchImportService)
                .process(any(), anyString(), anyLong(), anyString(), anyString());

        assertThrows(
                IllegalStateException.class,
                () -> workerService.processJob(1L)
        );

        verify(failureService).handleFailure(
                eq(1L),
                anyString(),
                eq("lease-token-1"),
                any(IllegalArgumentException.class),
                eq(ImportFailureType.PERMANENT)
        );

        verify(importJobRepository, never()).completeJob(
                anyLong(), anyString(), anyString(),
                any(), any(), any()
        );
    }

    @Test
    void shouldFailWhenWorkerLeaseIsLostBeforeCompletion() throws Exception {

        when(importJobService.claimJob(eq(1L), anyString()))
                .thenReturn(Optional.of(claim));

        when(fileStorageService.download("imports/test.csv"))
                .thenReturn(new ByteArrayInputStream("data".getBytes()));

        when(importJobRepository.completeJob(
                eq(1L),
                anyString(),
                eq("lease-token-1"),
                eq(ImportStatus.PROCESSING),
                eq(ImportStatus.COMPLETED),
                any(LocalDateTime.class)
        )).thenReturn(0);

        assertThrows(
                IllegalStateException.class,
                () -> workerService.processJob(1L)
        );

        verify(failureService).handleFailure(
                eq(1L),
                anyString(),
                eq("lease-token-1"),
                any(IllegalStateException.class),
                eq(ImportFailureType.RETRYABLE)
        );
    }

    @Test
    void shouldClassifyPermanentStorageExceptionAsPermanentFailure() {
        when(importJobService.claimJob(eq(1L), anyString()))
                .thenReturn(Optional.of(claim));

        when(fileStorageService.download("imports/test.csv"))
                .thenThrow(new PermanentStorageException("Stored file does not exist in S3"));

        assertThrows(IllegalStateException.class, () -> workerService.processJob(1L));

        verify(failureService).handleFailure(
                eq(1L),
                anyString(),
                eq("lease-token-1"),
                any(PermanentStorageException.class),
                eq(ImportFailureType.PERMANENT)
        );
    }
}

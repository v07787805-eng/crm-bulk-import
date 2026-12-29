package com.crm.importapi.service;

import com.crm.importapi.csv.CsvBatchImportService;
import com.crm.importapi.csv.CsvReaderService;
import com.crm.importapi.csv.CsvRowHandler;
import com.crm.importapi.csv.CsvRowValidator;
import com.crm.importapi.csv.MappingRulesParser;
import com.crm.importapi.dto.ImportJobClaim;
import com.crm.importapi.entity.AppUser;
import com.crm.importapi.entity.ColumnMapping;
import com.crm.importapi.entity.ImportJob;
import com.crm.importapi.entity.ImportOutbox;
import com.crm.importapi.entity.Tenant;
import com.crm.importapi.enums.ImportFailureType;
import com.crm.importapi.enums.ImportStatus;
import com.crm.importapi.messaging.MessagePublisher;
import com.crm.importapi.repository.AppUserRepository;
import com.crm.importapi.repository.ColumnMappingRepository;
import com.crm.importapi.repository.ImportIdempotencyRepository;
import com.crm.importapi.repository.ImportJobRepository;
import com.crm.importapi.repository.ImportOutboxRepository;
import com.crm.importapi.repository.TenantRepository;
import com.crm.importapi.storage.FileStorageService;
import com.crm.importapi.storage.StoredFile;
import jakarta.persistence.EntityNotFoundException;
import org.apache.commons.csv.CSVRecord;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.io.ByteArrayInputStream;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ServiceEdgeCasesTest {

    @Test
    void persistenceServiceShouldThrowIllegalStateWhenOutboxSerializationFails() {
        ImportJobRepository jobRepo = mock(ImportJobRepository.class);
        ImportOutboxRepository outboxRepo = mock(ImportOutboxRepository.class);
        TenantRepository tenantRepo = mock(TenantRepository.class);
        AppUserRepository userRepo = mock(AppUserRepository.class);
        ColumnMappingRepository mappingRepo = mock(ColumnMappingRepository.class);
        ImportIdempotencyRepository idempotencyRepo = mock(ImportIdempotencyRepository.class);
        ObjectMapper objectMapper = mock(ObjectMapper.class);

        Tenant tenant = new Tenant();
        ReflectionTestUtils.setField(tenant, "id", 1L);
        AppUser user = new AppUser();
        ReflectionTestUtils.setField(user, "id", 2L);
        user.setTenant(tenant);
        ColumnMapping mapping = new ColumnMapping();
        ReflectionTestUtils.setField(mapping, "id", 3L);
        mapping.setMappingRules("{}");

        when(tenantRepo.findById(1L)).thenReturn(Optional.of(tenant));
        when(userRepo.findById(2L)).thenReturn(Optional.of(user));
        when(mappingRepo.findByIdAndTenantId(3L, 1L)).thenReturn(Optional.of(mapping));
        when(jobRepo.save(any(ImportJob.class))).thenAnswer(inv -> {
            ImportJob j = inv.getArgument(0);
            ReflectionTestUtils.setField(j, "id", 10L);
            return j;
        });
        when(objectMapper.writeValueAsString(any())).thenThrow(mock(JacksonException.class));

        ImportJobPersistenceService service = new ImportJobPersistenceService(
                jobRepo, outboxRepo, tenantRepo, userRepo, mappingRepo, idempotencyRepo, objectMapper
        );

        assertThrows(IllegalStateException.class, () -> service.createImportJob(
                1L, 2L, 3L, new StoredFile("k", "f.csv", 10L, "abc"), false, null, "hash", 1L
        ));
    }

    @Test
    void persistenceServiceShouldValidateMappingOwnershipAndDeletedState() {
        ColumnMappingRepository mappingRepo = mock(ColumnMappingRepository.class);
        ImportJobPersistenceService service = new ImportJobPersistenceService(
                mock(ImportJobRepository.class),
                mock(ImportOutboxRepository.class),
                mock(TenantRepository.class),
                mock(AppUserRepository.class),
                mappingRepo,
                mock(ImportIdempotencyRepository.class),
                mock(ObjectMapper.class)
        );

        assertThrows(IllegalArgumentException.class, () -> service.validateMappingForTenant(null, 3L));
        assertThrows(IllegalArgumentException.class, () -> service.validateMappingForTenant(1L, null));

        when(mappingRepo.findByIdAndTenantId(99L, 1L)).thenReturn(Optional.empty());
        assertThrows(EntityNotFoundException.class, () -> service.validateMappingForTenant(1L, 99L));

        ColumnMapping deleted = new ColumnMapping();
        deleted.setDeleted(true);
        when(mappingRepo.findByIdAndTenantId(4L, 1L)).thenReturn(Optional.of(deleted));
        assertThrows(EntityNotFoundException.class, () -> service.validateMappingForTenant(1L, 4L));

        ColumnMapping active = new ColumnMapping();
        active.setDeleted(false);
        when(mappingRepo.findByIdAndTenantId(5L, 1L)).thenReturn(Optional.of(active));
        service.validateMappingForTenant(1L, 5L);
    }

    @Test
    void persistenceServiceShouldRejectDeletedMappingInsideCreateImportJob() {
        ImportJobRepository jobRepo = mock(ImportJobRepository.class);
        ImportOutboxRepository outboxRepo = mock(ImportOutboxRepository.class);
        TenantRepository tenantRepo = mock(TenantRepository.class);
        AppUserRepository userRepo = mock(AppUserRepository.class);
        ColumnMappingRepository mappingRepo = mock(ColumnMappingRepository.class);
        ImportIdempotencyRepository idempotencyRepo = mock(ImportIdempotencyRepository.class);
        ObjectMapper objectMapper = mock(ObjectMapper.class);

        Tenant tenant = new Tenant();
        ReflectionTestUtils.setField(tenant, "id", 1L);
        AppUser user = new AppUser();
        ReflectionTestUtils.setField(user, "id", 2L);
        user.setTenant(tenant);
        ColumnMapping deletedMapping = new ColumnMapping();
        ReflectionTestUtils.setField(deletedMapping, "id", 3L);
        deletedMapping.setDeleted(true);

        when(tenantRepo.findById(1L)).thenReturn(Optional.of(tenant));
        when(userRepo.findById(2L)).thenReturn(Optional.of(user));
        when(mappingRepo.findByIdAndTenantId(3L, 1L)).thenReturn(Optional.of(deletedMapping));

        ImportJobPersistenceService service = new ImportJobPersistenceService(
                jobRepo, outboxRepo, tenantRepo, userRepo, mappingRepo, idempotencyRepo, objectMapper
        );

        EntityNotFoundException ex = assertThrows(
                EntityNotFoundException.class,
                () -> service.createImportJob(
                        1L, 2L, 3L, new StoredFile("k", "f.csv", 10L, "abc"), false, null, "hash", 1L
                )
        );
        assertEquals("Mapping not found", ex.getMessage());
        verify(jobRepo, never()).save(any());
    }

    @Test
    void outboxPublisherShouldHandleStaleLeaseOnMaxAttemptsFailure() {
        OutboxService outboxService = mock(OutboxService.class);
        ImportOutboxRepository outboxRepo = mock(ImportOutboxRepository.class);
        MessagePublisher publisher = mock(MessagePublisher.class);

        ImportOutbox event = new ImportOutbox();
        event.setId(99L);
        event.setAttemptCount(10);
        event.setPayload("{\"jobId\":1}");

        when(outboxService.claimPendingEvents()).thenReturn(List.of(event));
        when(outboxService.getWorkerId()).thenReturn("w-1");
        doThrow(new RuntimeException("sqs down")).when(publisher).publish(anyString());
        when(outboxRepo.scheduleRetry(eq(99L), eq("w-1"), any(), any(), eq("FAILED"))).thenReturn(0);

        OutboxPublisherService service = new OutboxPublisherService(outboxService, outboxRepo, publisher);
        service.publishPendingEvents();

        verify(outboxRepo).scheduleRetry(eq(99L), eq("w-1"), any(), any(), eq("FAILED"));
    }

    @Test
    void leaseServiceShouldReturnTrueWhenRenewUpdatedOneRowAndFalseWhenZero() {
        ImportJobRepository repo = mock(ImportJobRepository.class);
        when(repo.renewLease(anyLong(), anyString(), anyString(), any(), any(), any())).thenReturn(0, 1);

        ImportJobLeaseService leaseService = new ImportJobLeaseService(repo);
        assertFalse(leaseService.renewLease(1L, "w-1", "tok-1"));
        assertTrue(leaseService.renewLease(1L, "w-1", "tok-1"));
    }

    @Test
    void workerServiceShouldCancelWhenCompleteJobZeroAndCancellationRequested() {
        ImportJobService jobService = mock(ImportJobService.class);
        ImportJobRepository repo = mock(ImportJobRepository.class);
        ImportJobFailureService failureService = mock(ImportJobFailureService.class);
        FileStorageService storage = mock(FileStorageService.class);
        CsvBatchImportService batchService = mock(CsvBatchImportService.class);

        when(jobService.claimJob(eq(10L), anyString())).thenReturn(Optional.of(
                new ImportJobClaim(10L, 1L, "k.csv", "{}", false, "w-1", "tok-1")
        ));
        when(storage.download("k.csv")).thenReturn(new ByteArrayInputStream(new byte[0]));
        when(repo.isCancellationRequested(10L)).thenReturn(false, true);
        when(repo.completeJob(eq(10L), anyString(), anyString(), any(), any(), any())).thenReturn(0);

        ImportJobWorkerService worker = new ImportJobWorkerService(
                jobService, repo, failureService, storage, batchService
        );
        worker.processJob(10L);

        verify(repo).cancelProcessingJob(eq(10L), anyString(), anyString(), eq(ImportStatus.PROCESSING), eq(ImportStatus.CANCELLED), any());
        verify(failureService, never()).handleFailure(any(), any(), any(), any(), any());
    }

    @Test
    void workerServiceShouldFailWithPermanentWhenIllegalArgumentThrownAndCompleteJobLostLease() throws Exception {
        ImportJobService jobService = mock(ImportJobService.class);
        ImportJobRepository repo = mock(ImportJobRepository.class);
        ImportJobFailureService failureService = mock(ImportJobFailureService.class);
        FileStorageService storage = mock(FileStorageService.class);
        CsvBatchImportService batchService = mock(CsvBatchImportService.class);

        when(jobService.claimJob(eq(11L), anyString())).thenReturn(Optional.of(
                new ImportJobClaim(11L, 1L, "k.csv", "{}", false, "w-1", "tok-1")
        ));
        when(storage.download("k.csv")).thenReturn(new ByteArrayInputStream(new byte[0]));
        when(repo.isCancellationRequested(11L)).thenReturn(false);
        when(repo.completeJob(eq(11L), anyString(), anyString(), any(), any(), any())).thenReturn(0);

        ImportJobWorkerService worker = new ImportJobWorkerService(
                jobService, repo, failureService, storage, batchService
        );
        assertThrows(IllegalStateException.class, () -> worker.processJob(11L));
        verify(failureService).handleFailure(eq(11L), anyString(), anyString(), any(IllegalStateException.class), eq(ImportFailureType.RETRYABLE));

        when(jobService.claimJob(eq(12L), anyString())).thenReturn(Optional.of(
                new ImportJobClaim(12L, 1L, "k.csv", "{}", false, "w-1", "tok-1")
        ));
        when(storage.download("k.csv")).thenReturn(new ByteArrayInputStream(new byte[0]));
        doThrow(new IllegalArgumentException("bad mapping")).when(batchService)
                .process(any(), anyString(), eq(12L), anyString(), anyString());

        assertThrows(IllegalStateException.class, () -> worker.processJob(12L));
        verify(failureService).handleFailure(eq(12L), anyString(), anyString(), any(IllegalArgumentException.class), eq(ImportFailureType.PERMANENT));

        when(jobService.claimJob(eq(13L), anyString())).thenReturn(Optional.of(
                new ImportJobClaim(13L, 1L, "k.csv", "{}", false, "w-1", "tok-1")
        ));
        when(storage.download("k.csv")).thenReturn(null);
        when(repo.isCancellationRequested(13L)).thenReturn(false);
        when(repo.completeJob(eq(13L), anyString(), anyString(), any(), any(), any())).thenReturn(1);
        worker.processJob(13L);
    }

    @Test
    void failureServiceShouldHandleCancelledStatusAndStaleLeases() {
        ImportJobRepository repo = mock(ImportJobRepository.class);
        ImportJobFailureService failureService = new ImportJobFailureService(repo);

        ImportJob cancelledJob = new ImportJob();
        cancelledJob.setStatus(ImportStatus.CANCELLED);
        cancelledJob.setCancelRequested(false);
        when(repo.findById(1L)).thenReturn(Optional.of(cancelledJob));

        failureService.handleFailure(1L, "w-1", "tok-1", new RuntimeException("err"), ImportFailureType.RETRYABLE);
        verify(repo).cancelProcessingJob(eq(1L), eq("w-1"), eq("tok-1"), eq(ImportStatus.PROCESSING), eq(ImportStatus.CANCELLED), any());

        ImportJob permanentJob = new ImportJob();
        permanentJob.setStatus(ImportStatus.PROCESSING);
        permanentJob.setAttemptCount(1);
        when(repo.findById(2L)).thenReturn(Optional.of(permanentJob));
        when(repo.markJobFailed(eq(2L), any(), any(), eq("w-1"), eq("tok-1"), anyString(), any())).thenReturn(0, 1);
        failureService.handleFailure(2L, "w-1", "tok-1", new RuntimeException("err"), ImportFailureType.PERMANENT);
        failureService.handleFailure(2L, "w-1", "tok-1", new RuntimeException("err"), ImportFailureType.PERMANENT);

        ImportJob retryJob = new ImportJob();
        retryJob.setStatus(ImportStatus.PROCESSING);
        retryJob.setAttemptCount(1);
        when(repo.findById(3L)).thenReturn(Optional.of(retryJob));
        when(repo.failJob(eq(3L), eq("w-1"), eq("tok-1"), any(), any(), anyString(), any(), any())).thenReturn(0, 1);
        failureService.handleFailure(3L, "w-1", "tok-1", new RuntimeException("err"), ImportFailureType.RETRYABLE);
        failureService.handleFailure(3L, "w-1", "tok-1", new RuntimeException("err"), ImportFailureType.RETRYABLE);
    }

    @Test
    void mappingServiceShouldRejectNullOrNonObjectJsonNode() {
        ColumnMappingRepository mappingRepo = mock(ColumnMappingRepository.class);
        TenantRepository tenantRepo = mock(TenantRepository.class);
        AppUserRepository userRepo = mock(AppUserRepository.class);
        JsonMapper jsonMapper = mock(JsonMapper.class);
        when(jsonMapper.readTree("null-node")).thenReturn((JsonNode) null);

        MappingService service = new MappingService(mappingRepo, tenantRepo, userRepo, jsonMapper);
        assertThrows(IllegalArgumentException.class,
                () -> service.createMapping(1L, 1L, "Name", "null-node"));
    }

    @Test
    void importProcessingServiceShouldHandleMultipleRowsUnmappedFieldAndNullRecordValue() {
        ImportJobRepository jobRepo = mock(ImportJobRepository.class);
        CsvReaderService csvReader = mock(CsvReaderService.class);
        MappingRulesParser parser = mock(MappingRulesParser.class);
        CsvRowValidator validator = mock(CsvRowValidator.class);
        CustomerService customerService = mock(CustomerService.class);

        Tenant tenant = new Tenant();
        ReflectionTestUtils.setField(tenant, "id", 1L);
        ImportJob job = new ImportJob();
        ReflectionTestUtils.setField(job, "id", 50L);
        job.setTenant(tenant);
        job.setStatus(ImportStatus.QUEUED);
        job.setStorageKey("k.csv");
        job.setMappingSnapshot("{\"externalRef\":\"ID\"}");
        job.setDryRun(false);

        when(jobRepo.findById(50L)).thenReturn(Optional.of(job));
        when(parser.parse(anyString())).thenReturn(Map.of("externalRef", "ID"));
        when(customerService.existsByExternalRef(eq(1L), anyString())).thenReturn(false);

        CSVRecord rec1 = mock(CSVRecord.class);
        when(rec1.get("ID")).thenReturn("C1");
        CSVRecord rec2 = mock(CSVRecord.class);
        when(rec2.get("ID")).thenReturn(null);

        doAnswer(inv -> {
            CsvRowHandler handler = inv.getArgument(1);
            handler.handle(1L, List.of("ID"), rec1);
            handler.handle(2L, List.of("ID"), rec2);
            return null;
        }).when(csvReader).read(eq("k.csv"), any());

        ImportProcessingService service = new ImportProcessingService(
                jobRepo, csvReader, parser, validator, customerService
        );
        service.processImport(50L);

        assertEquals(2L, job.getProcessedRecords());
        assertEquals(2L, job.getCreatedRecords());
        assertEquals(ImportStatus.COMPLETED, job.getStatus());
    }
}

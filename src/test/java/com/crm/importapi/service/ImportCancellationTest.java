package com.crm.importapi.service;

import com.crm.importapi.csv.CsvBatchImportService;
import com.crm.importapi.csv.CsvImportReader;
import com.crm.importapi.csv.CsvRowMapper;
import com.crm.importapi.dto.ImportBatchRow;
import com.crm.importapi.dto.ImportJobClaim;
import com.crm.importapi.dto.ImportJobDetailsResponse;
import com.crm.importapi.entity.ImportJob;
import com.crm.importapi.entity.Tenant;
import com.crm.importapi.enums.ImportFailureType;
import com.crm.importapi.enums.ImportStatus;
import com.crm.importapi.messaging.SqsMessageConsumer;
import com.crm.importapi.repository.ImportCheckpointRepository;
import com.crm.importapi.repository.ImportErrorRepository;
import com.crm.importapi.repository.ImportIdempotencyRepository;
import com.crm.importapi.repository.ImportJobRepository;
import com.crm.importapi.storage.FileStorageService;
import com.crm.importapi.validation.CsvEncodingValidator;
import com.crm.importapi.validation.CsvFileValidator;
import com.crm.importapi.validation.CustomerRowValidator;
import jakarta.persistence.EntityNotFoundException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.DeleteMessageRequest;
import software.amazon.awssdk.services.sqs.model.Message;
import software.amazon.awssdk.services.sqs.model.ReceiveMessageRequest;
import software.amazon.awssdk.services.sqs.model.ReceiveMessageResponse;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ImportCancellationTest {

    private ImportService createImportService(ImportJobRepository repo) {
        return new ImportService(
                mock(FileStorageService.class),
                mock(CsvFileValidator.class),
                mock(CsvEncodingValidator.class),
                mock(ImportJobPersistenceService.class),
                repo,
                mock(ImportErrorRepository.class),
                mock(ImportErrorCsvExportService.class),
                mock(ImportIdempotencyRepository.class)
        );
    }

    private ImportJob buildJob(Long id, Long tenantId, ImportStatus status) {
        Tenant tenant = new Tenant();
        setField(tenant, "id", tenantId);
        ImportJob job = new ImportJob();
        setField(job, "id", id);
        job.setTenant(tenant);
        job.setOriginalFileName("customers.csv");
        job.setStatus(status);
        job.setDryRun(false);
        job.setTotalRecords(1000L);
        job.setProcessedRecords(0L);
        job.setCreatedRecords(0L);
        job.setFailedRecords(0L);
        job.setCancelRequested(false);
        job.setAttemptCount(0);
        return job;
    }

    private static void setField(Object target, String name, Object value) {
        try {
            var field = target.getClass().getDeclaredField(name);
            field.setAccessible(true);
            field.set(target, value);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    @Test
    void shouldCancelQueuedJobImmediatelyAndCalculateUnprocessedRecords() {
        ImportJobRepository repo = mock(ImportJobRepository.class);
        ImportService service = createImportService(repo);
        ImportJob job = buildJob(10L, 1L, ImportStatus.QUEUED);

        when(repo.findByIdAndTenantIdForUpdate(10L, 1L)).thenReturn(Optional.of(job));
        when(repo.save(any(ImportJob.class))).thenAnswer(inv -> inv.getArgument(0));

        ImportJobDetailsResponse res = service.cancelImport(1L, 99L, 10L, "Wrong file");

        assertEquals(ImportStatus.CANCELLED, res.status());
        assertTrue(res.cancelRequested());
        assertEquals(1000L, res.totalRecords());
        assertEquals(0L, res.processedRecords());
        assertEquals(1000L, res.unprocessedRecords());
        assertEquals(0L, res.failedRecords());
        assertEquals("Wrong file", res.cancellationReason());
        assertEquals(99L, res.cancelledBy());
        assertNotNull(res.cancelledAt());
    }

    @Test
    void shouldMarkCancelRequestedForProcessingJobWithoutDeletingCommittedRecords() {
        ImportJobRepository repo = mock(ImportJobRepository.class);
        ImportService service = createImportService(repo);
        ImportJob job = buildJob(11L, 1L, ImportStatus.PROCESSING);
        job.setProcessedRecords(500L);
        job.setCreatedRecords(490L);
        job.setFailedRecords(10L);

        when(repo.findByIdAndTenantIdForUpdate(11L, 1L)).thenReturn(Optional.of(job));
        when(repo.save(any(ImportJob.class))).thenAnswer(inv -> inv.getArgument(0));

        ImportJobDetailsResponse res = service.cancelImport(1L, 99L, 11L, null);

        assertEquals(ImportStatus.PROCESSING, res.status());
        assertTrue(res.cancelRequested());
        assertEquals(500L, res.processedRecords());
        assertEquals(490L, res.createdRecords());
        assertEquals(500L, res.unprocessedRecords());
        assertEquals("Cancelled by user", res.cancellationReason());
    }

    @Test
    void shouldBeIdempotentOnDuplicateCancellationRequests() {
        ImportJobRepository repo = mock(ImportJobRepository.class);
        ImportService service = createImportService(repo);
        ImportJob job = buildJob(12L, 1L, ImportStatus.CANCELLED);
        job.setCancelRequested(true);
        job.setCancelledAt(LocalDateTime.now());
        job.setCancellationReason("Initial reason");

        when(repo.findByIdAndTenantIdForUpdate(12L, 1L)).thenReturn(Optional.of(job));

        ImportJobDetailsResponse res = service.cancelImport(1L, 99L, 12L, "Second reason");

        assertEquals(ImportStatus.CANCELLED, res.status());
        assertEquals("Initial reason", res.cancellationReason());
        verify(repo, never()).save(any());
    }

    @Test
    void shouldRejectCancellationOfCompletedAndFailedJobs() {
        ImportJobRepository repo = mock(ImportJobRepository.class);
        ImportService service = createImportService(repo);

        ImportJob completed = buildJob(13L, 1L, ImportStatus.COMPLETED);
        when(repo.findByIdAndTenantIdForUpdate(13L, 1L)).thenReturn(Optional.of(completed));
        ResponseStatusException ex1 = assertThrows(
                ResponseStatusException.class,
                () -> service.cancelImport(1L, 99L, 13L, null)
        );
        assertEquals(HttpStatus.CONFLICT, ex1.getStatusCode());

        ImportJob failed = buildJob(14L, 1L, ImportStatus.FAILED);
        when(repo.findByIdAndTenantIdForUpdate(14L, 1L)).thenReturn(Optional.of(failed));
        ResponseStatusException ex2 = assertThrows(
                ResponseStatusException.class,
                () -> service.cancelImport(1L, 99L, 14L, null)
        );
        assertEquals(HttpStatus.CONFLICT, ex2.getStatusCode());
    }

    @Test
    void shouldEnforceTenantIsolationOnCancel() {
        ImportJobRepository repo = mock(ImportJobRepository.class);
        ImportService service = createImportService(repo);
        when(repo.findByIdAndTenantIdForUpdate(15L, 2L)).thenReturn(Optional.empty());

        assertThrows(
                EntityNotFoundException.class,
                () -> service.cancelImport(2L, 88L, 15L, null)
        );
    }

    @Test
    void shouldPreventClaimingCancelledOrCancelRequestedJobsAndAckSqsMessage() {
        ImportJobRepository repo = mock(ImportJobRepository.class);
        ImportJobService jobService = new ImportJobService(repo);

        ImportJob cancelled = buildJob(20L, 1L, ImportStatus.CANCELLED);
        when(repo.findByIdForUpdate(20L)).thenReturn(Optional.of(cancelled));
        assertTrue(jobService.claimJob(20L, "w-1").isEmpty());

        ImportJob cancelRequested = buildJob(21L, 1L, ImportStatus.QUEUED);
        cancelRequested.setCancelRequested(true);
        when(repo.findByIdForUpdate(21L)).thenReturn(Optional.of(cancelRequested));
        assertTrue(jobService.claimJob(21L, "w-1").isEmpty());

        // SQS consumer still acknowledges and deletes message for cancelled job
        SqsClient sqsClient = mock(SqsClient.class);
        ImportJobWorkerService workerService = mock(ImportJobWorkerService.class);
        SqsMessageConsumer consumer = new SqsMessageConsumer(
                sqsClient, workerService, new ObjectMapper(), "https://sqs/q"
        );
        setField(consumer, "consumerEnabled", true);
        Message msg = Message.builder()
                .body("{\"jobId\":20}")
                .receiptHandle("rh-20")
                .build();
        when(sqsClient.receiveMessage(any(ReceiveMessageRequest.class)))
                .thenReturn(ReceiveMessageResponse.builder().messages(msg).build());

        consumer.pollMessages();

        verify(workerService).processJob(20L);
        verify(sqsClient).deleteMessage(any(DeleteMessageRequest.class));
    }

    @Test
    void shouldPreventRetriesAndRecoveriesForCancelledJobs() {
        ImportJobRepository repo = mock(ImportJobRepository.class);
        ImportJobFailureService failureService = new ImportJobFailureService(repo);

        ImportJob job = buildJob(30L, 1L, ImportStatus.PROCESSING);
        job.setCancelRequested(true);
        when(repo.findById(30L)).thenReturn(Optional.of(job));

        failureService.handleFailure(
                30L, "w-1", "tok-1", new RuntimeException("transient"), ImportFailureType.RETRYABLE
        );

        verify(repo).cancelProcessingJob(
                eq(30L), eq("w-1"), eq("tok-1"),
                eq(ImportStatus.PROCESSING), eq(ImportStatus.CANCELLED), any()
        );
        verify(repo, never()).failJob(any(), any(), any(), any(), any(), any(), any(), any());

        ImportJobRecoveryService recoveryService = new ImportJobRecoveryService(repo);
        recoveryService.recoverExpiredJobs();
        verify(repo).recoverExpiredCancelledJobs(
                eq(ImportStatus.PROCESSING), eq(ImportStatus.CANCELLED), any()
        );
        verify(repo).recoverExpiredJobs(
                eq(ImportStatus.PROCESSING), eq(ImportStatus.QUEUED), eq(ImportStatus.FAILED),
                anyInt(), anyString(), any(), any()
        );
    }

    @Test
    void shouldStopBatchProcessingAtBoundaryAndMarkJobCancelled() throws Exception {
        ImportJobRepository repo = mock(ImportJobRepository.class);
        ImportCheckpointRepository cpRepo = mock(ImportCheckpointRepository.class);
        ImportBatchProcessor processor = mock(ImportBatchProcessor.class);
        ImportJobLeaseService leaseService = mock(ImportJobLeaseService.class);

        when(cpRepo.findByJobId(40L)).thenReturn(Optional.empty());
        when(leaseService.renewLease(eq(40L), eq("w-1"), eq("tok-1"))).thenReturn(true);

        java.util.List<Integer> capturedBatchSizes = new java.util.ArrayList<>();
        doAnswer(inv -> {
            java.util.List<?> batchArg = inv.getArgument(3);
            capturedBatchSizes.add(batchArg.size());
            return null;
        }).when(processor).processBatch(eq(40L), eq("w-1"), eq("tok-1"), anyList(), anySet());

        // Return false before batch 1, then true after batch 1 commits
        AtomicInteger checkCount = new AtomicInteger(0);
        when(repo.isCancellationRequested(40L))
                .thenAnswer(inv -> checkCount.incrementAndGet() >= 2);

        StringBuilder csv = new StringBuilder("Customer ID,Name,Email,Phone,Country\n");
        for (int i = 1; i <= 700; i++) {
            csv.append("C").append(i).append(",User ").append(i)
                    .append(",u").append(i).append("@example.com,9190000000,US\n");
        }

        String mapping = """
                {
                  "external_ref": "Customer ID",
                  "full_name": "Name",
                  "email": "Email",
                  "phone": "Phone",
                  "country_code": "Country"
                }
                """;

        CsvBatchImportService batchService = new CsvBatchImportService(
                new CsvImportReader(),
                new CsvRowMapper(),
                new CustomerRowValidator(),
                processor,
                JsonMapper.builder().build(),
                leaseService,
                cpRepo,
                repo
        );

        batchService.process(
                new ByteArrayInputStream(csv.toString().getBytes(StandardCharsets.UTF_8)),
                mapping,
                40L,
                "w-1",
                "tok-1"
        );

        // Only batch 1 (500 rows) executed; batch 2 (200 rows) did not start
        verify(processor, times(1)).processBatch(
                eq(40L), eq("w-1"), eq("tok-1"),
                anyList(),
                anySet()
        );
        assertEquals(java.util.List.of(500), capturedBatchSizes);

        // Worker transitions job to CANCELLED instead of COMPLETED
        ImportJobService jobService = mock(ImportJobService.class);
        FileStorageService storage = mock(FileStorageService.class);
        when(jobService.claimJob(eq(40L), anyString())).thenReturn(Optional.of(
                new ImportJobClaim(40L, 1L, "k.csv", mapping, false, "w-1", "tok-1")
        ));
        when(storage.download("k.csv")).thenReturn(
                new ByteArrayInputStream(csv.toString().getBytes(StandardCharsets.UTF_8))
        );
        when(repo.isCancellationRequested(40L)).thenReturn(true);

        ImportJobWorkerService worker = new ImportJobWorkerService(
                jobService, repo, mock(ImportJobFailureService.class), storage, batchService
        );
        worker.processJob(40L);

        verify(repo).cancelProcessingJob(
                eq(40L), eq("w-1"), eq("tok-1"),
                eq(ImportStatus.PROCESSING), eq(ImportStatus.CANCELLED), any()
        );
        verify(repo, never()).completeJob(any(), any(), any(), any(), any(), any());
    }
}

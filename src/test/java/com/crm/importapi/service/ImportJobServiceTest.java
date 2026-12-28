package com.crm.importapi.service;

import com.crm.importapi.dto.ImportJobClaim;
import com.crm.importapi.entity.ImportJob;
import com.crm.importapi.entity.Tenant;
import com.crm.importapi.enums.ImportStatus;
import com.crm.importapi.repository.ImportJobRepository;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ImportJobServiceTest {

    private final ImportJobRepository repository = mock(ImportJobRepository.class);
    private final ImportJobService service = new ImportJobService(repository);

    private ImportJob baseJob(ImportStatus status) {
        Tenant tenant = new Tenant();
        ReflectionTestUtils.setField(tenant, "id", 5L);
        ImportJob job = new ImportJob();
        ReflectionTestUtils.setField(job, "id", 100L);
        job.setTenant(tenant);
        job.setStorageKey("imports/file.csv");
        job.setMappingSnapshot("{\"email\":\"Email\"}");
        job.setDryRun(false);
        job.setStatus(status);
        return job;
    }

    @Test
    void shouldRejectNullOrBlankWorkerId() {
        assertThrows(IllegalArgumentException.class, () -> service.claimJob(1L, null));
        assertThrows(IllegalArgumentException.class, () -> service.claimJob(1L, "   "));
    }

    @Test
    void shouldReturnEmptyWhenJobNotFound() {
        when(repository.findByIdForUpdate(1L)).thenReturn(Optional.empty());
        assertTrue(service.claimJob(1L, "w-1").isEmpty());
    }

    @Test
    void shouldReturnEmptyWhenJobCancelledOrCancelRequested() {
        ImportJob cancelled = baseJob(ImportStatus.CANCELLED);
        when(repository.findByIdForUpdate(1L)).thenReturn(Optional.of(cancelled));
        assertTrue(service.claimJob(1L, "w-1").isEmpty());

        ImportJob cancelReq = baseJob(ImportStatus.QUEUED);
        cancelReq.setCancelRequested(true);
        when(repository.findByIdForUpdate(2L)).thenReturn(Optional.of(cancelReq));
        assertTrue(service.claimJob(2L, "w-1").isEmpty());
    }

    @Test
    void shouldClaimQueuedJobWithNullNextAttemptAtAndNullAttemptCount() {
        ImportJob job = baseJob(ImportStatus.QUEUED);
        job.setNextAttemptAt(null);
        job.setAttemptCount(null);
        job.setStartedAt(null);
        when(repository.findByIdForUpdate(100L)).thenReturn(Optional.of(job));

        Optional<ImportJobClaim> claim = service.claimJob(100L, "worker-1");

        assertTrue(claim.isPresent());
        assertEquals(100L, claim.get().jobId());
        assertEquals(5L, claim.get().tenantId());
        assertEquals("imports/file.csv", claim.get().storageKey());
        assertFalse(claim.get().dryRun());
        assertEquals(1, job.getAttemptCount());
        assertNotNull(job.getStartedAt());
        assertEquals(ImportStatus.PROCESSING, job.getStatus());
    }

    @Test
    void shouldClaimQueuedJobWithPastNextAttemptAtAndRejectFutureNextAttemptAt() {
        ImportJob pastJob = baseJob(ImportStatus.QUEUED);
        pastJob.setNextAttemptAt(LocalDateTime.now().minusSeconds(10));
        pastJob.setAttemptCount(2);
        pastJob.setStartedAt(LocalDateTime.now().minusMinutes(5));
        when(repository.findByIdForUpdate(101L)).thenReturn(Optional.of(pastJob));

        Optional<ImportJobClaim> claimed = service.claimJob(101L, "worker-1");
        assertTrue(claimed.isPresent());
        assertEquals(3, pastJob.getAttemptCount());

        ImportJob futureJob = baseJob(ImportStatus.QUEUED);
        futureJob.setNextAttemptAt(LocalDateTime.now().plusMinutes(2));
        when(repository.findByIdForUpdate(102L)).thenReturn(Optional.of(futureJob));
        assertTrue(service.claimJob(102L, "worker-1").isEmpty());
    }

    @Test
    void shouldClaimExpiredProcessingJobWithNullOrPastLeaseAndRejectActiveLeaseOrTerminalStatus() {
        ImportJob nullLease = baseJob(ImportStatus.PROCESSING);
        nullLease.setLeaseUntil(null);
        nullLease.setAttemptCount(1);
        when(repository.findByIdForUpdate(201L)).thenReturn(Optional.of(nullLease));
        assertTrue(service.claimJob(201L, "worker-1").isPresent());

        ImportJob pastLease = baseJob(ImportStatus.PROCESSING);
        pastLease.setLeaseUntil(LocalDateTime.now().minusSeconds(5));
        pastLease.setAttemptCount(1);
        when(repository.findByIdForUpdate(202L)).thenReturn(Optional.of(pastLease));
        assertTrue(service.claimJob(202L, "worker-1").isPresent());

        ImportJob activeLease = baseJob(ImportStatus.PROCESSING);
        activeLease.setLeaseUntil(LocalDateTime.now().plusMinutes(5));
        when(repository.findByIdForUpdate(203L)).thenReturn(Optional.of(activeLease));
        assertTrue(service.claimJob(203L, "worker-1").isEmpty());

        ImportJob completed = baseJob(ImportStatus.COMPLETED);
        when(repository.findByIdForUpdate(204L)).thenReturn(Optional.of(completed));
        assertTrue(service.claimJob(204L, "worker-1").isEmpty());
    }
}

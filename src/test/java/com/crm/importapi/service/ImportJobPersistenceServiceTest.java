package com.crm.importapi.service;

import com.crm.importapi.entity.*;
import com.crm.importapi.enums.ImportStatus;
import com.crm.importapi.repository.*;
import com.crm.importapi.storage.StoredFile;

import jakarta.persistence.EntityNotFoundException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import tools.jackson.databind.ObjectMapper;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ImportJobPersistenceServiceTest {

    @Mock
    private ImportJobRepository importJobRepository;

    @Mock
    private ImportOutboxRepository importOutboxRepository;

    @Mock
    private TenantRepository tenantRepository;

    @Mock
    private AppUserRepository appUserRepository;

    @Mock
    private ColumnMappingRepository mappingRepository;

    @Mock
    private ImportIdempotencyRepository idempotencyRepository;

    @Mock
    private ObjectMapper objectMapper;

    @Mock
    private Tenant tenant;

    @Mock
    private AppUser user;

    @Mock
    private Tenant userTenant;

    @Mock
    private ColumnMapping mapping;

    @Mock
    private ImportJob savedJob;

    @InjectMocks
    private ImportJobPersistenceService service;

    private final Long tenantId = 10L;
    private final Long userId = 20L;
    private final Long mappingId = 30L;

    private StoredFile storedFile;

    @BeforeEach
    void setUp() {
        storedFile = new StoredFile(
                "imports/test-file.csv",
                "test-file.csv",
                1024L,
                "abc123sha256"
        );
    }

    private void mockValidDependencies() {
        when(tenantRepository.findById(tenantId))
                .thenReturn(Optional.of(tenant));

        when(appUserRepository.findById(userId))
                .thenReturn(Optional.of(user));

        when(user.getTenant()).thenReturn(userTenant);
        when(userTenant.getId()).thenReturn(tenantId);

        when(mappingRepository.findByIdAndTenantId(mappingId, tenantId))
                .thenReturn(Optional.of(mapping));

        when(mapping.getMappingRules()).thenReturn("{\"email\":\"Email\"}");

        when(importJobRepository.save(any(ImportJob.class)))
                .thenReturn(savedJob);

        when(savedJob.getId()).thenReturn(100L);

        when(objectMapper.writeValueAsString(any()))
                .thenReturn("{\"jobId\":100}");
    }

    @Test
    void shouldCreateImportJobAndOutboxEvent() {
        mockValidDependencies();

        ImportJob result = service.createImportJob(
                tenantId,
                userId,
                mappingId,
                storedFile,
                false,
                null,
                null,
                500L
        );

        assertSame(savedJob, result);

        ArgumentCaptor<ImportJob> jobCaptor =
                ArgumentCaptor.forClass(ImportJob.class);

        verify(importJobRepository).save(jobCaptor.capture());

        ImportJob job = jobCaptor.getValue();

        assertSame(tenant, job.getTenant());
        assertSame(user, job.getCreatedBy());
        assertSame(mapping, job.getMapping());
        assertEquals("{\"email\":\"Email\"}", job.getMappingSnapshot());
        assertEquals("test-file.csv", job.getOriginalFileName());
        assertEquals("imports/test-file.csv", job.getStorageKey());
        assertEquals(1024L, job.getFileSizeBytes());
        assertEquals("abc123sha256", job.getFileSha256());
        assertEquals(ImportStatus.QUEUED, job.getStatus());
        assertFalse(job.getDryRun());
        assertEquals(500L, job.getTotalRecords());
        assertEquals(0L, job.getProcessedRecords());
        assertEquals(0L, job.getCreatedRecords());
        assertEquals(0L, job.getFailedRecords());

        ArgumentCaptor<ImportOutbox> outboxCaptor =
                ArgumentCaptor.forClass(ImportOutbox.class);

        verify(importOutboxRepository).save(outboxCaptor.capture());

        ImportOutbox outbox = outboxCaptor.getValue();

        assertEquals("IMPORT_REQUESTED", outbox.getEventType());
        assertEquals(100L, outbox.getAggregateId());
        assertEquals("{\"jobId\":100}", outbox.getPayload());
        assertEquals("PENDING", outbox.getStatus());
        assertEquals(0, outbox.getAttemptCount());

        verifyNoInteractions(idempotencyRepository);
    }

    @Test
    void shouldCreateDryRunJob() {
        mockValidDependencies();

        service.createImportJob(
                tenantId,
                userId,
                mappingId,
                storedFile,
                true,
                null,
                null,
                100L
        );

        ArgumentCaptor<ImportJob> captor =
                ArgumentCaptor.forClass(ImportJob.class);

        verify(importJobRepository).save(captor.capture());

        assertTrue(captor.getValue().getDryRun());
    }

    @Test
    void shouldConvertNullDryRunToFalse() {
        mockValidDependencies();

        service.createImportJob(
                tenantId,
                userId,
                mappingId,
                storedFile,
                null,
                null,
                null,
                100L
        );

        ArgumentCaptor<ImportJob> captor =
                ArgumentCaptor.forClass(ImportJob.class);

        verify(importJobRepository).save(captor.capture());

        assertFalse(captor.getValue().getDryRun());
    }

    @Test
    void shouldConvertNegativeTotalRecordsToZero() {
        mockValidDependencies();

        service.createImportJob(
                tenantId,
                userId,
                mappingId,
                storedFile,
                false,
                null,
                null,
                -10L
        );

        ArgumentCaptor<ImportJob> captor =
                ArgumentCaptor.forClass(ImportJob.class);

        verify(importJobRepository).save(captor.capture());

        assertEquals(0L, captor.getValue().getTotalRecords());
    }

    @Test
    void shouldUseZeroRecordsInShortOverload() {
        mockValidDependencies();

        service.createImportJob(
                tenantId,
                userId,
                mappingId,
                storedFile,
                false,
                null,
                null
        );

        ArgumentCaptor<ImportJob> captor =
                ArgumentCaptor.forClass(ImportJob.class);

        verify(importJobRepository).save(captor.capture());

        assertEquals(0L, captor.getValue().getTotalRecords());
    }

    @Test
    void shouldSaveIdempotencyRecordWhenKeyIsProvided() {
        mockValidDependencies();

        service.createImportJob(
                tenantId,
                userId,
                mappingId,
                storedFile,
                false,
                "request-key-001",
                "request-hash-001",
                100L
        );

        ArgumentCaptor<ImportIdempotency> captor =
                ArgumentCaptor.forClass(ImportIdempotency.class);

        verify(idempotencyRepository).saveAndFlush(captor.capture());

        ImportIdempotency record = captor.getValue();

        assertSame(tenant, record.getTenant());
        assertEquals("request-key-001", record.getIdempotencyKey());
        assertEquals("request-hash-001", record.getRequestHash());
        assertSame(savedJob, record.getJob());
    }

    @Test
    void shouldNotSaveIdempotencyRecordWhenKeyIsNull() {
        mockValidDependencies();

        service.createImportJob(
                tenantId,
                userId,
                mappingId,
                storedFile,
                false,
                null,
                "request-hash",
                100L
        );

        verify(idempotencyRepository, never()).saveAndFlush(any());
    }

    @Test
    void shouldThrowWhenTenantDoesNotExist() {
        when(tenantRepository.findById(tenantId))
                .thenReturn(Optional.empty());

        assertThrows(
                EntityNotFoundException.class,
                () -> service.createImportJob(
                        tenantId, userId, mappingId,
                        storedFile, false, null, null, 100L
                )
        );

        verifyNoInteractions(appUserRepository, mappingRepository);
        verify(importJobRepository, never()).save(any());
    }

    @Test
    void shouldThrowWhenUserDoesNotExist() {
        when(tenantRepository.findById(tenantId))
                .thenReturn(Optional.of(tenant));

        when(appUserRepository.findById(userId))
                .thenReturn(Optional.empty());

        assertThrows(
                EntityNotFoundException.class,
                () -> service.createImportJob(
                        tenantId, userId, mappingId,
                        storedFile, false, null, null, 100L
                )
        );

        verifyNoInteractions(mappingRepository);
        verify(importJobRepository, never()).save(any());
    }

    @Test
    void shouldThrowWhenUserHasNoTenant() {
        when(tenantRepository.findById(tenantId))
                .thenReturn(Optional.of(tenant));

        when(appUserRepository.findById(userId))
                .thenReturn(Optional.of(user));

        when(user.getTenant()).thenReturn(null);

        assertThrows(
                IllegalArgumentException.class,
                () -> service.createImportJob(
                        tenantId, userId, mappingId,
                        storedFile, false, null, null, 100L
                )
        );

        verifyNoInteractions(mappingRepository);
        verify(importJobRepository, never()).save(any());
    }

    @Test
    void shouldThrowWhenUserBelongsToDifferentTenant() {
        when(tenantRepository.findById(tenantId))
                .thenReturn(Optional.of(tenant));

        when(appUserRepository.findById(userId))
                .thenReturn(Optional.of(user));

        when(user.getTenant()).thenReturn(userTenant);
        when(userTenant.getId()).thenReturn(999L);

        assertThrows(
                IllegalArgumentException.class,
                () -> service.createImportJob(
                        tenantId, userId, mappingId,
                        storedFile, false, null, null, 100L
                )
        );

        verifyNoInteractions(mappingRepository);
        verify(importJobRepository, never()).save(any());
    }

    @Test
    void shouldThrowWhenMappingDoesNotExistForTenant() {
        when(tenantRepository.findById(tenantId))
                .thenReturn(Optional.of(tenant));

        when(appUserRepository.findById(userId))
                .thenReturn(Optional.of(user));

        when(user.getTenant()).thenReturn(userTenant);
        when(userTenant.getId()).thenReturn(tenantId);

        when(mappingRepository.findByIdAndTenantId(mappingId, tenantId))
                .thenReturn(Optional.empty());

        assertThrows(
                EntityNotFoundException.class,
                () -> service.createImportJob(
                        tenantId, userId, mappingId,
                        storedFile, false, null, null, 100L
                )
        );

        verify(importJobRepository, never()).save(any());
        verifyNoInteractions(importOutboxRepository, idempotencyRepository);
    }
}


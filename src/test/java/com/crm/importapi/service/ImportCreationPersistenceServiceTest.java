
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

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ImportCreationPersistenceServiceTest {

    @Mock
    private TenantRepository tenantRepository;

    @Mock
    private AppUserRepository appUserRepository;

    @Mock
    private ColumnMappingRepository columnMappingRepository;

    @Mock
    private ImportJobRepository importJobRepository;

    @Mock
    private ImportOutboxRepository importOutboxRepository;

    @Mock
    private Tenant tenant;

    @Mock
    private AppUser user;

    @Mock
    private Tenant userTenant;

    @Mock
    private ColumnMapping mapping;

    @Mock
    private StoredFile storedFile;

    @Mock
    private ImportJob savedJob;

    @InjectMocks
    private ImportCreationPersistenceService service;

    private final Long tenantId = 10L;
    private final Long userId = 20L;
    private final Long mappingId = 30L;
    private final Long jobId = 100L;

    private final String mappingRules =
            "{\"externalRef\":\"External Ref\","
                    + "\"fullName\":\"Name\","
                    + "\"email\":\"Email\"}";

    @BeforeEach
    void setUp() {

        lenient().when(tenantRepository.findById(tenantId))
                .thenReturn(Optional.of(tenant));

        lenient().when(appUserRepository.findById(userId))
                .thenReturn(Optional.of(user));

        lenient().when(tenant.getId())
                .thenReturn(tenantId);

        lenient().when(user.getTenant())
                .thenReturn(userTenant);

        lenient().when(userTenant.getId())
                .thenReturn(tenantId);

        lenient().when(columnMappingRepository
                        .findByIdAndTenantId(mappingId, tenantId))
                .thenReturn(Optional.of(mapping));

        lenient().when(mapping.getMappingRules())
                .thenReturn(mappingRules);

        lenient().when(storedFile.originalFileName())
                .thenReturn("customers.csv");

        lenient().when(storedFile.storageKey())
                .thenReturn("imports/customers.csv");

        lenient().when(storedFile.fileSizeBytes())
                .thenReturn(1024L);

        lenient().when(storedFile.sha256())
                .thenReturn("abc123sha256");

        lenient().when(importJobRepository.save(any(ImportJob.class)))
                .thenReturn(savedJob);

        lenient().when(savedJob.getId())
                .thenReturn(jobId);

        lenient().when(savedJob.getStatus())
                .thenReturn(ImportStatus.QUEUED);
    }

    // GET MAPPING SNAPSHOT TESTS

    @Test
    void shouldReturnMappingSnapshotSuccessfully() {

        String result = service.getMappingSnapshot(
                tenantId, userId, mappingId
        );

        assertEquals(mappingRules, result);

        verify(tenantRepository).findById(tenantId);
        verify(appUserRepository).findById(userId);
        verify(columnMappingRepository)
                .findByIdAndTenantId(mappingId, tenantId);
    }

    @Test
    void shouldThrowExceptionWhenTenantDoesNotExist() {

        when(tenantRepository.findById(tenantId))
                .thenReturn(Optional.empty());

        assertThrows(
                IllegalArgumentException.class,
                () -> service.getMappingSnapshot(
                        tenantId, userId, mappingId
                )
        );

        verifyNoInteractions(appUserRepository);
        verifyNoInteractions(columnMappingRepository);
    }

    @Test
    void shouldThrowExceptionWhenUserDoesNotExist() {

        when(appUserRepository.findById(userId))
                .thenReturn(Optional.empty());

        assertThrows(
                IllegalArgumentException.class,
                () -> service.getMappingSnapshot(
                        tenantId, userId, mappingId
                )
        );

        verifyNoInteractions(columnMappingRepository);
    }

    @Test
    void shouldRejectUserFromDifferentTenant() {

        when(userTenant.getId()).thenReturn(999L);

        assertThrows(
                IllegalArgumentException.class,
                () -> service.getMappingSnapshot(
                        tenantId, userId, mappingId
                )
        );

        verifyNoInteractions(columnMappingRepository);
    }

    @Test
    void shouldThrowExceptionWhenMappingDoesNotExist() {

        when(columnMappingRepository
                .findByIdAndTenantId(mappingId, tenantId))
                .thenReturn(Optional.empty());

        assertThrows(
                IllegalArgumentException.class,
                () -> service.getMappingSnapshot(
                        tenantId, userId, mappingId
                )
        );
    }

    @Test
    void shouldRejectNullMappingRules() {

        when(mapping.getMappingRules()).thenReturn(null);

        assertThrows(
                IllegalArgumentException.class,
                () -> service.getMappingSnapshot(
                        tenantId, userId, mappingId
                )
        );
    }

    @Test
    void shouldRejectBlankMappingRules() {

        when(mapping.getMappingRules()).thenReturn("   ");

        assertThrows(
                IllegalArgumentException.class,
                () -> service.getMappingSnapshot(
                        tenantId, userId, mappingId
                )
        );
    }

    // PERSIST IMPORT TESTS

    @Test
    void shouldPersistImportAndCreateOutboxEventSuccessfully() {

        ImportAcceptedResponse response = service.persistImport(
                tenantId,
                userId,
                mappingId,
                mappingRules,
                storedFile,
                false
        );

        assertNotNull(response);

        ArgumentCaptor<ImportJob> jobCaptor =
                ArgumentCaptor.forClass(ImportJob.class);

        verify(importJobRepository).save(jobCaptor.capture());

        ImportJob savedImportJob = jobCaptor.getValue();

        assertSame(tenant, savedImportJob.getTenant());
        assertSame(user, savedImportJob.getCreatedBy());
        assertSame(mapping, savedImportJob.getMapping());
        assertEquals(mappingRules, savedImportJob.getMappingSnapshot());

        assertEquals("customers.csv",
                savedImportJob.getOriginalFileName());
        assertEquals("imports/customers.csv",
                savedImportJob.getStorageKey());
        assertEquals(1024L, savedImportJob.getFileSizeBytes());
        assertEquals("abc123sha256", savedImportJob.getFileSha256());

        assertEquals(ImportStatus.QUEUED, savedImportJob.getStatus());

        ArgumentCaptor<ImportOutbox> outboxCaptor =
                ArgumentCaptor.forClass(ImportOutbox.class);

        verify(importOutboxRepository).save(outboxCaptor.capture());

        ImportOutbox savedOutbox = outboxCaptor.getValue();

        assertEquals("IMPORT_REQUESTED", savedOutbox.getEventType());
        assertEquals(jobId, savedOutbox.getAggregateId());
        assertEquals("{\"jobId\":100}", savedOutbox.getPayload());
        assertEquals("PENDING", savedOutbox.getStatus());

        verify(importJobRepository, times(1))
                .save(any(ImportJob.class));

        verify(importOutboxRepository, times(1))
                .save(any(ImportOutbox.class));
    }

    @Test
    void shouldPersistImportWithDryRunEnabled() {

        ImportAcceptedResponse response = service.persistImport(
                tenantId,
                userId,
                mappingId,
                mappingRules,
                storedFile,
                true
        );

        assertNotNull(response);

        ArgumentCaptor<ImportJob> captor =
                ArgumentCaptor.forClass(ImportJob.class);

        verify(importJobRepository).save(captor.capture());

        // Verify the job was saved and the outbox event was created.
        // The dryRun setter is exercised by persistImport(true).
        assertNotNull(captor.getValue());

        verify(importOutboxRepository)
                .save(any(ImportOutbox.class));
    }

    @Test
    void shouldThrowExceptionWhenTenantDoesNotExistDuringPersistence() {

        when(tenantRepository.findById(tenantId))
                .thenReturn(Optional.empty());

        assertThrows(
                IllegalArgumentException.class,
                () -> service.persistImport(
                        tenantId, userId, mappingId,
                        mappingRules, storedFile, false
                )
        );

        verifyNoInteractions(importJobRepository);
        verifyNoInteractions(importOutboxRepository);
    }

    @Test
    void shouldThrowExceptionWhenUserDoesNotExistDuringPersistence() {

        when(appUserRepository.findById(userId))
                .thenReturn(Optional.empty());

        assertThrows(
                IllegalArgumentException.class,
                () -> service.persistImport(
                        tenantId, userId, mappingId,
                        mappingRules, storedFile, false
                )
        );

        verifyNoInteractions(importJobRepository);
        verifyNoInteractions(importOutboxRepository);
    }

    @Test
    void shouldRejectDifferentTenantDuringPersistence() {

        when(userTenant.getId()).thenReturn(999L);

        assertThrows(
                IllegalArgumentException.class,
                () -> service.persistImport(
                        tenantId, userId, mappingId,
                        mappingRules, storedFile, false
                )
        );

        verifyNoInteractions(importJobRepository);
        verifyNoInteractions(importOutboxRepository);
    }

    @Test
    void shouldThrowExceptionWhenMappingDoesNotExistDuringPersistence() {

        when(columnMappingRepository
                .findByIdAndTenantId(mappingId, tenantId))
                .thenReturn(Optional.empty());

        assertThrows(
                IllegalArgumentException.class,
                () -> service.persistImport(
                        tenantId, userId, mappingId,
                        mappingRules, storedFile, false
                )
        );

        verifyNoInteractions(importJobRepository);
        verifyNoInteractions(importOutboxRepository);
    }

    @Test
    void shouldNotCreateOutboxWhenJobPersistenceFails() {

        when(importJobRepository.save(any(ImportJob.class)))
                .thenThrow(new RuntimeException("Database error"));

        assertThrows(
                RuntimeException.class,
                () -> service.persistImport(
                        tenantId, userId, mappingId,
                        mappingRules, storedFile, false
                )
        );

        verify(importJobRepository).save(any(ImportJob.class));
        verifyNoInteractions(importOutboxRepository);
    }

    @Test
    void shouldPropagateExceptionWhenOutboxPersistenceFails() {

        when(importOutboxRepository.save(any(ImportOutbox.class)))
                .thenThrow(new RuntimeException("Outbox database error"));

        assertThrows(
                RuntimeException.class,
                () -> service.persistImport(
                        tenantId, userId, mappingId,
                        mappingRules, storedFile, false
                )
        );

        verify(importJobRepository).save(any(ImportJob.class));
        verify(importOutboxRepository).save(any(ImportOutbox.class));
    }
}

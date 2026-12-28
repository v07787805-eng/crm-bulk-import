package com.crm.importapi.entity;

import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

class EntityCoverageTest {

    @Test
    void importJobUncoveredGettersAndSetters() {
        ImportJob job = new ImportJob();
        job.onCreate();
        job.onUpdate();
        LocalDateTime now = LocalDateTime.now();
        job.setStartedAt(now);
        job.setFailureReason("Lease expired");

        assertEquals("Lease expired", job.getFailureReason());
        assertEquals(now, job.getStartedAt());
        assertNotNull(job.getUpdatedAt());
        assertNull(job.getNextAttemptAt());
    }

    @Test
    void customerLifecycleAndGetters() {
        Customer customer = new Customer();
        customer.onCreate();
        assertNotNull(customer.getCreatedAt());
        assertNotNull(customer.getUpdatedAt());

        LocalDateTime beforeUpdate = customer.getUpdatedAt();
        customer.onUpdate();
        assertNotNull(customer.getUpdatedAt());
        assertNull(customer.getId());
        assertNotNull(beforeUpdate);
    }

    @Test
    void importOutboxLifecycleBothBranchesAndGetters() {
        ImportOutbox outboxWithNullNext = new ImportOutbox();
        outboxWithNullNext.onCreate();
        assertNotNull(outboxWithNullNext.getCreatedAt());
        assertNotNull(outboxWithNullNext.getNextAttemptAt());

        LocalDateTime presetNext = LocalDateTime.now().plusMinutes(5);
        ImportOutbox outboxWithPresetNext = new ImportOutbox();
        outboxWithPresetNext.setNextAttemptAt(presetNext);
        outboxWithPresetNext.onCreate();
        assertEquals(presetNext, outboxWithPresetNext.getNextAttemptAt());

        LocalDateTime published = LocalDateTime.now();
        outboxWithPresetNext.setPublishedAt(published);
        assertEquals(published, outboxWithPresetNext.getPublishedAt());
    }

    @Test
    void importIdempotencyLifecycleAndGetters() {
        ImportIdempotency idempotency = new ImportIdempotency();
        idempotency.onCreate();
        assertNotNull(idempotency.getCreatedAt());
        assertNull(idempotency.getId());
    }

    @Test
    void importCheckpointGetters() {
        ImportCheckpoint checkpoint = new ImportCheckpoint();
        checkpoint.updateTimestamp();
        assertNull(checkpoint.getId());
        assertNotNull(checkpoint.getUpdatedAt());
    }

    @Test
    void columnMappingLifecycleAndGetters() {
        ColumnMapping mapping = new ColumnMapping();
        mapping.onCreate();
        assertNotNull(mapping.getCreatedAt());
        assertNotNull(mapping.getUpdatedAt());

        mapping.onUpdate();
        assertNotNull(mapping.getUpdatedAt());
    }

    @Test
    void importRowLifecycleAndGetters() {
        ImportJob job = new ImportJob();
        ImportRow row = new ImportRow();
        row.setJob(job);
        row.onCreate();

        assertNull(row.getId());
        assertSame(job, row.getJob());
        assertNotNull(row.getProcessedAt());
    }

    @Test
    void importErrorLifecycleAndGetters() {
        ImportJob job = new ImportJob();
        ImportError error = new ImportError();
        error.setJob(job);
        error.onCreate();

        assertNull(error.getId());
        assertSame(job, error.getJob());
        assertNotNull(error.getCreatedAt());
    }

    @Test
    void tenantAndAppUserCreatedAtGetters() {
        Tenant tenant = new Tenant();
        assertNull(tenant.getCreatedAt());

        AppUser user = new AppUser();
        assertNull(user.getCreatedAt());
    }
}

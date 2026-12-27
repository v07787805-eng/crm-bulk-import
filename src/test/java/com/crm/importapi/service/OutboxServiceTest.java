
package com.crm.importapi.service;

import com.crm.importapi.entity.ImportOutbox;
import com.crm.importapi.repository.ImportOutboxRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.time.LocalDateTime;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OutboxServiceTest {

    @Mock
    private ImportOutboxRepository outboxRepository;

    @InjectMocks
    private OutboxService outboxService;

    private ImportOutbox createEvent(int attemptCount) {
        ImportOutbox event = new ImportOutbox();
        event.setAttemptCount(attemptCount);
        event.setStatus("PENDING");
        return event;
    }

    @Test
    void claimPendingEventsShouldReturnAvailableEvents() {

        List<ImportOutbox> events = List.of(
                createEvent(0),
                createEvent(1)
        );

        when(outboxRepository.findAvailableEvents(
                any(LocalDateTime.class),
                any(Pageable.class)
        )).thenReturn(events);

        List<ImportOutbox> result =
                outboxService.claimPendingEvents();

        assertEquals(2, result.size());
        assertSame(events, result);

        verify(outboxRepository).saveAll(events);
    }

    @Test
    void claimPendingEventsShouldUseBatchSizeOf50() {

        when(outboxRepository.findAvailableEvents(
                any(LocalDateTime.class),
                any(Pageable.class)
        )).thenReturn(new ArrayList<>());

        outboxService.claimPendingEvents();

        ArgumentCaptor<Pageable> pageableCaptor =
                ArgumentCaptor.forClass(Pageable.class);

        verify(outboxRepository).findAvailableEvents(
                any(LocalDateTime.class),
                pageableCaptor.capture()
        );

        assertEquals(
                PageRequest.of(0, 50),
                pageableCaptor.getValue()
        );
    }

    @Test
    void claimPendingEventsShouldAssignWorkerId() {

        ImportOutbox event = createEvent(0);

        when(outboxRepository.findAvailableEvents(
                any(LocalDateTime.class),
                any(Pageable.class)
        )).thenReturn(List.of(event));

        outboxService.claimPendingEvents();

        assertNotNull(event.getWorkerId());
        assertTrue(
                event.getWorkerId().startsWith("outbox-worker-")
        );

        assertEquals(
                outboxService.getWorkerId(),
                event.getWorkerId()
        );
    }

    @Test
    void claimPendingEventsShouldAssignTwoMinuteLease() {

        ImportOutbox event = createEvent(0);

        when(outboxRepository.findAvailableEvents(
                any(LocalDateTime.class),
                any(Pageable.class)
        )).thenReturn(List.of(event));

        LocalDateTime beforeCall = LocalDateTime.now();

        outboxService.claimPendingEvents();

        LocalDateTime afterCall = LocalDateTime.now();

        assertNotNull(event.getLeaseUntil());

        assertFalse(
                event.getLeaseUntil().isBefore(
                        beforeCall.plus(Duration.ofMinutes(2))
                )
        );

        assertFalse(
                event.getLeaseUntil().isAfter(
                        afterCall.plus(Duration.ofMinutes(2))
                )
        );
    }

    @Test
    void claimPendingEventsShouldIncrementAttemptCount() {

        ImportOutbox event = createEvent(3);

        when(outboxRepository.findAvailableEvents(
                any(LocalDateTime.class),
                any(Pageable.class)
        )).thenReturn(List.of(event));

        outboxService.claimPendingEvents();

        assertEquals(4, event.getAttemptCount());
    }

    @Test
    void claimPendingEventsShouldHandleEmptyEventList() {

        when(outboxRepository.findAvailableEvents(
                any(LocalDateTime.class),
                any(Pageable.class)
        )).thenReturn(List.of());

        List<ImportOutbox> result =
                outboxService.claimPendingEvents();

        assertNotNull(result);
        assertTrue(result.isEmpty());

        verify(outboxRepository).saveAll(anyList());
    }

    @Test
    void getWorkerIdShouldReturnSameIdForSameInstance() {

        String firstWorkerId = outboxService.getWorkerId();
        String secondWorkerId = outboxService.getWorkerId();

        assertNotNull(firstWorkerId);
        assertEquals(firstWorkerId, secondWorkerId);
        assertTrue(firstWorkerId.startsWith("outbox-worker-"));
    }
}

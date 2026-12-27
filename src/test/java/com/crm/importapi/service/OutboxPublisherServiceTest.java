
package com.crm.importapi.service;

import com.crm.importapi.entity.ImportOutbox;
import com.crm.importapi.messaging.MessagePublisher;
import com.crm.importapi.repository.ImportOutboxRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OutboxPublisherServiceTest {

    @Mock
    private OutboxService outboxService;

    @Mock
    private ImportOutboxRepository outboxRepository;

    @Mock
    private MessagePublisher messagePublisher;

    @InjectMocks
    private OutboxPublisherService outboxPublisherService;

    private ImportOutbox createEvent(
            Long id,
            Long aggregateId,
            int attempts
    ) {
        ImportOutbox event = new ImportOutbox();
        event.setId(id);
        event.setAggregateId(aggregateId);
        event.setAttemptCount(attempts);
        event.setStatus("PENDING");
        return event;
    }

    @BeforeEach
    void setUp() {
        when(outboxService.getWorkerId())
                .thenReturn("test-outbox-worker");
    }

    @Test
    void publishPendingEventsShouldPublishSuccessfully() {

        ImportOutbox event = createEvent(1L, 100L, 1);

        when(outboxService.claimPendingEvents())
                .thenReturn(List.of(event));

        when(outboxRepository.markPublished(
                eq(1L),
                eq("test-outbox-worker"),
                any(LocalDateTime.class)
        )).thenReturn(1);

        assertDoesNotThrow(
                () -> outboxPublisherService.publishPendingEvents()
        );

        verify(messagePublisher).publish("{\"jobId\":100}");

        verify(outboxRepository).markPublished(
                eq(1L),
                eq("test-outbox-worker"),
                any(LocalDateTime.class)
        );

        verify(outboxRepository, never()).scheduleRetry(
                anyLong(),
                anyString(),
                any(LocalDateTime.class),
                any(LocalDateTime.class),
                anyString()
        );
    }

    @Test
    void publishPendingEventsShouldHandleEmptyEventList() {

        when(outboxService.claimPendingEvents())
                .thenReturn(List.of());

        assertDoesNotThrow(
                () -> outboxPublisherService.publishPendingEvents()
        );

        verifyNoInteractions(messagePublisher);
        verify(outboxRepository, never()).markPublished(
                anyLong(),
                anyString(),
                any(LocalDateTime.class)
        );
    }

    @Test
    void publishPendingEventsShouldNotRetryWhenOwnershipIsLostAfterPublishing() {

        ImportOutbox event = createEvent(2L, 200L, 1);

        when(outboxService.claimPendingEvents())
                .thenReturn(List.of(event));

        when(outboxRepository.markPublished(
                eq(2L),
                eq("test-outbox-worker"),
                any(LocalDateTime.class)
        )).thenReturn(0);

        assertDoesNotThrow(
                () -> outboxPublisherService.publishPendingEvents()
        );

        verify(messagePublisher).publish("{\"jobId\":200}");

        verify(outboxRepository, never()).scheduleRetry(
                anyLong(),
                anyString(),
                any(LocalDateTime.class),
                any(LocalDateTime.class),
                anyString()
        );
    }

    @Test
    void publishFailureShouldScheduleRetryAfter30Seconds() {

        ImportOutbox event = createEvent(3L, 300L, 1);

        when(outboxService.claimPendingEvents())
                .thenReturn(List.of(event));

        doThrow(new RuntimeException("Queue unavailable"))
                .when(messagePublisher)
                .publish(anyString());

        when(outboxRepository.scheduleRetry(
                eq(3L),
                eq("test-outbox-worker"),
                any(LocalDateTime.class),
                any(LocalDateTime.class),
                eq("PENDING")
        )).thenReturn(1);

        LocalDateTime beforeCall = LocalDateTime.now();

        outboxPublisherService.publishPendingEvents();

        LocalDateTime afterCall = LocalDateTime.now();

        ArgumentCaptor<LocalDateTime> retryTimeCaptor =
                ArgumentCaptor.forClass(LocalDateTime.class);

        verify(outboxRepository).scheduleRetry(
                eq(3L),
                eq("test-outbox-worker"),
                any(LocalDateTime.class),
                retryTimeCaptor.capture(),
                eq("PENDING")
        );

        LocalDateTime retryTime = retryTimeCaptor.getValue();

        assertFalse(
                retryTime.isBefore(beforeCall.plusSeconds(30))
        );

        assertFalse(
                retryTime.isAfter(afterCall.plusSeconds(30))
        );
    }

    @Test
    void publishFailureOnSecondAttemptShouldRetryAfter60Seconds() {

        ImportOutbox event = createEvent(4L, 400L, 2);

        when(outboxService.claimPendingEvents())
                .thenReturn(List.of(event));

        doThrow(new RuntimeException("Queue unavailable"))
                .when(messagePublisher)
                .publish(anyString());

        when(outboxRepository.scheduleRetry(
                eq(4L),
                eq("test-outbox-worker"),
                any(LocalDateTime.class),
                any(LocalDateTime.class),
                eq("PENDING")
        )).thenReturn(1);

        LocalDateTime beforeCall = LocalDateTime.now();

        outboxPublisherService.publishPendingEvents();

        LocalDateTime afterCall = LocalDateTime.now();

        ArgumentCaptor<LocalDateTime> retryTimeCaptor =
                ArgumentCaptor.forClass(LocalDateTime.class);

        verify(outboxRepository).scheduleRetry(
                eq(4L),
                eq("test-outbox-worker"),
                any(LocalDateTime.class),
                retryTimeCaptor.capture(),
                eq("PENDING")
        );

        LocalDateTime retryTime = retryTimeCaptor.getValue();

        assertFalse(
                retryTime.isBefore(beforeCall.plusSeconds(60))
        );

        assertFalse(
                retryTime.isAfter(afterCall.plusSeconds(60))
        );
    }

    @Test
    void publishFailureAfterSixthAttemptShouldUseMaximumDelay() {

        ImportOutbox event = createEvent(5L, 500L, 6);

        when(outboxService.claimPendingEvents())
                .thenReturn(List.of(event));

        doThrow(new RuntimeException("Queue unavailable"))
                .when(messagePublisher)
                .publish(anyString());

        when(outboxRepository.scheduleRetry(
                eq(5L),
                eq("test-outbox-worker"),
                any(LocalDateTime.class),
                any(LocalDateTime.class),
                eq("PENDING")
        )).thenReturn(1);

        LocalDateTime beforeCall = LocalDateTime.now();

        outboxPublisherService.publishPendingEvents();

        LocalDateTime afterCall = LocalDateTime.now();

        ArgumentCaptor<LocalDateTime> retryTimeCaptor =
                ArgumentCaptor.forClass(LocalDateTime.class);

        verify(outboxRepository).scheduleRetry(
                eq(5L),
                eq("test-outbox-worker"),
                any(LocalDateTime.class),
                retryTimeCaptor.capture(),
                eq("PENDING")
        );

        LocalDateTime retryTime = retryTimeCaptor.getValue();

        assertFalse(
                retryTime.isBefore(beforeCall.plusSeconds(900))
        );

        assertFalse(
                retryTime.isAfter(afterCall.plusSeconds(900))
        );
    }

    @Test
    void publishFailureAfterMaximumAttemptsShouldMarkEventFailed() {

        ImportOutbox event = createEvent(6L, 600L, 10);

        when(outboxService.claimPendingEvents())
                .thenReturn(List.of(event));

        doThrow(new RuntimeException("Queue unavailable"))
                .when(messagePublisher)
                .publish(anyString());

        when(outboxRepository.scheduleRetry(
                eq(6L),
                eq("test-outbox-worker"),
                any(LocalDateTime.class),
                any(LocalDateTime.class),
                eq("FAILED")
        )).thenReturn(1);

        outboxPublisherService.publishPendingEvents();

        verify(outboxRepository).scheduleRetry(
                eq(6L),
                eq("test-outbox-worker"),
                any(LocalDateTime.class),
                any(LocalDateTime.class),
                eq("FAILED")
        );
    }

    @Test
    void publishFailureShouldHandleLostWorkerOwnership() {

        ImportOutbox event = createEvent(7L, 700L, 1);

        when(outboxService.claimPendingEvents())
                .thenReturn(List.of(event));

        doThrow(new RuntimeException("Queue unavailable"))
                .when(messagePublisher)
                .publish(anyString());

        when(outboxRepository.scheduleRetry(
                eq(7L),
                eq("test-outbox-worker"),
                any(LocalDateTime.class),
                any(LocalDateTime.class),
                eq("PENDING")
        )).thenReturn(0);

        assertDoesNotThrow(
                () -> outboxPublisherService.publishPendingEvents()
        );

        verify(outboxRepository).scheduleRetry(
                eq(7L),
                eq("test-outbox-worker"),
                any(LocalDateTime.class),
                any(LocalDateTime.class),
                eq("PENDING")
        );
    }
}

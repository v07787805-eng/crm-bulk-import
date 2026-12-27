package com.crm.importapi.service;

import com.crm.importapi.entity.ImportOutbox;
import com.crm.importapi.messaging.MessagePublisher;
import com.crm.importapi.repository.ImportOutboxRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

@Service
public class OutboxPublisherService {

    private static final Logger log =
            LoggerFactory.getLogger(OutboxPublisherService.class);

    private static final int MAX_ATTEMPTS = 10;

    private final OutboxService outboxService;
    private final ImportOutboxRepository outboxRepository;
    private final MessagePublisher messagePublisher;

    public OutboxPublisherService(
            OutboxService outboxService,
            ImportOutboxRepository outboxRepository,
            MessagePublisher messagePublisher
    ) {
        this.outboxService = outboxService;
        this.outboxRepository = outboxRepository;
        this.messagePublisher = messagePublisher;
    }

    public void publishPendingEvents() {

        List<ImportOutbox> events =
                outboxService.claimPendingEvents();

        String workerId = outboxService.getWorkerId();

        for (ImportOutbox event : events) {
            publishEvent(event, workerId);
        }
    }

    private void publishEvent(
            ImportOutbox event,
            String workerId
    ) {
        try {
            // The queue receives only the import job ID.
            String message = "{\"jobId\":" +
                    event.getAggregateId() + "}";

            messagePublisher.publish(message);

            int updated = outboxRepository.markPublished(
                    event.getId(),
                    workerId,
                    LocalDateTime.now()
            );

            if (updated == 0) {
                log.warn(
                        "Could not mark outbox event {} as published. "
                                + "Worker ownership may have expired.",
                        event.getId()
                );
            } else {
                log.info(
                        "Outbox event {} published successfully.",
                        event.getId()
                );
            }

        } catch (Exception exception) {

            log.error(
                    "Failed to publish outbox event {}",
                    event.getId(),
                    exception
            );

            handleFailure(event, workerId);
        }
    }

    private void handleFailure(
            ImportOutbox event,
            String workerId
    ) {
        int attempts = event.getAttemptCount();

        LocalDateTime now = LocalDateTime.now();

        if (attempts >= MAX_ATTEMPTS) {

            int updated = outboxRepository.scheduleRetry(
                    event.getId(),
                    workerId,
                    now,
                    now,
                    "FAILED"
            );

            if (updated > 0) {
                log.error(
                        "Outbox event {} permanently failed after {} attempts.",
                        event.getId(),
                        attempts
                );
            }

            return;
        }

        long delaySeconds = calculateRetryDelay(attempts);

        LocalDateTime nextAttempt =
                now.plusSeconds(delaySeconds);

        int updated = outboxRepository.scheduleRetry(
                event.getId(),
                workerId,
                now,
                nextAttempt,
                "PENDING"
        );

        if (updated > 0) {
            log.warn(
                    "Outbox event {} scheduled for retry in {} seconds.",
                    event.getId(),
                    delaySeconds
            );
        } else {
            log.warn(
                    "Could not schedule retry for event {}. "
                            + "Worker ownership may have expired.",
                    event.getId()
            );
        }
    }

    private long calculateRetryDelay(int attempts) {

        int exponent = Math.min(attempts - 1, 5);

        return Math.min(
                30L * (1L << exponent),
                900L
        );
    }
}

package com.crm.importapi.service;

import com.crm.importapi.entity.ImportOutbox;
import com.crm.importapi.repository.ImportOutboxRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Service
public class OutboxService {

    private static final int DEFAULT_BATCH_SIZE = 50;

    private static final Duration LEASE_DURATION =
            Duration.ofMinutes(2);

    private final ImportOutboxRepository outboxRepository;

    // Unique identity for this running application instance.
    private final String workerId =
            "outbox-worker-" + UUID.randomUUID();

    public OutboxService(ImportOutboxRepository outboxRepository) {
        this.outboxRepository = outboxRepository;
    }

    @Transactional
    public List<ImportOutbox> claimPendingEvents() {

        LocalDateTime now = LocalDateTime.now();

        // Find events that are ready to be processed.
        List<ImportOutbox> events =
                outboxRepository.findAvailableEvents(
                        now,
                        PageRequest.of(0, DEFAULT_BATCH_SIZE)
                );

        // Assign ownership and lease to this worker.
        for (ImportOutbox event : events) {

            event.setWorkerId(workerId);

            event.setLeaseUntil(
                    now.plus(LEASE_DURATION)
            );

            event.setAttemptCount(
                    event.getAttemptCount() + 1
            );
        }

        // Persist the claims before the transaction commits.
        outboxRepository.saveAll(events);

        return events;
    }

    public String getWorkerId() {
        return workerId;
    }
}

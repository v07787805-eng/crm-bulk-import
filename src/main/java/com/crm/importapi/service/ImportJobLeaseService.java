
package com.crm.importapi.service;

import com.crm.importapi.enums.ImportStatus;
import com.crm.importapi.repository.ImportJobRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;

@Service
public class ImportJobLeaseService {

    private static final Duration LEASE_DURATION =
            Duration.ofMinutes(2);

    private final ImportJobRepository importJobRepository;

    public ImportJobLeaseService(
            ImportJobRepository importJobRepository
    ) {
        this.importJobRepository = importJobRepository;
    }

    @Transactional
    public boolean renewLease(
            Long jobId,
            String workerId,
            String leaseToken
    ) {
        LocalDateTime now = LocalDateTime.now();

        int updated = importJobRepository.renewLease(
                jobId,
                workerId,
                leaseToken,
                ImportStatus.PROCESSING,
                now,
                now.plus(LEASE_DURATION)
        );

        return updated == 1;
    }
}

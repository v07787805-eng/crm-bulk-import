package com.crm.importapi.repository;

import com.crm.importapi.entity.ImportOutbox;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

public interface ImportOutboxRepository
        extends JpaRepository<ImportOutbox, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT o
            FROM ImportOutbox o
            WHERE o.status = 'PENDING'
              AND o.nextAttemptAt <= :now
              AND (o.leaseUntil IS NULL OR o.leaseUntil < :now)
            ORDER BY o.id
            """)
    List<ImportOutbox> findAvailableEvents(
            @Param("now") LocalDateTime now,
            Pageable pageable
    );

    @Modifying
    @Transactional
    @Query("""
            UPDATE ImportOutbox o
            SET o.status = 'PUBLISHED',
                o.publishedAt = :now,
                o.workerId = NULL,
                o.leaseUntil = NULL
            WHERE o.id = :id
              AND o.status = 'PENDING'
              AND o.workerId = :workerId
              AND o.leaseUntil > :now
            """)
    int markPublished(
            @Param("id") Long id,
            @Param("workerId") String workerId,
            @Param("now") LocalDateTime now
    );

    @Modifying
    @Transactional
    @Query("""
            UPDATE ImportOutbox o
            SET o.status = :newStatus,
                o.nextAttemptAt = :nextAttemptAt,
                o.workerId = NULL,
                o.leaseUntil = NULL
            WHERE o.id = :id
              AND o.status = 'PENDING'
              AND o.workerId = :workerId
              AND o.leaseUntil > :now
            """)
    int scheduleRetry(
            @Param("id") Long id,
            @Param("workerId") String workerId,
            @Param("now") LocalDateTime now,
            @Param("nextAttemptAt") LocalDateTime nextAttemptAt,
            @Param("newStatus") String newStatus
    );
}
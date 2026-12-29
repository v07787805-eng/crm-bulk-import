
package com.crm.importapi.repository;

import com.crm.importapi.entity.ImportJob;
import com.crm.importapi.enums.ImportStatus;

import jakarta.persistence.LockModeType;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface ImportJobRepository extends JpaRepository<ImportJob, Long> {

    Optional<ImportJob> findByIdAndTenantId(Long id, Long tenantId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT j FROM ImportJob j WHERE j.id = :id AND j.tenant.id = :tenantId")
    Optional<ImportJob> findByIdAndTenantIdForUpdate(
            @Param("id") Long id,
            @Param("tenantId") Long tenantId
    );

    @Query("""
        SELECT CASE
            WHEN (j.cancelRequested = TRUE OR j.status = com.crm.importapi.enums.ImportStatus.CANCELLED)
            THEN TRUE
            ELSE FALSE
        END
        FROM ImportJob j
        WHERE j.id = :jobId
    """)
    boolean isCancellationRequested(@Param("jobId") Long jobId);

    List<ImportJob> findAllByTenantId(Long tenantId);

    List<ImportJob> findAllByTenantIdAndStatus(
            Long tenantId,
            ImportStatus status
    );

    // Import history with optional status and date filters.
    @Query("""
        SELECT j FROM ImportJob j
        WHERE j.tenant.id = :tenantId
          AND (:status IS NULL OR j.status = :status)
          AND (:fromDate IS NULL OR j.createdAt >= :fromDate)
          AND (:toDate IS NULL OR j.createdAt <= :toDate)
        ORDER BY j.createdAt DESC
    """)
    Page<ImportJob> findImportHistory(
            @Param("tenantId") Long tenantId,
            @Param("status") ImportStatus status,
            @Param("fromDate") LocalDateTime fromDate,
            @Param("toDate") LocalDateTime toDate,
            Pageable pageable
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT j FROM ImportJob j WHERE j.id = :jobId")
    Optional<ImportJob> findByIdForUpdate(
            @Param("jobId") Long jobId
    );

    @Modifying
    @Query("""
        UPDATE ImportJob j
        SET j.leaseUntil = :newLeaseUntil
        WHERE j.id = :jobId
          AND j.status = :status
          AND j.workerId = :workerId
          AND j.leaseToken = :leaseToken
          AND j.leaseUntil > :now
    """)
    int renewLease(
            @Param("jobId") Long jobId,
            @Param("workerId") String workerId,
            @Param("leaseToken") String leaseToken,
            @Param("status") ImportStatus status,
            @Param("now") LocalDateTime now,
            @Param("newLeaseUntil") LocalDateTime newLeaseUntil
    );

    @Modifying
    @Transactional
    @Query("""
        UPDATE ImportJob j
        SET j.status = :newStatus,
            j.completedAt = :now,
            j.workerId = NULL,
            j.leaseToken = NULL,
            j.leaseUntil = NULL
        WHERE j.id = :jobId
          AND j.status = :processingStatus
          AND j.cancelRequested = FALSE
          AND j.workerId = :workerId
          AND j.leaseToken = :leaseToken
          AND j.leaseUntil > :now
    """)
    int completeJob(
            @Param("jobId") Long jobId,
            @Param("workerId") String workerId,
            @Param("leaseToken") String leaseToken,
            @Param("processingStatus") ImportStatus processingStatus,
            @Param("newStatus") ImportStatus newStatus,
            @Param("now") LocalDateTime now
    );

    @Modifying
    @Transactional
    @Query("""
        UPDATE ImportJob j
        SET j.status = :cancelledStatus,
            j.cancelledAt = COALESCE(j.cancelledAt, :now),
            j.completedAt = :now,
            j.nextAttemptAt = NULL,
            j.workerId = NULL,
            j.leaseToken = NULL,
            j.leaseUntil = NULL
        WHERE j.id = :jobId
          AND j.status = :processingStatus
          AND j.cancelRequested = TRUE
          AND j.workerId = :workerId
          AND j.leaseToken = :leaseToken
    """)
    int cancelProcessingJob(
            @Param("jobId") Long jobId,
            @Param("workerId") String workerId,
            @Param("leaseToken") String leaseToken,
            @Param("processingStatus") ImportStatus processingStatus,
            @Param("cancelledStatus") ImportStatus cancelledStatus,
            @Param("now") LocalDateTime now
    );


    @Modifying
    @Query("""
    UPDATE ImportJob j
    SET j.status = :newStatus,
        j.failureReason = :failureReason,
        j.nextAttemptAt = :nextAttemptAt,
        j.workerId = NULL,
        j.leaseToken = NULL,
        j.leaseUntil = NULL
    WHERE j.id = :jobId
      AND j.status = :processingStatus
      AND j.workerId = :workerId
      AND j.leaseToken = :leaseToken
      AND j.leaseUntil > :now
""")
    int failJob(
            @Param("jobId") Long jobId,
            @Param("workerId") String workerId,
            @Param("leaseToken") String leaseToken,
            @Param("processingStatus") ImportStatus processingStatus,
            @Param("newStatus") ImportStatus newStatus,
            @Param("failureReason") String failureReason,
            @Param("nextAttemptAt") LocalDateTime nextAttemptAt,
            @Param("now") LocalDateTime now
    );


    @Query("""
        SELECT j.id
        FROM ImportJob j
        WHERE j.status = 'QUEUED'
          AND j.cancelRequested = FALSE
          AND (j.nextAttemptAt IS NULL OR j.nextAttemptAt <= :now)
        ORDER BY j.createdAt ASC
    """)
    List<Long> findQueuedJobIds(
            @Param("now") LocalDateTime now,
            Pageable pageable
    );


    @Modifying
    @Query("""
    UPDATE ImportJob j
    SET j.status = CASE
            WHEN j.attemptCount >= :maxAttempts
            THEN :failedStatus
            ELSE :queuedStatus
        END,
        j.failureReason = :failureReason,
        j.nextAttemptAt = CASE
            WHEN j.attemptCount >= :maxAttempts
            THEN NULL
            ELSE :retryAt
        END,
        j.completedAt = CASE
            WHEN j.attemptCount >= :maxAttempts
            THEN :now
            ELSE j.completedAt
        END,
        j.workerId = NULL,
        j.leaseToken = NULL,
        j.leaseUntil = NULL
    WHERE j.status = :processingStatus
      AND j.cancelRequested = FALSE
      AND (
          j.leaseUntil IS NULL
          OR j.leaseUntil <= :now
      )
""")
    int recoverExpiredJobs(
            @Param("processingStatus") ImportStatus processingStatus,
            @Param("queuedStatus") ImportStatus queuedStatus,
            @Param("failedStatus") ImportStatus failedStatus,
            @Param("maxAttempts") int maxAttempts,
            @Param("failureReason") String failureReason,
            @Param("retryAt") LocalDateTime retryAt,
            @Param("now") LocalDateTime now
    );

    @Modifying
    @Query("""
        UPDATE ImportJob j
        SET j.status = :cancelledStatus,
            j.cancelledAt = COALESCE(j.cancelledAt, :now),
            j.completedAt = :now,
            j.nextAttemptAt = NULL,
            j.workerId = NULL,
            j.leaseToken = NULL,
            j.leaseUntil = NULL
        WHERE j.status = :processingStatus
          AND j.cancelRequested = TRUE
          AND (
              j.leaseUntil IS NULL
              OR j.leaseUntil <= :now
          )
    """)
    int recoverExpiredCancelledJobs(
            @Param("processingStatus") ImportStatus processingStatus,
            @Param("cancelledStatus") ImportStatus cancelledStatus,
            @Param("now") LocalDateTime now
    );


    @Modifying
    @Query("""
        UPDATE ImportJob j
        SET j.status = :failedStatus,
            j.failureReason = :failureReason,
            j.workerId = NULL,
            j.leaseToken = NULL,
            j.leaseUntil = NULL,
            j.completedAt = :now
        WHERE j.id = :jobId
          AND j.status = :processingStatus
          AND j.workerId = :workerId
          AND j.leaseToken = :leaseToken
          AND j.leaseUntil > :now
    """)
    int markJobFailed(
            @Param("jobId") Long jobId,
            @Param("processingStatus") ImportStatus processingStatus,
            @Param("failedStatus") ImportStatus failedStatus,
            @Param("workerId") String workerId,
            @Param("leaseToken") String leaseToken,
            @Param("failureReason") String failureReason,
            @Param("now") LocalDateTime now
    );
}

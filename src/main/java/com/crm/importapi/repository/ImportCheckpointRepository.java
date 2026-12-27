
package com.crm.importapi.repository;

import com.crm.importapi.entity.ImportCheckpoint;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface ImportCheckpointRepository
        extends JpaRepository<ImportCheckpoint, Long> {

    Optional<ImportCheckpoint> findByJobId(Long jobId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
        SELECT c FROM ImportCheckpoint c
        WHERE c.job.id = :jobId
    """)
    Optional<ImportCheckpoint> findByJobIdForUpdate(
            @Param("jobId") Long jobId
    );
}

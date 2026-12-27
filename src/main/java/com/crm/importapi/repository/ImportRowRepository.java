package com.crm.importapi.repository;

import com.crm.importapi.entity.ImportRow;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Set;

public interface ImportRowRepository extends JpaRepository<ImportRow, Long> {

    List<ImportRow> findAllByJobId(Long jobId);

    boolean existsByJobIdAndExternalRef(Long jobId, String externalRef);

    @Query("""
        SELECT r.externalRef
        FROM ImportRow r
        WHERE r.job.id = :jobId
          AND r.externalRef IN :externalRefs
    """)
    Set<String> findExistingExternalRefsByJobIdAndExternalRefIn(
            @Param("jobId") Long jobId,
            @Param("externalRefs") Collection<String> externalRefs
    );
}

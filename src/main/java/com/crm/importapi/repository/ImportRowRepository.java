
package com.crm.importapi.repository;

import com.crm.importapi.entity.ImportRow;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ImportRowRepository extends JpaRepository<ImportRow, Long> {

    List<ImportRow> findAllByJobId(Long jobId);

    boolean existsByJobIdAndExternalRef(Long jobId, String externalRef);
}


package com.crm.importapi.repository;

import com.crm.importapi.entity.ImportError;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ImportErrorRepository
        extends JpaRepository<ImportError, Long> {

    Page<ImportError> findAllByJobId(Long jobId, Pageable pageable);
}

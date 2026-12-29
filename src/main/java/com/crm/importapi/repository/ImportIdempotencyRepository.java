
package com.crm.importapi.repository;

import com.crm.importapi.entity.ImportIdempotency;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface ImportIdempotencyRepository
        extends JpaRepository<ImportIdempotency, Long> {

    @EntityGraph(attributePaths = "job")
    Optional<ImportIdempotency> findByTenantIdAndIdempotencyKey(
            Long tenantId,
            String idempotencyKey
    );
}

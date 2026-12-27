
package com.crm.importapi.repository;

import com.crm.importapi.entity.ColumnMapping;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ColumnMappingRepository
        extends JpaRepository<ColumnMapping, Long> {

    List<ColumnMapping> findAllByTenantId(Long tenantId);

    Optional<ColumnMapping> findByIdAndTenantId(
            Long id,
            Long tenantId
    );

    boolean existsByTenantIdAndNameAndVersion(
            Long tenantId,
            String name,
            Integer version
    );
    Optional<ColumnMapping> findTopByTenantIdAndNameOrderByVersionDesc(
            Long tenantId,
            String name
    );
    Optional<ColumnMapping>
    findTopByTenantIdAndMappingFamilyIdOrderByVersionDesc(
            Long tenantId,
            String mappingFamilyId
    );

}

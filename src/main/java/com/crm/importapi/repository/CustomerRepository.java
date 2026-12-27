package com.crm.importapi.repository;

import com.crm.importapi.entity.Customer;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.Optional;
import java.util.Set;

public interface CustomerRepository extends JpaRepository<Customer, Long> {

    boolean existsByTenantIdAndExternalRef(
            Long tenantId,
            String externalRef
    );

    Optional<Customer> findByTenantIdAndExternalRef(
            Long tenantId,
            String externalRef
    );

    @Query("""
        SELECT c.externalRef
        FROM Customer c
        WHERE c.tenant.id = :tenantId
          AND c.externalRef IN :externalRefs
    """)
    Set<String> findExistingExternalRefsByTenantIdAndExternalRefIn(
            @Param("tenantId") Long tenantId,
            @Param("externalRefs") Collection<String> externalRefs
    );
}

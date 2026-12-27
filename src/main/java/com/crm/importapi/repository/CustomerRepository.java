
package com.crm.importapi.repository;

import com.crm.importapi.entity.Customer;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface CustomerRepository extends JpaRepository<Customer, Long> {

    boolean existsByTenantIdAndExternalRef(
            Long tenantId,
            String externalRef
    );

    Optional<Customer> findByTenantIdAndExternalRef(
            Long tenantId,
            String externalRef
    );
}

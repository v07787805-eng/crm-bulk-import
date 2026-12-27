
package com.crm.importapi.service;

import com.crm.importapi.entity.Customer;
import com.crm.importapi.entity.Tenant;
import com.crm.importapi.repository.CustomerRepository;
import com.crm.importapi.repository.TenantRepository;

import jakarta.persistence.EntityNotFoundException;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CustomerService {

    private final CustomerRepository customerRepository;
    private final TenantRepository tenantRepository;

    public CustomerService(
            CustomerRepository customerRepository,
            TenantRepository tenantRepository
    ) {
        this.customerRepository = customerRepository;
        this.tenantRepository = tenantRepository;
    }

    @Transactional(readOnly = true)
    public boolean existsByExternalRef(
            Long tenantId,
            String externalRef
    ) {
        return customerRepository.existsByTenantIdAndExternalRef(
                tenantId,
                externalRef
        );
    }

    @Transactional
    public Customer createCustomer(
            Long tenantId,
            String externalRef,
            String fullName,
            String email,
            String phone,
            String countryCode
    ) {

        if (customerRepository.existsByTenantIdAndExternalRef(
                tenantId, externalRef)) {

            throw new IllegalArgumentException(
                    "Customer already exists with external reference: "
                            + externalRef
            );
        }

        Tenant tenant = tenantRepository.findById(tenantId)
                .orElseThrow(() ->
                        new EntityNotFoundException("Tenant not found"));

        Customer customer = new Customer();

        customer.setTenant(tenant);
        customer.setExternalRef(externalRef);
        customer.setFullName(fullName);
        customer.setEmail(email);
        customer.setPhone(phone);
        customer.setCountryCode(countryCode);

        return customerRepository.save(customer);
    }
}

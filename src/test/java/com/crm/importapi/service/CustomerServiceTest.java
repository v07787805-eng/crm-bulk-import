
package com.crm.importapi.service;

import com.crm.importapi.entity.Customer;
import com.crm.importapi.entity.Tenant;
import com.crm.importapi.repository.CustomerRepository;
import com.crm.importapi.repository.TenantRepository;

import jakarta.persistence.EntityNotFoundException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class CustomerServiceTest {

    private CustomerRepository customerRepository;
    private TenantRepository tenantRepository;
    private CustomerService customerService;

    @BeforeEach
    void setUp() {
        customerRepository = mock(CustomerRepository.class);
        tenantRepository = mock(TenantRepository.class);

        customerService = new CustomerService(
                customerRepository,
                tenantRepository
        );
    }

    @Test
    void shouldCreateCustomerSuccessfully() {
        Long tenantId = 1L;
        String externalRef = "CUST-001";

        Tenant tenant = new Tenant();

        when(customerRepository.existsByTenantIdAndExternalRef(
                tenantId, externalRef
        )).thenReturn(false);

        when(tenantRepository.findById(tenantId))
                .thenReturn(Optional.of(tenant));

        when(customerRepository.save(any(Customer.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        Customer result = customerService.createCustomer(
                tenantId,
                externalRef,
                "John Doe",
                "john@example.com",
                "9876543210",
                "IN"
        );

        assertNotNull(result);
        assertSame(tenant, result.getTenant());
        assertEquals(externalRef, result.getExternalRef());
        assertEquals("John Doe", result.getFullName());
        assertEquals("john@example.com", result.getEmail());
        assertEquals("9876543210", result.getPhone());
        assertEquals("IN", result.getCountryCode());

        verify(customerRepository).existsByTenantIdAndExternalRef(
                tenantId, externalRef
        );
        verify(tenantRepository).findById(tenantId);
        verify(customerRepository).save(any(Customer.class));
    }

    @Test
    void shouldRejectDuplicateExternalReference() {
        Long tenantId = 1L;
        String externalRef = "CUST-001";

        when(customerRepository.existsByTenantIdAndExternalRef(
                tenantId, externalRef
        )).thenReturn(true);

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> customerService.createCustomer(
                        tenantId,
                        externalRef,
                        "John Doe",
                        "john@example.com",
                        "9876543210",
                        "IN"
                )
        );

        assertEquals(
                "Customer already exists with external reference: CUST-001",
                exception.getMessage()
        );

        verify(customerRepository, never()).save(any(Customer.class));
        verifyNoInteractions(tenantRepository);
    }

    @Test
    void shouldThrowWhenTenantDoesNotExist() {
        Long tenantId = 99L;
        String externalRef = "CUST-002";

        when(customerRepository.existsByTenantIdAndExternalRef(
                tenantId, externalRef
        )).thenReturn(false);

        when(tenantRepository.findById(tenantId))
                .thenReturn(Optional.empty());

        EntityNotFoundException exception = assertThrows(
                EntityNotFoundException.class,
                () -> customerService.createCustomer(
                        tenantId,
                        externalRef,
                        "Jane Doe",
                        "jane@example.com",
                        "9876543211",
                        "IN"
                )
        );

        assertEquals("Tenant not found", exception.getMessage());

        verify(customerRepository, never()).save(any(Customer.class));
    }

    @Test
    void shouldReturnTrueWhenExternalReferenceExists() {
        when(customerRepository.existsByTenantIdAndExternalRef(
                1L, "CUST-001"
        )).thenReturn(true);

        boolean result = customerService.existsByExternalRef(
                1L, "CUST-001"
        );

        assertTrue(result);

        verify(customerRepository).existsByTenantIdAndExternalRef(
                1L, "CUST-001"
        );
    }

    @Test
    void shouldReturnFalseWhenExternalReferenceDoesNotExist() {
        when(customerRepository.existsByTenantIdAndExternalRef(
                1L, "CUST-999"
        )).thenReturn(false);

        boolean result = customerService.existsByExternalRef(
                1L, "CUST-999"
        );

        assertFalse(result);

        verify(customerRepository).existsByTenantIdAndExternalRef(
                1L, "CUST-999"
        );
    }

    @Test
    void shouldPreserveNullOptionalCustomerFields() {
        Long tenantId = 1L;
        String externalRef = "CUST-003";

        Tenant tenant = new Tenant();

        when(customerRepository.existsByTenantIdAndExternalRef(
                tenantId, externalRef
        )).thenReturn(false);

        when(tenantRepository.findById(tenantId))
                .thenReturn(Optional.of(tenant));

        when(customerRepository.save(any(Customer.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        Customer result = customerService.createCustomer(
                tenantId,
                externalRef,
                "Alex Smith",
                "alex@example.com",
                null,
                null
        );

        assertEquals("Alex Smith", result.getFullName());
        assertNull(result.getPhone());
        assertNull(result.getCountryCode());
    }
}


package com.crm.importapi.repository;

import com.crm.importapi.entity.AppUser;
import com.crm.importapi.entity.Tenant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase.Replace;
import static org.junit.jupiter.api.Assertions.*;

@DataJpaTest
@AutoConfigureTestDatabase(replace = Replace.NONE)
class TenantRepositoryTest {

    @Autowired
    private TenantRepository tenantRepository;

    @Autowired
    private AppUserRepository appUserRepository;

    @Test
    void shouldSaveTenantAndUser() {

        // Create a tenant
        Tenant tenant = new Tenant();
        tenant.setName("ABC CRM");

        Tenant savedTenant = tenantRepository.save(tenant);

        assertNotNull(savedTenant.getId());

        // Create a user belonging to that tenant
        AppUser user = new AppUser();
        user.setName("Hu");
        user.setEmail("hu@example.com");
        user.setTenant(savedTenant);

        AppUser savedUser = appUserRepository.save(user);

        assertNotNull(savedUser.getId());

        // Verify user belongs to the correct tenant
        assertEquals(
                savedTenant.getId(),
                savedUser.getTenant().getId()
        );

        assertTrue(
                appUserRepository.existsByTenantIdAndEmail(
                        savedTenant.getId(),
                        "hu@example.com"
                )
        );
    }
}

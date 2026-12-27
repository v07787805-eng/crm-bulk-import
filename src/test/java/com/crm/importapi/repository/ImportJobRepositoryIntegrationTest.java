
package com.crm.importapi.repository;

import com.crm.importapi.entity.AppUser;
import com.crm.importapi.entity.ImportJob;
import com.crm.importapi.entity.Tenant;
import com.crm.importapi.enums.ImportStatus;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest(properties = {
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.flyway.enabled=true"
})

@Testcontainers
class ImportJobRepositoryIntegrationTest {

    @Container
    @ServiceConnection
    static final MySQLContainer MYSQL =
            new MySQLContainer("mysql:8.0.46")
                    .withDatabaseName("crm_import_test")
                    .withUsername("test")
                    .withPassword("test");

    @Autowired
    private ImportJobRepository importJobRepository;

    @Autowired
    private TenantRepository tenantRepository;

    @Autowired
    private AppUserRepository appUserRepository;


    @Autowired
    private EntityManager entityManager;

    private Tenant tenantA;
    private Tenant tenantB;

    private ImportJob jobA;
    private ImportJob jobB;

    @BeforeEach
    void setUp() {

        // Create two separate tenants.
        tenantA = new Tenant();
        tenantA.setName("Tenant A");
        tenantA = tenantRepository.save(tenantA);

        tenantB = new Tenant();
        tenantB.setName("Tenant B");
        tenantB = tenantRepository.save(tenantB);

        // Create one user for each tenant.
        AppUser userA = createUser(tenantA, "userA@example.com");
        AppUser userB = createUser(tenantB, "userB@example.com");

        appUserRepository.save(userA);
        appUserRepository.save(userB);

        // Create one import job for each tenant.
        jobA = createJob(tenantA, userA, "tenant-a.csv");
        jobB = createJob(tenantB, userB, "tenant-b.csv");

        jobA = importJobRepository.save(jobA);
        jobB = importJobRepository.save(jobB);

        // Execute SQL and clear the persistence context.
        entityManager.flush();
        entityManager.clear();
    }

    @Test
    void shouldAllowTenantToAccessItsOwnJob() {

        Optional<ImportJob> result =
                importJobRepository.findByIdAndTenantId(
                        jobA.getId(),
                        tenantA.getId()
                );

        assertThat(result).isPresent();
        assertThat(result.get().getTenant().getId())
                .isEqualTo(tenantA.getId());
    }

    @Test
    void shouldPreventTenantFromAccessingAnotherTenantsJob() {

        Optional<ImportJob> result =
                importJobRepository.findByIdAndTenantId(
                        jobA.getId(),
                        tenantB.getId()
                );

        assertThat(result).isEmpty();
    }

    @Test
    void shouldReturnOnlyOwnTenantJobs() {

        var tenantAJobs =
                importJobRepository.findAllByTenantId(tenantA.getId());

        var tenantBJobs =
                importJobRepository.findAllByTenantId(tenantB.getId());

        assertThat(tenantAJobs)
                .hasSize(1)
                .extracting(ImportJob::getId)
                .containsExactly(jobA.getId());

        assertThat(tenantBJobs)
                .hasSize(1)
                .extracting(ImportJob::getId)
                .containsExactly(jobB.getId());
    }

    @Test
    void shouldFilterImportHistoryByTenant() {

        Page<ImportJob> tenantAHistory =
                importJobRepository.findImportHistory(
                        tenantA.getId(),
                        null,
                        null,
                        null,
                        PageRequest.of(0, 10)
                );

        Page<ImportJob> tenantBHistory =
                importJobRepository.findImportHistory(
                        tenantB.getId(),
                        null,
                        null,
                        null,
                        PageRequest.of(0, 10)
                );

        assertThat(tenantAHistory.getContent())
                .hasSize(1)
                .extracting(ImportJob::getId)
                .containsExactly(jobA.getId());

        assertThat(tenantBHistory.getContent())
                .hasSize(1)
                .extracting(ImportJob::getId)
                .containsExactly(jobB.getId());
    }

    @Test
    void shouldReturnEmptyWhenJobDoesNotExist() {

        Optional<ImportJob> result =
                importJobRepository.findByIdAndTenantId(
                        999999L,
                        tenantA.getId()
                );

        assertThat(result).isEmpty();
    }

    private AppUser createUser(Tenant tenant, String email) {

        AppUser user = new AppUser();

        user.setTenant(tenant);
        user.setName("Test User");
        user.setEmail(email);
        user.setPasswordHash("test-password-hash");

        return user;
    }

    private ImportJob createJob(
            Tenant tenant,
            AppUser user,
            String fileName
    ) {

        ImportJob job = new ImportJob();

        job.setTenant(tenant);
        job.setCreatedBy(user);
        job.setMappingSnapshot("{}");
        job.setOriginalFileName(fileName);
        job.setStorageKey("test/" + fileName);
        job.setFileSizeBytes(1024L);
        job.setStatus(ImportStatus.QUEUED);
        job.setDryRun(false);

        return job;
    }
}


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
import org.springframework.test.context.ActiveProfiles;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest(properties = {
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.flyway.enabled=true"
})
@AutoConfigureTestDatabase(
        replace = AutoConfigureTestDatabase.Replace.NONE
)
@ActiveProfiles("test")
class ImportJobRepositoryIntegrationTest {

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
        String suffix = UUID.randomUUID().toString();

        tenantA = new Tenant();
        tenantA.setName("Tenant A " + suffix);
        tenantA = tenantRepository.save(tenantA);

        tenantB = new Tenant();
        tenantB.setName("Tenant B " + suffix);
        tenantB = tenantRepository.save(tenantB);

        AppUser userA = createUser(
                tenantA, "userA-" + suffix + "@example.com"
        );
        AppUser userB = createUser(
                tenantB, "userB-" + suffix + "@example.com"
        );

        appUserRepository.save(userA);
        appUserRepository.save(userB);

        jobA = createJob(tenantA, userA, "tenant-a-" + suffix + ".csv");
        jobB = createJob(tenantB, userB, "tenant-b-" + suffix + ".csv");

        jobA = importJobRepository.save(jobA);
        jobB = importJobRepository.save(jobB);

        entityManager.flush();
        entityManager.clear();
    }

    @Test
    void shouldAllowTenantToAccessItsOwnJob() {
        Optional<ImportJob> result =
                importJobRepository.findByIdAndTenantId(
                        jobA.getId(), tenantA.getId()
                );

        assertThat(result).isPresent();
        assertThat(result.get().getTenant().getId())
                .isEqualTo(tenantA.getId());
    }

    @Test
    void shouldPreventTenantFromAccessingAnotherTenantsJob() {
        Optional<ImportJob> result =
                importJobRepository.findByIdAndTenantId(
                        jobA.getId(), tenantB.getId()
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
                        999999L, tenantA.getId()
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

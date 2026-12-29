package com.crm.importapi.security;

import com.crm.importapi.entity.AppUser;
import com.crm.importapi.entity.ColumnMapping;
import com.crm.importapi.entity.ImportJob;
import com.crm.importapi.entity.Tenant;
import com.crm.importapi.enums.ImportStatus;
import com.crm.importapi.messaging.MessagePublisher;
import com.crm.importapi.repository.AppUserRepository;
import com.crm.importapi.repository.ColumnMappingRepository;
import com.crm.importapi.repository.ImportJobRepository;
import com.crm.importapi.repository.TenantRepository;
import com.crm.importapi.service.JwtService;
import com.crm.importapi.storage.FileStorageService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class TenantIsolationSecurityTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private TenantRepository tenantRepository;

    @Autowired
    private AppUserRepository appUserRepository;

    @Autowired
    private ColumnMappingRepository mappingRepository;

    @Autowired
    private ImportJobRepository importJobRepository;

    @MockitoBean
    private FileStorageService fileStorageService;

    @MockitoBean
    private MessagePublisher messagePublisher;

    private String tokenTenantB;
    private String tokenTenantA;
    private ImportJob tenantAJob;
    private ColumnMapping tenantAMapping;

    @BeforeEach
    void setUp() {
        Tenant tenantA = new Tenant();
        tenantA.setName("SecTenantA-" + UUID.randomUUID());
        tenantA = tenantRepository.save(tenantA);

        Tenant tenantB = new Tenant();
        tenantB.setName("SecTenantB-" + UUID.randomUUID());
        tenantB = tenantRepository.save(tenantB);

        AppUser userA = new AppUser();
        userA.setTenant(tenantA);
        userA.setName("User A");
        userA.setEmail("a-" + UUID.randomUUID() + "@example.com");
        userA.setPasswordHash("$2a$10$dummy");
        userA.setRole("ADMIN");
        userA = appUserRepository.save(userA);

        AppUser userB = new AppUser();
        userB.setTenant(tenantB);
        userB.setName("User B");
        userB.setEmail("b-" + UUID.randomUUID() + "@example.com");
        userB.setPasswordHash("$2a$10$dummy");
        userB.setRole("ADMIN");
        userB = appUserRepository.save(userB);

        ColumnMapping mapping = new ColumnMapping();
        mapping.setTenant(tenantA);
        mapping.setCreatedBy(userA);
        mapping.setName("SecMap-" + UUID.randomUUID());
        mapping.setMappingFamilyId(UUID.randomUUID().toString());
        mapping.setVersion(1);
        mapping.setMappingRules("{\"external_ref\":\"ID\",\"full_name\":\"Name\",\"email\":\"Email\"}");
        mapping.setDeleted(false);
        tenantAMapping = mappingRepository.save(mapping);

        ImportJob job = new ImportJob();
        job.setTenant(tenantA);
        job.setCreatedBy(userA);
        job.setMapping(tenantAMapping);
        job.setMappingSnapshot(tenantAMapping.getMappingRules());
        job.setOriginalFileName("secret-tenant-a.csv");
        job.setStorageKey("internal-secret-s3-key-" + UUID.randomUUID() + ".csv");
        job.setFileSizeBytes(120L);
        job.setStatus(ImportStatus.QUEUED);
        job.setDryRun(false);
        tenantAJob = importJobRepository.save(job);

        tokenTenantA = jwtService.generateToken(userA.getId(), tenantA.getId(), userA.getEmail(), "ADMIN");
        tokenTenantB = jwtService.generateToken(userB.getId(), tenantB.getId(), userB.getEmail(), "ADMIN");
    }

    @Test
    void shouldRejectUnauthenticatedAccessToProtectedEndpoints() throws Exception {
        mockMvc.perform(get("/api/imports")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/imports/" + tenantAJob.getId())).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/imports/" + tenantAJob.getId() + "/errors")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/imports/" + tenantAJob.getId() + "/errors.csv")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/imports/" + tenantAJob.getId() + "/cancel")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/mappings")).andExpect(status().isUnauthorized());
    }

    @Test
    void shouldBlockCrossTenantAccessToImportDetailsErrorsCsvCancelAndMappings() throws Exception {
        mockMvc.perform(get("/api/imports/" + tenantAJob.getId())
                        .header("Authorization", "Bearer " + tokenTenantB))
                .andExpect(status().isNotFound());

        mockMvc.perform(get("/api/imports/" + tenantAJob.getId() + "/errors")
                        .header("Authorization", "Bearer " + tokenTenantB))
                .andExpect(status().isNotFound());

        mockMvc.perform(get("/api/imports/" + tenantAJob.getId() + "/errors.csv")
                        .header("Authorization", "Bearer " + tokenTenantB))
                .andExpect(status().isNotFound());

        mockMvc.perform(post("/api/imports/" + tenantAJob.getId() + "/cancel")
                        .header("Authorization", "Bearer " + tokenTenantB))
                .andExpect(status().isNotFound());

        mockMvc.perform(get("/api/mappings/" + tenantAMapping.getId())
                        .header("Authorization", "Bearer " + tokenTenantB))
                .andExpect(status().isNotFound());

        mockMvc.perform(put("/api/mappings/" + tenantAMapping.getId())
                        .header("Authorization", "Bearer " + tokenTenantB)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Hijack\",\"mappingRules\":\"{\\\"email\\\":\\\"Email\\\"}\"}"))
                .andExpect(status().isNotFound());

        mockMvc.perform(delete("/api/mappings/" + tenantAMapping.getId())
                        .header("Authorization", "Bearer " + tokenTenantB))
                .andExpect(status().isNotFound());
    }

    @Test
    void shouldNotExposeInternalStorageKeysInJobDetailsResponse() throws Exception {
        mockMvc.perform(get("/api/imports/" + tenantAJob.getId())
                        .header("Authorization", "Bearer " + tokenTenantA))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString(tenantAJob.getStorageKey()))))
                .andExpect(content().string(not(containsString("s3://"))));
    }

    @Test
    void shouldExposeHealthProbesSafelyAndAllowConfiguredCorsOrigin() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("UP")))
                .andExpect(content().string(not(containsString("mysql"))));

        mockMvc.perform(get("/actuator/health/liveness"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/actuator/health/readiness"))
                .andExpect(status().isOk());

        mockMvc.perform(options("/api/imports")
                        .header("Origin", "http://localhost:5173")
                        .header("Access-Control-Request-Method", "POST"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:5173"));
    }
}

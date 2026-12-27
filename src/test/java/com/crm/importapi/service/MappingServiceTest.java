
package com.crm.importapi.service;

import com.crm.importapi.entity.AppUser;
import com.crm.importapi.entity.ColumnMapping;
import com.crm.importapi.entity.Tenant;
import com.crm.importapi.repository.AppUserRepository;
import com.crm.importapi.repository.ColumnMappingRepository;
import com.crm.importapi.repository.TenantRepository;

import jakarta.persistence.EntityNotFoundException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class MappingServiceTest {

    @Mock
    private ColumnMappingRepository mappingRepository;

    @Mock
    private TenantRepository tenantRepository;

    @Mock
    private AppUserRepository appUserRepository;

    @InjectMocks
    private MappingService mappingService;

    private JsonMapper jsonMapper;

    private Tenant tenant;
    private AppUser user;

    private static final Long TENANT_ID = 4L;
    private static final Long USER_ID = 5L;
    private static final Long MAPPING_ID = 10L;

    private static final String MAPPING_NAME = "Customer Import";

    private static final String VALID_RULES =
            """
            {
                "external_ref": "Customer ID",
                "full_name": "Customer Name",
                "email": "Email Address",
                "phone": "Mobile",
                "country_code": "Country"
            }
            """;

    @BeforeEach
    void setUp() {
        jsonMapper = JsonMapper.builder().build();

        mappingService = new MappingService(
                mappingRepository,
                tenantRepository,
                appUserRepository,
                jsonMapper
        );

        tenant = mock(Tenant.class);
        user = mock(AppUser.class);
    }

    // --------------------------------------------------
    // CREATE MAPPING TESTS
    // --------------------------------------------------

    @Test
    void shouldCreateMappingSuccessfully() {

        when(tenantRepository.findById(TENANT_ID))
                .thenReturn(Optional.of(tenant));

        when(appUserRepository.findById(USER_ID))
                .thenReturn(Optional.of(user));

        when(user.getTenant()).thenReturn(tenant);
        when(tenant.getId()).thenReturn(TENANT_ID);

        when(mappingRepository.existsByTenantIdAndNameAndVersion(
                TENANT_ID, MAPPING_NAME, 1
        )).thenReturn(false);

        when(mappingRepository.save(any(ColumnMapping.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        ColumnMapping result = mappingService.createMapping(
                TENANT_ID,
                USER_ID,
                MAPPING_NAME,
                VALID_RULES
        );

        assertNotNull(result);
        assertEquals(MAPPING_NAME, result.getName());
        assertEquals(1, result.getVersion());
        assertEquals(VALID_RULES, result.getMappingRules());
        assertEquals(tenant, result.getTenant());
        assertEquals(user, result.getCreatedBy());
        assertNotNull(result.getMappingFamilyId());
        assertFalse(result.getDeleted());

        verify(mappingRepository).save(any(ColumnMapping.class));
    }

    @Test
    void shouldTrimMappingNameBeforeSaving() {

        when(tenantRepository.findById(TENANT_ID))
                .thenReturn(Optional.of(tenant));

        when(appUserRepository.findById(USER_ID))
                .thenReturn(Optional.of(user));

        when(user.getTenant()).thenReturn(tenant);
        when(tenant.getId()).thenReturn(TENANT_ID);

        when(mappingRepository.existsByTenantIdAndNameAndVersion(
                TENANT_ID, MAPPING_NAME, 1
        )).thenReturn(false);

        when(mappingRepository.save(any(ColumnMapping.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        ColumnMapping result = mappingService.createMapping(
                TENANT_ID,
                USER_ID,
                "  Customer Import  ",
                VALID_RULES
        );

        assertEquals(MAPPING_NAME, result.getName());
    }

    @Test
    void shouldRejectNullMappingName() {

        assertThrows(
                IllegalArgumentException.class,
                () -> mappingService.createMapping(
                        TENANT_ID, USER_ID, null, VALID_RULES
                )
        );

        verifyNoInteractions(tenantRepository);
        verifyNoInteractions(appUserRepository);
        verifyNoInteractions(mappingRepository);
    }

    @Test
    void shouldRejectBlankMappingName() {

        assertThrows(
                IllegalArgumentException.class,
                () -> mappingService.createMapping(
                        TENANT_ID, USER_ID, "   ", VALID_RULES
                )
        );

        verifyNoInteractions(tenantRepository);
    }

    @Test
    void shouldRejectMappingNameLongerThan150Characters() {

        String longName = "A".repeat(151);

        assertThrows(
                IllegalArgumentException.class,
                () -> mappingService.createMapping(
                        TENANT_ID, USER_ID, longName, VALID_RULES
                )
        );

        verifyNoInteractions(tenantRepository);
    }

    @Test
    void shouldRejectNullMappingRules() {

        assertThrows(
                IllegalArgumentException.class,
                () -> mappingService.createMapping(
                        TENANT_ID, USER_ID, MAPPING_NAME, null
                )
        );

        verifyNoInteractions(tenantRepository);
    }

    @Test
    void shouldRejectBlankMappingRules() {

        assertThrows(
                IllegalArgumentException.class,
                () -> mappingService.createMapping(
                        TENANT_ID, USER_ID, MAPPING_NAME, " "
                )
        );

        verifyNoInteractions(tenantRepository);
    }

    @Test
    void shouldRejectInvalidJsonMappingRules() {

        assertThrows(
                IllegalArgumentException.class,
                () -> mappingService.createMapping(
                        TENANT_ID,
                        USER_ID,
                        MAPPING_NAME,
                        "{invalid-json"
                )
        );

        verifyNoInteractions(tenantRepository);
    }

    @Test
    void shouldRejectJsonArrayAsMappingRules() {

        assertThrows(
                IllegalArgumentException.class,
                () -> mappingService.createMapping(
                        TENANT_ID,
                        USER_ID,
                        MAPPING_NAME,
                        "[\"email\", \"name\"]"
                )
        );

        verifyNoInteractions(tenantRepository);
    }

    @Test
    void shouldThrowWhenTenantDoesNotExist() {

        when(tenantRepository.findById(TENANT_ID))
                .thenReturn(Optional.empty());

        assertThrows(
                EntityNotFoundException.class,
                () -> mappingService.createMapping(
                        TENANT_ID,
                        USER_ID,
                        MAPPING_NAME,
                        VALID_RULES
                )
        );

        verifyNoInteractions(appUserRepository);
        verifyNoInteractions(mappingRepository);
    }

    @Test
    void shouldThrowWhenUserDoesNotExist() {

        when(tenantRepository.findById(TENANT_ID))
                .thenReturn(Optional.of(tenant));

        when(appUserRepository.findById(USER_ID))
                .thenReturn(Optional.empty());

        assertThrows(
                EntityNotFoundException.class,
                () -> mappingService.createMapping(
                        TENANT_ID,
                        USER_ID,
                        MAPPING_NAME,
                        VALID_RULES
                )
        );

        verifyNoInteractions(mappingRepository);
    }

    @Test
    void shouldRejectUserFromAnotherTenant() {

        Tenant anotherTenant = mock(Tenant.class);

        when(tenantRepository.findById(TENANT_ID))
                .thenReturn(Optional.of(tenant));

        when(appUserRepository.findById(USER_ID))
                .thenReturn(Optional.of(user));

        when(user.getTenant()).thenReturn(anotherTenant);
        when(anotherTenant.getId()).thenReturn(99L);

        assertThrows(
                IllegalArgumentException.class,
                () -> mappingService.createMapping(
                        TENANT_ID,
                        USER_ID,
                        MAPPING_NAME,
                        VALID_RULES
                )
        );

        verify(mappingRepository, never()).save(any());
    }

    @Test
    void shouldRejectDuplicateMappingNameAndVersion() {

        when(tenantRepository.findById(TENANT_ID))
                .thenReturn(Optional.of(tenant));

        when(appUserRepository.findById(USER_ID))
                .thenReturn(Optional.of(user));

        when(user.getTenant()).thenReturn(tenant);
        when(tenant.getId()).thenReturn(TENANT_ID);

        when(mappingRepository.existsByTenantIdAndNameAndVersion(
                TENANT_ID, MAPPING_NAME, 1
        )).thenReturn(true);

        assertThrows(
                IllegalArgumentException.class,
                () -> mappingService.createMapping(
                        TENANT_ID,
                        USER_ID,
                        MAPPING_NAME,
                        VALID_RULES
                )
        );

        verify(mappingRepository, never()).save(any());
    }

    // --------------------------------------------------
    // GET ALL MAPPINGS TESTS
    // --------------------------------------------------

    @Test
    void shouldReturnOnlyActiveMappings() {

        ColumnMapping activeMapping = createMapping(
                1L, "Active Mapping", 1, false
        );

        ColumnMapping deletedMapping = createMapping(
                2L, "Deleted Mapping", 1, true
        );

        when(mappingRepository.findAllByTenantId(TENANT_ID))
                .thenReturn(List.of(activeMapping, deletedMapping));

        List<ColumnMapping> result =
                mappingService.getAllMappings(TENANT_ID);

        assertEquals(1, result.size());
        assertEquals("Active Mapping", result.getFirst().getName());
    }

    @Test
    void shouldReturnEmptyListWhenTenantHasNoMappings() {

        when(mappingRepository.findAllByTenantId(TENANT_ID))
                .thenReturn(List.of());

        List<ColumnMapping> result =
                mappingService.getAllMappings(TENANT_ID);

        assertNotNull(result);
        assertTrue(result.isEmpty());
    }

    // --------------------------------------------------
    // GET MAPPING BY ID TESTS
    // --------------------------------------------------

    @Test
    void shouldReturnMappingById() {

        ColumnMapping mapping = createMapping(
                MAPPING_ID, MAPPING_NAME, 1, false
        );

        when(mappingRepository.findByIdAndTenantId(
                MAPPING_ID, TENANT_ID
        )).thenReturn(Optional.of(mapping));

        ColumnMapping result =
                mappingService.getMapping(MAPPING_ID, TENANT_ID);

        assertEquals(MAPPING_ID, result.getId());
        assertEquals(MAPPING_NAME, result.getName());
    }

    @Test
    void shouldThrowWhenMappingDoesNotExist() {

        when(mappingRepository.findByIdAndTenantId(
                MAPPING_ID, TENANT_ID
        )).thenReturn(Optional.empty());

        assertThrows(
                EntityNotFoundException.class,
                () -> mappingService.getMapping(
                        MAPPING_ID, TENANT_ID
                )
        );
    }

    @Test
    void shouldNotReturnDeletedMapping() {

        ColumnMapping mapping = createMapping(
                MAPPING_ID, MAPPING_NAME, 1, true
        );

        when(mappingRepository.findByIdAndTenantId(
                MAPPING_ID, TENANT_ID
        )).thenReturn(Optional.of(mapping));

        assertThrows(
                EntityNotFoundException.class,
                () -> mappingService.getMapping(
                        MAPPING_ID, TENANT_ID
                )
        );
    }

    // --------------------------------------------------
    // UPDATE MAPPING / VERSIONING TESTS
    // --------------------------------------------------

    @Test
    void shouldCreateNewVersionWhenMappingIsUpdated() {

        ColumnMapping existingMapping = createMapping(
                MAPPING_ID, MAPPING_NAME, 1, false
        );

        when(mappingRepository.findByIdAndTenantId(
                MAPPING_ID, TENANT_ID
        )).thenReturn(Optional.of(existingMapping));

        when(mappingRepository
                .findTopByTenantIdAndMappingFamilyIdOrderByVersionDesc(
                        eq(TENANT_ID),
                        anyString()
                )).thenReturn(Optional.of(existingMapping));

        when(mappingRepository.existsByTenantIdAndNameAndVersion(
                TENANT_ID, "Updated Mapping", 2
        )).thenReturn(false);

        when(mappingRepository.save(any(ColumnMapping.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        ColumnMapping result = mappingService.updateMapping(
                MAPPING_ID,
                TENANT_ID,
                "Updated Mapping",
                VALID_RULES
        );

        assertEquals("Updated Mapping", result.getName());
        assertEquals(2, result.getVersion());
        assertEquals(
                existingMapping.getMappingFamilyId(),
                result.getMappingFamilyId()
        );
        assertEquals(existingMapping.getTenant(), result.getTenant());
        assertEquals(existingMapping.getCreatedBy(), result.getCreatedBy());
        assertFalse(result.getDeleted());

        verify(mappingRepository).save(any(ColumnMapping.class));
    }

    @Test
    void shouldRejectUpdateWhenMappingDoesNotExist() {

        when(mappingRepository.findByIdAndTenantId(
                MAPPING_ID, TENANT_ID
        )).thenReturn(Optional.empty());

        assertThrows(
                EntityNotFoundException.class,
                () -> mappingService.updateMapping(
                        MAPPING_ID,
                        TENANT_ID,
                        "Updated Mapping",
                        VALID_RULES
                )
        );

        verify(mappingRepository, never()).save(any());
    }

    @Test
    void shouldRejectDuplicateNextVersion() {

        ColumnMapping existingMapping = createMapping(
                MAPPING_ID, MAPPING_NAME, 1, false
        );

        when(mappingRepository.findByIdAndTenantId(
                MAPPING_ID, TENANT_ID
        )).thenReturn(Optional.of(existingMapping));

        when(mappingRepository
                .findTopByTenantIdAndMappingFamilyIdOrderByVersionDesc(
                        eq(TENANT_ID),
                        anyString()
                )).thenReturn(Optional.of(existingMapping));

        when(mappingRepository.existsByTenantIdAndNameAndVersion(
                TENANT_ID, "Updated Mapping", 2
        )).thenReturn(true);

        assertThrows(
                IllegalArgumentException.class,
                () -> mappingService.updateMapping(
                        MAPPING_ID,
                        TENANT_ID,
                        "Updated Mapping",
                        VALID_RULES
                )
        );

        verify(mappingRepository, never()).save(any());
    }

    // --------------------------------------------------
    // SOFT DELETE TESTS
    // --------------------------------------------------

    @Test
    void shouldSoftDeleteMapping() {

        ColumnMapping mapping = createMapping(
                MAPPING_ID, MAPPING_NAME, 1, false
        );

        when(mappingRepository.findByIdAndTenantId(
                MAPPING_ID, TENANT_ID
        )).thenReturn(Optional.of(mapping));

        when(mappingRepository.save(mapping))
                .thenReturn(mapping);

        mappingService.deleteMapping(MAPPING_ID, TENANT_ID);

        assertTrue(mapping.getDeleted());

        verify(mappingRepository).save(mapping);
        verify(mappingRepository, never()).delete(any());
    }

    @Test
    void shouldThrowWhenDeletingNonExistingMapping() {

        when(mappingRepository.findByIdAndTenantId(
                MAPPING_ID, TENANT_ID
        )).thenReturn(Optional.empty());

        assertThrows(
                EntityNotFoundException.class,
                () -> mappingService.deleteMapping(
                        MAPPING_ID, TENANT_ID
                )
        );

        verify(mappingRepository, never()).save(any());
        verify(mappingRepository, never()).delete(any());
    }

    // --------------------------------------------------
    // HELPER
    // --------------------------------------------------

    private ColumnMapping createMapping(
            Long id,
            String name,
            Integer version,
            boolean deleted
    ) {
        ColumnMapping mapping = new ColumnMapping();

        mapping.setId(id);
        mapping.setName(name);
        mapping.setVersion(version);
        mapping.setMappingRules(VALID_RULES);
        mapping.setMappingFamilyId("family-123");
        mapping.setTenant(tenant);
        mapping.setCreatedBy(user);
        mapping.setDeleted(deleted);

        return mapping;
    }
}

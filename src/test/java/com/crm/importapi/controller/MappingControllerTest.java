
package com.crm.importapi.controller;

import com.crm.importapi.dto.CreateMappingRequest;
import com.crm.importapi.dto.UpdateMappingRequest;
import com.crm.importapi.dto.MappingMapper;
import com.crm.importapi.dto.MappingResponse;
import com.crm.importapi.entity.ColumnMapping;
import com.crm.importapi.service.MappingService;
import com.crm.importapi.security.CurrentUserService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class MappingControllerTest {

    @Mock
    private MappingService mappingService;

    @Mock
    private MappingMapper mappingMapper;

    @Mock
    private CurrentUserService currentUserService;

    @InjectMocks
    private MappingController mappingController;

    private ColumnMapping mapping;
    private MappingResponse mappingResponse;

    private static final Long TENANT_ID = 4L;
    private static final Long USER_ID = 5L;
    private static final Long MAPPING_ID = 10L;

    private static final String MAPPING_NAME = "Customer Import";

    private static final String MAPPING_RULES =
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

        mapping = new ColumnMapping();
        mapping.setId(MAPPING_ID);
        mapping.setName(MAPPING_NAME);
        mapping.setVersion(1);
        mapping.setMappingRules(MAPPING_RULES);

        mappingResponse = new MappingResponse(
                MAPPING_ID,
                MAPPING_NAME,
                1,
                MAPPING_RULES,
                LocalDateTime.now(),
                LocalDateTime.now()
        );
    }

    // CREATE MAPPING

    @Test
    void shouldCreateMappingAndReturn201() {

        CreateMappingRequest request =
                new CreateMappingRequest(
                        MAPPING_NAME,
                        MAPPING_RULES
                );

        when(currentUserService.getTenantId()).thenReturn(TENANT_ID);
        when(currentUserService.getUserId()).thenReturn(USER_ID);

        when(mappingService.createMapping(
                TENANT_ID,
                USER_ID,
                MAPPING_NAME,
                MAPPING_RULES
        )).thenReturn(mapping);

        when(mappingMapper.toResponse(mapping))
                .thenReturn(mappingResponse);

        ResponseEntity<MappingResponse> response =
                mappingController.createMapping(request);

        assertEquals(HttpStatus.CREATED, response.getStatusCode());
        assertNotNull(response.getBody());
        assertEquals(MAPPING_ID, response.getBody().id());
        assertEquals(MAPPING_NAME, response.getBody().name());
        assertEquals(1, response.getBody().version());

        verify(currentUserService).getTenantId();
        verify(currentUserService).getUserId();

        verify(mappingService).createMapping(
                TENANT_ID,
                USER_ID,
                MAPPING_NAME,
                MAPPING_RULES
        );

        verify(mappingMapper).toResponse(mapping);
    }

    // GET ALL MAPPINGS

    @Test
    void shouldReturnAllMappingsForTenant() {

        ColumnMapping secondMapping = new ColumnMapping();
        secondMapping.setId(11L);
        secondMapping.setName("Lead Import");
        secondMapping.setVersion(1);
        secondMapping.setMappingRules(MAPPING_RULES);

        MappingResponse secondResponse = new MappingResponse(
                11L,
                "Lead Import",
                1,
                MAPPING_RULES,
                LocalDateTime.now(),
                LocalDateTime.now()
        );

        when(currentUserService.getTenantId()).thenReturn(TENANT_ID);

        when(mappingService.getAllMappings(TENANT_ID))
                .thenReturn(List.of(mapping, secondMapping));

        when(mappingMapper.toResponse(mapping))
                .thenReturn(mappingResponse);

        when(mappingMapper.toResponse(secondMapping))
                .thenReturn(secondResponse);

        ResponseEntity<List<MappingResponse>> response =
                mappingController.getAllMappings();

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertNotNull(response.getBody());
        assertEquals(2, response.getBody().size());
        assertEquals(MAPPING_NAME, response.getBody().get(0).name());
        assertEquals("Lead Import", response.getBody().get(1).name());

        verify(currentUserService).getTenantId();
        verify(mappingService).getAllMappings(TENANT_ID);
        verify(mappingMapper, times(2))
                .toResponse(any(ColumnMapping.class));
    }

    @Test
    void shouldReturnEmptyListWhenNoMappingsExist() {

        when(currentUserService.getTenantId()).thenReturn(TENANT_ID);

        when(mappingService.getAllMappings(TENANT_ID))
                .thenReturn(List.of());

        ResponseEntity<List<MappingResponse>> response =
                mappingController.getAllMappings();

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertNotNull(response.getBody());
        assertTrue(response.getBody().isEmpty());

        verify(currentUserService).getTenantId();
        verify(mappingService).getAllMappings(TENANT_ID);
        verifyNoInteractions(mappingMapper);
    }

    // GET MAPPING BY ID

    @Test
    void shouldReturnMappingById() {

        when(currentUserService.getTenantId()).thenReturn(TENANT_ID);

        when(mappingService.getMapping(MAPPING_ID, TENANT_ID))
                .thenReturn(mapping);

        when(mappingMapper.toResponse(mapping))
                .thenReturn(mappingResponse);

        ResponseEntity<MappingResponse> response =
                mappingController.getMapping(MAPPING_ID);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertNotNull(response.getBody());
        assertEquals(MAPPING_ID, response.getBody().id());
        assertEquals(MAPPING_NAME, response.getBody().name());

        verify(currentUserService).getTenantId();
        verify(mappingService).getMapping(MAPPING_ID, TENANT_ID);
        verify(mappingMapper).toResponse(mapping);
    }

    // UPDATE MAPPING

    @Test
    void shouldUpdateMappingAndReturn200() {

        UpdateMappingRequest request =
                new UpdateMappingRequest(
                        "Updated Customer Import",
                        MAPPING_RULES
                );

        ColumnMapping updatedMapping = new ColumnMapping();
        updatedMapping.setId(11L);
        updatedMapping.setName("Updated Customer Import");
        updatedMapping.setVersion(2);
        updatedMapping.setMappingRules(MAPPING_RULES);

        MappingResponse updatedResponse = new MappingResponse(
                11L,
                "Updated Customer Import",
                2,
                MAPPING_RULES,
                LocalDateTime.now(),
                LocalDateTime.now()
        );

        when(currentUserService.getTenantId()).thenReturn(TENANT_ID);

        when(mappingService.updateMapping(
                MAPPING_ID,
                TENANT_ID,
                "Updated Customer Import",
                MAPPING_RULES
        )).thenReturn(updatedMapping);

        when(mappingMapper.toResponse(updatedMapping))
                .thenReturn(updatedResponse);

        ResponseEntity<MappingResponse> response =
                mappingController.updateMapping(MAPPING_ID, request);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertNotNull(response.getBody());
        assertEquals(11L, response.getBody().id());
        assertEquals("Updated Customer Import", response.getBody().name());
        assertEquals(2, response.getBody().version());

        verify(currentUserService).getTenantId();

        verify(mappingService).updateMapping(
                MAPPING_ID,
                TENANT_ID,
                "Updated Customer Import",
                MAPPING_RULES
        );

        verify(mappingMapper).toResponse(updatedMapping);
    }

    // DELETE MAPPING

    @Test
    void shouldDeleteMappingAndReturn204() {

        when(currentUserService.getTenantId()).thenReturn(TENANT_ID);

        ResponseEntity<Void> response =
                mappingController.deleteMapping(MAPPING_ID);

        assertEquals(HttpStatus.NO_CONTENT, response.getStatusCode());
        assertNull(response.getBody());

        verify(currentUserService).getTenantId();

        verify(mappingService).deleteMapping(
                MAPPING_ID,
                TENANT_ID
        );

        verifyNoInteractions(mappingMapper);
    }
}

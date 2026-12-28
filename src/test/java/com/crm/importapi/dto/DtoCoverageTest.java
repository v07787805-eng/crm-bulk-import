package com.crm.importapi.dto;

import com.crm.importapi.entity.ColumnMapping;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DtoCoverageTest {

    @Test
    void mappingMapperAndCancelImportRequestShouldMapFields() {
        ColumnMapping mapping = new ColumnMapping();
        mapping.setId(7L);
        mapping.setName("CRM Standard");
        mapping.setVersion(2);
        mapping.setMappingRules("{\"email\":\"Email\"}");

        MappingMapper mapper = new MappingMapper();
        MappingResponse response = mapper.toResponse(mapping);

        assertEquals(7L, response.id());
        assertEquals("CRM Standard", response.name());
        assertEquals(2, response.version());
        assertEquals("{\"email\":\"Email\"}", response.mappingRules());

        CancelImportRequest cancelRequest = new CancelImportRequest("User requested");
        assertEquals("User requested", cancelRequest.reason());
    }
}

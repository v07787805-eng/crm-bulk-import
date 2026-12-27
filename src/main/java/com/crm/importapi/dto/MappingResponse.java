
package com.crm.importapi.dto;

import java.time.LocalDateTime;

public record MappingResponse(

        Long id,
        String name,
        Integer version,
        String mappingRules,
        LocalDateTime createdAt,
        LocalDateTime updatedAt

) {
}

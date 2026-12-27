
package com.crm.importapi.dto;

import com.crm.importapi.entity.ColumnMapping;
import org.springframework.stereotype.Component;

@Component
public class MappingMapper {

    public MappingResponse toResponse(ColumnMapping mapping) {

        return new MappingResponse(
                mapping.getId(),
                mapping.getName(),
                mapping.getVersion(),
                mapping.getMappingRules(),
                mapping.getCreatedAt(),
                mapping.getUpdatedAt()
        );
    }
}

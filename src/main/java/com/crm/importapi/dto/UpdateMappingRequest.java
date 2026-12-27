
package com.crm.importapi.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record UpdateMappingRequest(

        @NotBlank(message = "Mapping name is required")
        @Size(max = 150, message = "Mapping name cannot exceed 150 characters")
        String name,

        @NotBlank(message = "Mapping rules are required")
        String mappingRules

) {
}

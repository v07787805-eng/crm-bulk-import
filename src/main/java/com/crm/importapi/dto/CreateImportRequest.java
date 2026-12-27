
package com.crm.importapi.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record CreateImportRequest(

        @NotNull
        @Positive
        Long mappingId,

        @NotNull
        Boolean dryRun

) {
}

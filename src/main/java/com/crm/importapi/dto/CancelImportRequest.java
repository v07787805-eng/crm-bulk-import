package com.crm.importapi.dto;

import jakarta.validation.constraints.Size;

public record CancelImportRequest(
        @Size(max = 500, message = "Cancellation reason cannot exceed 500 characters")
        String reason
) {
}

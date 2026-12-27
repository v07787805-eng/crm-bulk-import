package com.crm.importapi.dto;

import com.crm.importapi.enums.ImportStatus;

public record ImportAcceptedResponse(
        Long jobId,
        ImportStatus status,
        String message
) {
}
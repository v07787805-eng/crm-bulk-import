package com.crm.importapi.dto;

import com.crm.importapi.enums.ImportStatus;

public record CreateImportResponse(
        Long jobId,
        ImportStatus status,
        Boolean dryRun
) {
}
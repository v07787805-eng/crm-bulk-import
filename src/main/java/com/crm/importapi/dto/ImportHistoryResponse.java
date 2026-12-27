
package com.crm.importapi.dto;

import com.crm.importapi.enums.ImportStatus;

import java.time.LocalDateTime;

public record ImportHistoryResponse(
        Long jobId,
        String originalFileName,
        ImportStatus status,
        boolean dryRun,
        Long totalRecords,
        Long processedRecords,
        Long createdRecords,
        Long failedRecords,
        LocalDateTime createdAt,
        LocalDateTime completedAt
) {
}

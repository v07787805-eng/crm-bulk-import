package com.crm.importapi.dto;

import com.crm.importapi.enums.ImportStatus;

import java.time.LocalDateTime;

public record ImportHistoryResponse(
        Long jobId,
        String originalFileName,
        ImportStatus status,
        boolean dryRun,
        boolean cancelRequested,
        Long totalRecords,
        Long processedRecords,
        Long createdRecords,
        Long failedRecords,
        Long unprocessedRecords,
        LocalDateTime createdAt,
        LocalDateTime completedAt,
        LocalDateTime cancelledAt
) {
}

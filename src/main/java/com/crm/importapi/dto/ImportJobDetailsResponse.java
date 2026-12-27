
package com.crm.importapi.dto;

import com.crm.importapi.enums.ImportStatus;

import java.time.LocalDateTime;

public record ImportJobDetailsResponse(
        Long jobId,
        String originalFileName,
        ImportStatus status,
        boolean dryRun,
        Long totalRecords,
        Long processedRecords,
        Long createdRecords,
        Long failedRecords,
        String failureReason,
        Integer attemptCount,
        LocalDateTime createdAt,
        LocalDateTime startedAt,
        LocalDateTime completedAt
) {
}

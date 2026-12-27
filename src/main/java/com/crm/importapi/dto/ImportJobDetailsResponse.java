package com.crm.importapi.dto;

import com.crm.importapi.enums.ImportStatus;

import java.time.LocalDateTime;

public record ImportJobDetailsResponse(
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
        String failureReason,
        Integer attemptCount,
        LocalDateTime createdAt,
        LocalDateTime startedAt,
        LocalDateTime completedAt,
        LocalDateTime cancelledAt,
        Long cancelledBy,
        String cancellationReason
) {
}

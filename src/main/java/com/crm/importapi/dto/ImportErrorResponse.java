package com.crm.importapi.dto;

import java.time.LocalDateTime;

public record ImportErrorResponse(
        Long errorId,
        Long recordNumber,
        String columnName,
        String rejectedValue,
        String errorMessage,
        LocalDateTime createdAt
) {
}
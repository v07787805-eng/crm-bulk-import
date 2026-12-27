
package com.crm.importapi.dto;

public record RowValidationError(
        String columnName,
        String rejectedValue,
        String errorMessage
) {
}

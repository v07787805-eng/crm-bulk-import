
package com.crm.importapi.dto;

import java.util.List;

public record ImportBatchRow(
        Long recordNumber,
        String externalRef,
        String fullName,
        String email,
        String phone,
        String countryCode,
        List<RowValidationError> errors
) {
}

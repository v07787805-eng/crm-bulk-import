
package com.crm.importapi.validation;

import com.crm.importapi.dto.ImportBatchRow;
import com.crm.importapi.dto.RowValidationError;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Component
public class CustomerRowValidator {

    private static final Set<String> ISO_COUNTRIES =
            Set.of(Locale.getISOCountries());

    public ImportBatchRow validate(ImportBatchRow row) {

        List<RowValidationError> errors =
                new ArrayList<>(row.errors() == null
                        ? List.of()
                        : row.errors());

        validateRequired(
                "external_ref", row.externalRef(), errors);

        validateRequired(
                "full_name", row.fullName(), errors);

        validateRequired(
                "email", row.email(), errors);

        validateEmail(row.email(), errors);
        validatePhone(row.phone(), errors);
        validateCountryCode(row.countryCode(), errors);

        return new ImportBatchRow(
                row.recordNumber(),
                row.externalRef(),
                row.fullName(),
                row.email(),
                row.phone(),
                row.countryCode(),
                errors
        );
    }

    private void validateRequired(
            String field,
            String value,
            List<RowValidationError> errors
    ) {
        if (value == null || value.isBlank()) {
            errors.add(new RowValidationError(
                    field,
                    value,
                    field + " is required"
            ));
        }
    }

    private void validateEmail(
            String email,
            List<RowValidationError> errors
    ) {
        if (email == null || email.isBlank()) {
            return;
        }

        String emailPattern =
                "^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$";

        if (!email.matches(emailPattern)) {
            errors.add(new RowValidationError(
                    "email",
                    email,
                    "Invalid email address"
            ));
        }
    }

    private void validatePhone(
            String phone,
            List<RowValidationError> errors
    ) {
        if (phone == null || phone.isBlank()) {
            return;
        }

        if (!phone.matches("\\d{7,15}")) {
            errors.add(new RowValidationError(
                    "phone",
                    phone,
                    "Phone must contain 7 to 15 digits"
            ));
        }
    }

    private void validateCountryCode(
            String countryCode,
            List<RowValidationError> errors
    ) {
        if (countryCode == null || countryCode.isBlank()) {
            return;
        }

        String normalized = countryCode.toUpperCase(Locale.ROOT);

        if (!ISO_COUNTRIES.contains(normalized)) {
            errors.add(new RowValidationError(
                    "country_code",
                    countryCode,
                    "Invalid two-letter ISO country code"
            ));
        }
    }
}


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

    private static final int MAX_EXTERNAL_REF_LENGTH = 100;
    private static final int MAX_FULL_NAME_LENGTH = 200;
    private static final int MAX_EMAIL_LENGTH = 255;

    private static final Set<String> ISO_COUNTRIES =
            Set.of(Locale.getISOCountries());

    public ImportBatchRow validate(ImportBatchRow row) {

        List<RowValidationError> errors =
                new ArrayList<>(row.errors() == null
                        ? List.of()
                        : row.errors());

        validateRequired(
                "external_ref", row.externalRef(), errors);
        validateMaxLength(
                "external_ref", row.externalRef(), MAX_EXTERNAL_REF_LENGTH, errors);

        validateRequired(
                "full_name", row.fullName(), errors);
        validateMaxLength(
                "full_name", row.fullName(), MAX_FULL_NAME_LENGTH, errors);

        validateRequired(
                "email", row.email(), errors);
        validateMaxLength(
                "email", row.email(), MAX_EMAIL_LENGTH, errors);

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

    private void validateMaxLength(
            String field,
            String value,
            int maxLength,
            List<RowValidationError> errors
    ) {
        if (value == null || value.isBlank()) {
            return;
        }

        if (value.codePointCount(0, value.length()) > maxLength) {
            errors.add(new RowValidationError(
                    field,
                    value,
                    field + " must not exceed " + maxLength + " characters"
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

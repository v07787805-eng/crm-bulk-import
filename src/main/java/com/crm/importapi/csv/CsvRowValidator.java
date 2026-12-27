
package com.crm.importapi.csv;

import org.apache.commons.csv.CSVRecord;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

@Component
public class CsvRowValidator {

    private static final Pattern EMAIL_PATTERN =
            Pattern.compile(
                    "^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$"
            );

    public void validateHeaders(
            List<String> headers,
            Map<String, String> mappingRules
    ) {
        Set<String> availableHeaders = new HashSet<>(headers);

        for (String csvHeader : mappingRules.values()) {
            if (!availableHeaders.contains(csvHeader)) {
                throw new IllegalArgumentException(
                        "Missing CSV column: " + csvHeader
                );
            }
        }
    }

    public void validate(
            List<String> headers,
            CSVRecord record,
            Map<String, String> mappingRules,
            Set<String> processedExternalRefs
    ) {

        String externalRef = getValue(
                record, mappingRules, "externalRef"
        );

        String fullName = getValue(
                record, mappingRules, "fullName"
        );

        String email = getValue(
                record, mappingRules, "email"
        );

        if (externalRef.isBlank()) {
            throw new IllegalArgumentException(
                    "External reference is required"
            );
        }

        if (fullName.isBlank()) {
            throw new IllegalArgumentException(
                    "Customer name is required"
            );
        }

        if (email.isBlank()) {
            throw new IllegalArgumentException(
                    "Email is required"
            );
        }

        if (!EMAIL_PATTERN.matcher(email).matches()) {
            throw new IllegalArgumentException(
                    "Invalid email format"
            );
        }

        if (processedExternalRefs.contains(externalRef)) {
            throw new IllegalArgumentException(
                    "Duplicate external reference in CSV: " + externalRef
            );
        }

        validateOptionalLength(
                getValue(record, mappingRules, "phone"),
                15,
                "Phone"
        );

        validateOptionalLength(
                getValue(record, mappingRules, "countryCode"),
                2,
                "Country code"
        );

        // Reserve the external reference only after successful validation.
        processedExternalRefs.add(externalRef);
    }

    private String getValue(
            CSVRecord record,
            Map<String, String> mappingRules,
            String customerField
    ) {

        String csvHeader = mappingRules.get(customerField);

        if (csvHeader == null) {
            return "";
        }

        String value = record.get(csvHeader);

        return value == null ? "" : value.trim();
    }

    private void validateOptionalLength(
            String value,
            int maxLength,
            String fieldName
    ) {

        if (!value.isBlank() && value.length() > maxLength) {
            throw new IllegalArgumentException(
                    fieldName + " cannot exceed " + maxLength + " characters"
            );
        }
    }
}

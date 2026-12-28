
package com.crm.importapi.validation;

import com.crm.importapi.dto.ImportBatchRow;
import com.crm.importapi.dto.RowValidationError;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CustomerRowValidatorTest {

    private CustomerRowValidator validator;

    @BeforeEach
    void setUp() {
        validator = new CustomerRowValidator();
    }

    private ImportBatchRow validRow() {
        return new ImportBatchRow(
                1L,
                "CUST-001",
                "John Doe",
                "john@example.com",
                "9876543210",
                "IN",
                List.of()
        );
    }

    @Test
    void shouldAcceptValidCustomerRow() {
        ImportBatchRow result = validator.validate(validRow());

        assertTrue(result.errors().isEmpty());
    }

    @Test
    void shouldAllowOptionalPhoneAndCountryCode() {
        ImportBatchRow row = new ImportBatchRow(
                1L,
                "CUST-001",
                "John Doe",
                "john@example.com",
                null,
                null,
                List.of()
        );

        ImportBatchRow result = validator.validate(row);

        assertTrue(result.errors().isEmpty());
    }

    @Test
    void shouldRejectMissingExternalReference() {
        ImportBatchRow row = new ImportBatchRow(
                1L, null, "John Doe", "john@example.com",
                "9876543210", "IN", List.of()
        );

        ImportBatchRow result = validator.validate(row);

        assertTrue(hasError(result, "external_ref"));
    }

    @Test
    void shouldRejectMissingCustomerName() {
        ImportBatchRow row = new ImportBatchRow(
                1L, "CUST-001", " ", "john@example.com",
                "9876543210", "IN", List.of()
        );

        ImportBatchRow result = validator.validate(row);

        assertTrue(hasError(result, "full_name"));
    }

    @Test
    void shouldRejectMissingEmail() {
        ImportBatchRow row = new ImportBatchRow(
                1L, "CUST-001", "John Doe", null,
                "9876543210", "IN", List.of()
        );

        ImportBatchRow result = validator.validate(row);

        assertTrue(hasError(result, "email"));
    }

    @Test
    void shouldRejectInvalidEmail() {
        ImportBatchRow row = new ImportBatchRow(
                1L, "CUST-001", "John Doe", "invalid-email",
                "9876543210", "IN", List.of()
        );

        ImportBatchRow result = validator.validate(row);

        assertTrue(hasError(result, "email"));
    }

    @Test
    void shouldRejectPhoneContainingNonDigits() {
        ImportBatchRow row = new ImportBatchRow(
                1L, "CUST-001", "John Doe", "john@example.com",
                "98765abc10", "IN", List.of()
        );

        ImportBatchRow result = validator.validate(row);

        assertTrue(hasError(result, "phone"));
    }

    @Test
    void shouldRejectPhoneShorterThanSevenDigits() {
        ImportBatchRow row = new ImportBatchRow(
                1L, "CUST-001", "John Doe", "john@example.com",
                "123456", "IN", List.of()
        );

        ImportBatchRow result = validator.validate(row);

        assertTrue(hasError(result, "phone"));
    }

    @Test
    void shouldRejectPhoneLongerThanFifteenDigits() {
        ImportBatchRow row = new ImportBatchRow(
                1L, "CUST-001", "John Doe", "john@example.com",
                "1234567890123456", "IN", List.of()
        );

        ImportBatchRow result = validator.validate(row);

        assertTrue(hasError(result, "phone"));
    }

    @Test
    void shouldRejectInvalidCountryCode() {
        ImportBatchRow row = new ImportBatchRow(
                1L, "CUST-001", "John Doe", "john@example.com",
                "9876543210", "IND", List.of()
        );

        ImportBatchRow result = validator.validate(row);

        assertTrue(hasError(result, "country_code"));
    }

    @Test
    void shouldAcceptLowercaseCountryCode() {
        ImportBatchRow row = new ImportBatchRow(
                1L, "CUST-001", "John Doe", "john@example.com",
                "9876543210", "in", List.of()
        );

        ImportBatchRow result = validator.validate(row);

        assertFalse(hasError(result, "country_code"));
    }

    @Test
    void shouldPreserveExistingErrors() {
        RowValidationError existingError = new RowValidationError(
                "email",
                "bad-value",
                "Previous validation error"
        );

        ImportBatchRow row = new ImportBatchRow(
                1L, "CUST-001", "John Doe", "john@example.com",
                "9876543210", "IN", List.of(existingError)
        );

        ImportBatchRow result = validator.validate(row);

        assertTrue(result.errors().contains(existingError));
        assertEquals(1, result.errors().size());
    }

    @Test
    void shouldReturnMultipleErrorsForInvalidRow() {
        ImportBatchRow row = new ImportBatchRow(
                1L, null, null, "invalid-email",
                "123", "IND", List.of()
        );

        ImportBatchRow result = validator.validate(row);

        assertEquals(5, result.errors().size());
        assertTrue(hasError(result, "external_ref"));
        assertTrue(hasError(result, "full_name"));
        assertTrue(hasError(result, "email"));
        assertTrue(hasError(result, "phone"));
        assertTrue(hasError(result, "country_code"));
    }

    @Test
    void shouldHandleNullErrorsListAndBlankOptionalFields() {
        ImportBatchRow row = new ImportBatchRow(
                1L, "CUST-001", "John Doe", "   ",
                "   ", "   ", null
        );

        ImportBatchRow result = validator.validate(row);

        assertEquals(1, result.errors().size());
        assertTrue(hasError(result, "email"));
    }

    private boolean hasError(
            ImportBatchRow row,
            String column
    ) {
        return row.errors().stream()
                .anyMatch(error -> error.columnName().equals(column));
    }
}
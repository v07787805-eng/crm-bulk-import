
package com.crm.importapi.csv;

import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class CsvRowValidatorTest {

    private CsvRowValidator validator;

    private final Map<String, String> mappingRules = Map.of(
            "externalRef", "Customer ID",
            "fullName", "Name",
            "email", "Email",
            "phone", "Phone",
            "countryCode", "Country"
    );

    @BeforeEach
    void setUp() {
        validator = new CsvRowValidator();
    }

    private CSVRecord createRecord(String row) throws IOException {
        String csv = """
                Customer ID,Name,Email,Phone,Country
                """ + row;

        CSVFormat format = CSVFormat.DEFAULT.builder()
                .setHeader()
                .setSkipHeaderRecord(true)
                .build();

        try (CSVParser parser = CSVParser.parse(csv, format)) {
            return parser.getRecords().get(0);
        }
    }

    private void assertInvalid(
            String row,
            String expectedMessage
    ) throws IOException {

        Set<String> processedRefs = new HashSet<>();

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> validator.validate(
                        List.of("Customer ID", "Name", "Email", "Phone", "Country"),
                        createRecord(row),
                        mappingRules,
                        processedRefs
                )
        );

        assertEquals(expectedMessage, exception.getMessage());
    }

    @Test
    void validateHeadersShouldAcceptAllMappedHeaders() {

        assertDoesNotThrow(() ->
                validator.validateHeaders(
                        List.of("Customer ID", "Name", "Email", "Phone", "Country"),
                        mappingRules
                )
        );
    }

    @Test
    void validateHeadersShouldRejectMissingHeader() {

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> validator.validateHeaders(
                        List.of("Customer ID", "Name", "Email"),
                        mappingRules
                )
        );

        assertTrue(exception.getMessage().startsWith("Missing CSV column:"));
    }

    @Test
    void validateShouldAcceptValidRecord() throws IOException {

        Set<String> processedRefs = new HashSet<>();

        validator.validate(
                List.of("Customer ID", "Name", "Email", "Phone", "Country"),
                createRecord("C001,John Doe,john@example.com,9876543210,IN"),
                mappingRules,
                processedRefs
        );

        assertTrue(processedRefs.contains("C001"));
    }

    @Test
    void validateShouldRejectBlankExternalReference() throws IOException {
        assertInvalid(
                ",John Doe,john@example.com,9876543210,IN",
                "External reference is required"
        );
    }

    @Test
    void validateShouldRejectBlankCustomerName() throws IOException {
        assertInvalid(
                "C001,,john@example.com,9876543210,IN",
                "Customer name is required"
        );
    }

    @Test
    void validateShouldRejectBlankEmail() throws IOException {
        assertInvalid(
                "C001,John Doe,,9876543210,IN",
                "Email is required"
        );
    }

    @Test
    void validateShouldRejectInvalidEmail() throws IOException {
        assertInvalid(
                "C001,John Doe,john@invalid,9876543210,IN",
                "Invalid email format"
        );
    }

    @Test
    void validateShouldRejectDuplicateExternalReference() throws IOException {

        Set<String> processedRefs = new HashSet<>();
        processedRefs.add("C001");

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> validator.validate(
                        List.of(),
                        createRecord("C001,John Doe,john@example.com,9876543210,IN"),
                        mappingRules,
                        processedRefs
                )
        );

        assertEquals(
                "Duplicate external reference in CSV: C001",
                exception.getMessage()
        );
    }

    @Test
    void validateShouldRejectPhoneLongerThan15Characters() throws IOException {
        assertInvalid(
                "C001,John Doe,john@example.com,1234567890123456,IN",
                "Phone cannot exceed 15 characters"
        );
    }

    @Test
    void validateShouldRejectCountryCodeLongerThan2Characters() throws IOException {
        assertInvalid(
                "C001,John Doe,john@example.com,9876543210,IND",
                "Country code cannot exceed 2 characters"
        );
    }

    @Test
    void validateShouldAcceptBlankOptionalFields() throws IOException {

        Set<String> processedRefs = new HashSet<>();

        assertDoesNotThrow(() ->
                validator.validate(
                        List.of(),
                        createRecord("C001,John Doe,john@example.com,,"),
                        mappingRules,
                        processedRefs
                )
        );

        assertTrue(processedRefs.contains("C001"));
    }

    @Test
    void validateShouldAcceptMaximumOptionalFieldLengths() throws IOException {

        Set<String> processedRefs = new HashSet<>();

        assertDoesNotThrow(() ->
                validator.validate(
                        List.of(),
                        createRecord(
                                "C001,John Doe,john@example.com,123456789012345,IN"
                        ),
                        mappingRules,
                        processedRefs
                )
        );
    }

    @Test
    void validateShouldNotReserveExternalReferenceWhenValidationFails()
            throws IOException {

        Set<String> processedRefs = new HashSet<>();

        assertThrows(
                IllegalArgumentException.class,
                () -> validator.validate(
                        List.of(),
                        createRecord("C001,John Doe,invalid-email,9876543210,IN"),
                        mappingRules,
                        processedRefs
                )
        );

        assertFalse(processedRefs.contains("C001"));
    }

    @Test
    void validateShouldHandleMissingOptionalMappings() throws IOException {

        Map<String, String> requiredOnlyMappings = Map.of(
                "externalRef", "Customer ID",
                "fullName", "Name",
                "email", "Email"
        );

        Set<String> processedRefs = new HashSet<>();

        assertDoesNotThrow(() ->
                validator.validate(
                        List.of(),
                        createRecord("C001,John Doe,john@example.com,9876543210,IN"),
                        requiredOnlyMappings,
                        processedRefs
                )
        );

        assertTrue(processedRefs.contains("C001"));
    }
}

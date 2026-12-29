
package com.crm.importapi.csv;

import com.crm.importapi.entity.ColumnMapping;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import tools.jackson.databind.json.JsonMapper;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class MappingRulesParserTest {

    private MappingRulesParser parser;

    @BeforeEach
    void setUp() {
        parser = new MappingRulesParser(JsonMapper.builder().build());
    }

    @Test
    void shouldParseValidRequiredFields() {
        String json = """
                {
                    "externalRef": "Customer ID",
                    "fullName": "Name",
                    "email": "Email"
                }
                """;

        Map<String, String> result = parser.parse(json);

        assertEquals(3, result.size());
        assertEquals("Customer ID", result.get("externalRef"));
        assertEquals("Name", result.get("fullName"));
        assertEquals("Email", result.get("email"));
    }

    @Test
    void shouldParseAllSupportedFields() {
        String json = """
                {
                    "externalRef": "Customer ID",
                    "fullName": "Name",
                    "email": "Email",
                    "phone": "Phone",
                    "countryCode": "Country"
                }
                """;

        Map<String, String> result = parser.parse(json);

        assertEquals(5, result.size());
        assertEquals("Phone", result.get("phone"));
        assertEquals("Country", result.get("countryCode"));
    }

    @Test
    void shouldTrimCsvHeaderValues() {
        String json = """
                {
                    "externalRef": "  Customer ID  ",
                    "fullName": " Name ",
                    "email": " Email "
                }
                """;

        Map<String, String> result = parser.parse(json);

        assertEquals("Customer ID", result.get("externalRef"));
        assertEquals("Name", result.get("fullName"));
        assertEquals("Email", result.get("email"));
    }

    @Test
    void shouldRejectNullJson() {
        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> parser.parse((String) null)
        );

        assertEquals("Mapping rules cannot be empty", exception.getMessage());
    }

    @Test
    void shouldRejectBlankJson() {
        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> parser.parse("   ")
        );

        assertEquals("Mapping rules cannot be empty", exception.getMessage());
    }

    @Test
    void shouldRejectMalformedJson() {
        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> parser.parse("{invalid json")
        );

        assertEquals("Invalid mapping rules JSON", exception.getMessage());
        assertNotNull(exception.getCause());
    }

    @Test
    void shouldRejectJsonArray() {
        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> parser.parse("""
                        ["externalRef", "fullName", "email"]
                        """)
        );

        assertEquals(
                "Mapping rules must be a JSON object",
                exception.getMessage()
        );
    }

    @Test
    void shouldRejectJsonString() {
        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> parser.parse("\"mapping rules\"")
        );

        assertEquals(
                "Mapping rules must be a JSON object",
                exception.getMessage()
        );
    }

    @Test
    void shouldRejectUnsupportedCustomerField() {
        String json = """
                {
                    "externalRef": "Customer ID",
                    "fullName": "Name",
                    "email": "Email",
                    "unknownField": "Unknown"
                }
                """;

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> parser.parse(json)
        );

        assertEquals(
                "Unsupported customer field: unknownField",
                exception.getMessage()
        );
    }

    @Test
    void shouldRejectNonStringCsvHeader() {
        String json = """
                {
                    "externalRef": "Customer ID",
                    "fullName": "Name",
                    "email": 123
                }
                """;

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> parser.parse(json)
        );

        assertEquals(
                "CSV header cannot be empty for: email",
                exception.getMessage()
        );
    }

    @Test
    void shouldRejectBlankCsvHeader() {
        String json = """
                {
                    "externalRef": "Customer ID",
                    "fullName": "Name",
                    "email": "   "
                }
                """;

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> parser.parse(json)
        );

        assertEquals(
                "CSV header cannot be empty for: email",
                exception.getMessage()
        );
    }

    @Test
    void shouldRejectMissingExternalRef() {
        String json = """
                {
                    "fullName": "Name",
                    "email": "Email"
                }
                """;

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> parser.parse(json)
        );

        assertEquals(
                "Mapping must include externalRef, fullName and email",
                exception.getMessage()
        );
    }

    @Test
    void shouldRejectMissingFullName() {
        String json = """
                {
                    "externalRef": "Customer ID",
                    "email": "Email"
                }
                """;

        assertEquals(
                "Mapping must include externalRef, fullName and email",
                assertThrows(
                        IllegalArgumentException.class,
                        () -> parser.parse(json)
                ).getMessage()
        );
    }

    @Test
    void shouldRejectMissingEmail() {
        String json = """
                {
                    "externalRef": "Customer ID",
                    "fullName": "Name"
                }
                """;

        assertEquals(
                "Mapping must include externalRef, fullName and email",
                assertThrows(
                        IllegalArgumentException.class,
                        () -> parser.parse(json)
                ).getMessage()
        );
    }

    @Test
    void shouldRejectDuplicateCsvHeaders() {
        String json = """
                {
                    "externalRef": "Customer ID",
                    "fullName": "Customer ID",
                    "email": "Email"
                }
                """;

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> parser.parse(json)
        );

        assertEquals(
                "A CSV column cannot map to multiple customer fields",
                exception.getMessage()
        );
    }

    @Test
    void shouldRejectNullColumnMapping() {
        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> parser.parse((ColumnMapping) null)
        );

        assertEquals("Mapping cannot be null", exception.getMessage());
    }

    @Test
    void shouldParseRulesFromColumnMapping() {
        ColumnMapping mapping = new ColumnMapping();
        mapping.setMappingRules("""
                {
                    "externalRef": "Customer ID",
                    "fullName": "Name",
                    "email": "Email"
                }
                """);

        Map<String, String> result = parser.parse(mapping);

        assertEquals(3, result.size());
        assertEquals("Customer ID", result.get("externalRef"));
        assertEquals("Name", result.get("fullName"));
        assertEquals("Email", result.get("email"));
    }

    @Test
    void shouldRejectEmptyRulesInsideColumnMapping() {
        ColumnMapping mapping = new ColumnMapping();
        mapping.setMappingRules(null);

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> parser.parse(mapping)
        );

        assertEquals("Mapping rules cannot be empty", exception.getMessage());
    }
}

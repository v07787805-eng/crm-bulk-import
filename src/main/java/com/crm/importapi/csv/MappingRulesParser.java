
package com.crm.importapi.csv;

import com.crm.importapi.entity.ColumnMapping;
import org.springframework.stereotype.Component;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

@Component
public class MappingRulesParser {

    private static final Set<String> SUPPORTED_FIELDS = Set.of(
            "externalRef",
            "fullName",
            "email",
            "phone",
            "countryCode"
    );

    private final JsonMapper jsonMapper;

    public MappingRulesParser(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    public Map<String, String> parse(ColumnMapping mapping) {
        if (mapping == null) {
            throw new IllegalArgumentException("Mapping cannot be null");
        }

        return parse(mapping.getMappingRules());
    }

    public Map<String, String> parse(String mappingRulesJson) {

        if (mappingRulesJson == null || mappingRulesJson.isBlank()) {
            throw new IllegalArgumentException(
                    "Mapping rules cannot be empty"
            );
        }

        try {
            JsonNode root = jsonMapper.readTree(mappingRulesJson);

            if (root == null || !root.isObject()) {
                throw new IllegalArgumentException(
                        "Mapping rules must be a JSON object"
                );
            }

            Map<String, String> rules = new LinkedHashMap<>();

            root.properties().forEach(entry -> {

                String customerField = entry.getKey();
                JsonNode csvHeader = entry.getValue();

                if (!SUPPORTED_FIELDS.contains(customerField)) {
                    throw new IllegalArgumentException(
                            "Unsupported customer field: " + customerField
                    );
                }

                if (!csvHeader.isString()
                        || csvHeader.asString().isBlank()) {
                    throw new IllegalArgumentException(
                            "CSV header cannot be empty for: " + customerField
                    );
                }

                rules.put(customerField, csvHeader.asString().trim());
            });

            if (!rules.containsKey("externalRef")
                    || !rules.containsKey("fullName")
                    || !rules.containsKey("email")) {
                throw new IllegalArgumentException(
                        "Mapping must include externalRef, fullName and email"
                );
            }

            if (rules.values().stream().distinct().count()
                    != rules.size()) {
                throw new IllegalArgumentException(
                        "A CSV column cannot map to multiple customer fields"
                );
            }

            return Map.copyOf(rules);

        } catch (JacksonException exception) {
            throw new IllegalArgumentException(
                    "Invalid mapping rules JSON",
                    exception
            );
        }
    }
}

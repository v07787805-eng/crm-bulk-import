
package com.crm.importapi.csv;

import com.crm.importapi.dto.ImportBatchRow;
import com.crm.importapi.dto.RowValidationError;
import org.apache.commons.csv.CSVRecord;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Component
public class CsvRowMapper {

    public ImportBatchRow map(
            CSVRecord record,
            long recordNumber,
            Map<String, String> mapping
    ) {

        List<RowValidationError> errors = new ArrayList<>();

        String externalRef = getValue(
                record, mapping, "external_ref", errors
        );

        String fullName = getValue(
                record, mapping, "full_name", errors
        );

        String email = getValue(
                record, mapping, "email", errors
        );

        String phone = getValue(
                record, mapping, "phone", errors
        );

        String countryCode = getValue(
                record, mapping, "country_code", errors
        );

        return new ImportBatchRow(
                recordNumber,
                externalRef,
                fullName,
                email,
                phone,
                countryCode,
                errors
        );
    }

    private String getValue(
            CSVRecord record,
            Map<String, String> mapping,
            String targetField,
            List<RowValidationError> errors
    ) {

        String csvColumn = mapping.get(targetField);

        if (csvColumn == null || csvColumn.isBlank()) {
            errors.add(new RowValidationError(
                    targetField,
                    null,
                    "No CSV column mapped for this field"
            ));
            return null;
        }

        if (!record.isMapped(csvColumn)) {
            errors.add(new RowValidationError(
                    targetField,
                    null,
                    "Mapped CSV column does not exist: " + csvColumn
            ));
            return null;
        }

        String value = record.get(csvColumn);

        return value == null || value.isBlank()
                ? null
                : value.trim();
    }
}

package com.crm.importapi.service;

import com.crm.importapi.entity.ImportError;
import com.crm.importapi.repository.ImportErrorRepository;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.ByteArrayOutputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ImportErrorCsvExportServiceTest {

    private ImportError error(long recordNumber, String col, String val, String msg) {
        ImportError err = new ImportError();
        err.setRecordNumber(recordNumber);
        err.setColumnName(col);
        err.setRejectedValue(val);
        err.setErrorMessage(msg);
        ReflectionTestUtils.setField(err, "createdAt", LocalDateTime.of(2026, 12, 28, 12, 0));
        return err;
    }

    @Test
    void shouldNeutralizeFormulaInjectionPrefixesAndPreserveFormattingAndDbValues() throws Exception {
        ImportErrorRepository repo = mock(ImportErrorRepository.class);
        ImportErrorCsvExportService service = new ImportErrorCsvExportService(repo);

        List<ImportError> errors = List.of(
                error(1L, "email", "=cmd|'/C calc'!A0", "Invalid email"),
                error(2L, "full_name", "+1+1", "Bad name"),
                error(3L, "full_name", "-2+3", "Bad name"),
                error(4L, "email", "@SUM(1,1)", "Invalid email"),
                error(5L, "email", "\t=1+1", "Invalid email"),
                error(6L, "email", "\r=1+1", "Invalid email"),
                error(7L, "full_name", "  =HYPERLINK(\"http://evil\")", "Invalid name"),
                error(8L, "full_name", "Doe, \"John\"\nLine2", "Contains comma, quote, newline"),
                error(9L, "email", "alice@example.com", "Duplicate external reference")
        );

        when(repo.findAllByJobId(eq(10L), any(Pageable.class)))
                .thenReturn(new PageImpl<>(errors));

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        service.writeErrors(10L, out);

        String csv = out.toString(StandardCharsets.UTF_8);
        try (CSVParser parser = CSVFormat.DEFAULT.builder()
                .setHeader()
                .setSkipHeaderRecord(true)
                .get()
                .parse(new StringReader(csv))) {
            List<CSVRecord> records = parser.getRecords();
            assertEquals(9, records.size());

            assertEquals("'=cmd|'/C calc'!A0", records.get(0).get("rejected_value"));
            assertEquals("'+1+1", records.get(1).get("rejected_value"));
            assertEquals("'-2+3", records.get(2).get("rejected_value"));
            assertEquals("'@SUM(1,1)", records.get(3).get("rejected_value"));
            assertEquals("'\t=1+1", records.get(4).get("rejected_value"));
            assertEquals("'\r=1+1", records.get(5).get("rejected_value"));
            assertEquals("'  =HYPERLINK(\"http://evil\")", records.get(6).get("rejected_value"));
            assertEquals("Doe, \"John\"\nLine2", records.get(7).get("rejected_value"));
            assertEquals("alice@example.com", records.get(8).get("rejected_value"));
            assertEquals("Duplicate external reference", records.get(8).get("error_message"));
        }

        // Stored DB entity values must remain unmodified
        assertEquals("=cmd|'/C calc'!A0", errors.get(0).getRejectedValue());
    }
}

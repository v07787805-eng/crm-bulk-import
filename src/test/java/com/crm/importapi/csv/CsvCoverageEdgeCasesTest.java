package com.crm.importapi.csv;

import com.crm.importapi.dto.ImportBatchRow;
import com.crm.importapi.repository.ImportCheckpointRepository;
import com.crm.importapi.repository.ImportJobRepository;
import com.crm.importapi.service.ImportBatchProcessor;
import com.crm.importapi.service.ImportJobLeaseService;
import com.crm.importapi.storage.FileStorageService;
import com.crm.importapi.validation.CustomerRowValidator;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class CsvCoverageEdgeCasesTest {

    @Test
    void csvImportReaderShouldIterateRecords() throws Exception {
        CsvImportReader reader = new CsvImportReader();
        CSVParser parser = CSVFormat.DEFAULT.builder()
                .setHeader()
                .setSkipHeaderRecord(true)
                .get()
                .parse(new StringReader("A,B\n1,2\n"));
        var it = reader.records(parser);
        assertTrue(it.hasNext());
        assertEquals("1", it.next().get("A"));
    }

    @Test
    void csvReaderServiceShouldReadRowsAndHandleEmptyAndIoErrors() {
        FileStorageService storage = mock(FileStorageService.class);
        CsvReaderService service = new CsvReaderService(storage);

        when(storage.download("valid.csv")).thenReturn(
                new ByteArrayInputStream("Name,Email\nAlice,a@example.com\n".getBytes(StandardCharsets.UTF_8))
        );
        List<Long> rows = new ArrayList<>();
        service.read("valid.csv", (rowNum, headers, rec) -> rows.add(rowNum));
        assertEquals(List.of(1L), rows);

        when(storage.download("empty.csv")).thenReturn(new ByteArrayInputStream(new byte[0]));
        assertThrows(IllegalArgumentException.class,
                () -> service.read("empty.csv", (r, h, rec) -> {}));

        when(storage.download("broken.csv")).thenReturn(new InputStream() {
            @Override
            public int read() throws IOException {
                throw new IOException("read fail");
            }
        });
        assertThrows(IllegalStateException.class,
                () -> service.read("broken.csv", (r, h, rec) -> {}));
    }

    @Test
    void csvRowMapperShouldHandleMissingBlankAndUnmappedColumns() throws Exception {
        CsvRowMapper mapper = new CsvRowMapper();
        CSVParser parser = CSVFormat.DEFAULT.builder()
                .setHeader()
                .setSkipHeaderRecord(true)
                .get()
                .parse(new StringReader("Name,Email\n   ,a@example.com\n"));
        CSVRecord record = parser.iterator().next();

        ImportBatchRow row = mapper.map(record, 1L, Map.of(
                "external_ref", "   ",
                "full_name", "Name",
                "email", "MissingCol"
        ));

        assertNull(row.externalRef());
        assertNull(row.fullName());
        assertNull(row.email());
        assertEquals(4, row.errors().size()); // external_ref blank, email unmapped, phone/country missing

        CSVRecord mockedRec = mock(CSVRecord.class);
        when(mockedRec.isMapped("Email")).thenReturn(true);
        when(mockedRec.get("Email")).thenReturn(null);
        ImportBatchRow nullValRow = mapper.map(mockedRec, 2L, Map.of("email", "Email"));
        assertNull(nullValRow.email());
    }

    @Test
    void csvRowValidatorShouldHandleNullRecordValue() {
        CsvRowValidator validator = new CsvRowValidator();
        CSVRecord record = mock(CSVRecord.class);
        when(record.get("Customer ID")).thenReturn(null);
        when(record.get("Name")).thenReturn("Alice");
        when(record.get("Email")).thenReturn("a@example.com");
        when(record.get("Phone")).thenReturn(null);
        when(record.get("Country")).thenReturn("US");

        Map<String, String> mapping = Map.of(
                "externalRef", "Customer ID",
                "fullName", "Name",
                "email", "Email",
                "phone", "Phone",
                "countryCode", "Country"
        );
        List<String> headers = List.of("Customer ID", "Name", "Email", "Phone", "Country");

        assertThrows(IllegalArgumentException.class,
                () -> validator.validate(headers, record, mapping, new java.util.HashSet<>()));
    }

    @Test
    void mappingRulesParserShouldRejectNullJsonNode() {
        JsonMapper mapper = mock(JsonMapper.class);
        when(mapper.readTree("null")).thenReturn((JsonNode) null);
        MappingRulesParser parser = new MappingRulesParser(mapper);

        assertThrows(IllegalArgumentException.class, () -> parser.parse("null"));
    }

    @Test
    void csvBatchImportServiceShouldCoverValidationAndCancellationBeforeTailBatch() throws Exception {
        ImportJobRepository repo = mock(ImportJobRepository.class);
        ImportCheckpointRepository cpRepo = mock(ImportCheckpointRepository.class);
        ImportBatchProcessor processor = mock(ImportBatchProcessor.class);
        ImportJobLeaseService leaseService = mock(ImportJobLeaseService.class);

        CsvBatchImportService batchService = new CsvBatchImportService(
                new CsvImportReader(),
                new CsvRowMapper(),
                new CustomerRowValidator(),
                processor,
                JsonMapper.builder().build(),
                leaseService,
                cpRepo,
                repo
        );

        String validMapping = """
                {
                  "external_ref": "Customer ID",
                  "full_name": "Name",
                  "email": "Email",
                  "phone": "Phone",
                  "country_code": "Country"
                }
                """;

        // Empty CSV -> no headers
        assertThrows(IllegalArgumentException.class, () -> batchService.process(
                new ByteArrayInputStream(new byte[0]), validMapping, 1L, "w-1", "t-1"
        ));

        // Blank mapping column
        assertThrows(IllegalArgumentException.class, () -> batchService.process(
                new ByteArrayInputStream("Customer ID,Name,Email,Phone,Country\n1,A,a@b.com,1234567,US\n".getBytes(StandardCharsets.UTF_8)),
                "{\"external_ref\":\" \",\"full_name\":\"Name\",\"email\":\"Email\",\"phone\":\"Phone\",\"country_code\":\"Country\"}",
                1L, "w-1", "t-1"
        ));

        // Mapped CSV column missing from headers
        assertThrows(IllegalArgumentException.class, () -> batchService.process(
                new ByteArrayInputStream("Customer ID,Name\n1,A\n".getBytes(StandardCharsets.UTF_8)),
                validMapping,
                1L, "w-1", "t-1"
        ));

        // Tail batch skipped when cancellation requested before tail batch
        var cp = new com.crm.importapi.entity.ImportCheckpoint();
        cp.setLastCommittedRecordNumber(2L);
        when(cpRepo.findByJobId(99L)).thenReturn(Optional.of(cp));
        when(repo.isCancellationRequested(99L)).thenReturn(true);

        String csv = "Customer ID,Name,Email,Phone,Country\n"
                + " ,A,a@b.com,1234567,US\n"
                + "C2,B,b@b.com,1234567,US\n"
                + "C3,C,c@b.com,1234567,US\n";
        batchService.process(
                new ByteArrayInputStream(csv.getBytes(StandardCharsets.UTF_8)),
                validMapping, 99L, "w-1", "t-1"
        );
        verifyNoInteractions(processor);
    }
}

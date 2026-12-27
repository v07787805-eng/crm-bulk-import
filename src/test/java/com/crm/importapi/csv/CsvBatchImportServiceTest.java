
package com.crm.importapi.csv;

import com.crm.importapi.dto.ImportBatchRow;
import com.crm.importapi.repository.ImportCheckpointRepository;
import com.crm.importapi.service.ImportBatchProcessor;
import com.crm.importapi.service.ImportJobLeaseService;
import com.crm.importapi.validation.CustomerRowValidator;
import org.apache.commons.csv.CSVParser;
import tools.jackson.databind.json.JsonMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CsvBatchImportServiceTest {

    @Mock
    private CsvImportReader csvImportReader;

    @Mock
    private CsvRowMapper csvRowMapper;

    @Mock
    private CustomerRowValidator customerRowValidator;

    @Mock
    private ImportBatchProcessor importBatchProcessor;

    @Mock
    private ImportJobLeaseService importJobLeaseService;

    @Mock
    private ImportCheckpointRepository checkpointRepository;

    private CsvBatchImportService service;

    private final JsonMapper objectMapper = JsonMapper.builder().build();

    private static final String MAPPING = """
            {
              "external_ref": "External Ref",
              "full_name": "Full Name",
              "email": "Email",
              "phone": "Phone",
              "country_code": "Country"
            }
            """;

    @BeforeEach
    void setUp() {
        service = new CsvBatchImportService(
                csvImportReader,
                csvRowMapper,
                customerRowValidator,
                importBatchProcessor,
                objectMapper,
                importJobLeaseService,
                checkpointRepository
        );
    }

    private ByteArrayInputStream csvInput(String csv) {
        return new ByteArrayInputStream(
                csv.getBytes(StandardCharsets.UTF_8)
        );
    }

    private CSVParser stubParser(String csv) throws Exception {
        CSVParser parser = new CsvImportReader().open(csvInput(csv));
        when(csvImportReader.open(any())).thenReturn(parser);
        return parser;
    }

    private String oneRowCsv() {
        return """
                External Ref,Full Name,Email,Phone,Country
                C001,John Doe,john@example.com,9876543210,IN
                """;
    }

    private ImportBatchRow createRow(long number) {
        return new ImportBatchRow(
                number,
                "C" + number,
                "Customer " + number,
                "customer" + number + "@example.com",
                "9876543210",
                "IN",
                List.of()
        );
    }

    private void stubRowMapping() {
        when(csvRowMapper.map(any(), anyLong(), anyMap()))
                .thenAnswer(invocation ->
                        createRow(invocation.getArgument(1)));

        when(customerRowValidator.validate(any()))
                .thenAnswer(invocation -> invocation.getArgument(0));
    }

    private String createCsvWithRows(int count) {
        StringBuilder csv = new StringBuilder(
                "External Ref,Full Name,Email,Phone,Country\n"
        );

        for (int i = 1; i <= count; i++) {
            csv.append("C").append(i)
                    .append(",Customer ").append(i)
                    .append(",customer").append(i)
                    .append("@example.com,9876543210,IN\n");
        }

        return csv.toString();
    }

    @Test
    void shouldRejectInvalidMappingJson() {

        assertThrows(
                Exception.class,
                () -> service.process(
                        csvInput(oneRowCsv()),
                        "invalid-json",
                        1L,
                        "worker-1",
                        "token-1"
                )
        );

        verifyNoInteractions(importBatchProcessor);
    }

    @Test
    void shouldRejectMappingWithMissingRequiredField() throws Exception {

        CSVParser parser = stubParser(oneRowCsv());

        String invalidMapping = """
                {
                  "external_ref": "External Ref",
                  "full_name": "Full Name"
                }
                """;

        when(checkpointRepository.findByJobId(anyLong()))
                .thenReturn(Optional.empty());

        assertThrows(
                IllegalArgumentException.class,
                () -> service.process(
                        csvInput(oneRowCsv()),
                        invalidMapping,
                        1L,
                        "worker-1",
                        "token-1"
                )
        );

        verifyNoInteractions(importBatchProcessor);
        parser.close();
    }

    @Test
    void shouldRejectNullMapping() throws Exception {

        CSVParser parser = stubParser(oneRowCsv());

        when(checkpointRepository.findByJobId(anyLong()))
                .thenReturn(Optional.empty());

        assertThrows(
                IllegalArgumentException.class,
                () -> service.process(
                        csvInput(oneRowCsv()),
                        "null",
                        1L,
                        "worker-1",
                        "token-1"
                )
        );

        verifyNoInteractions(importBatchProcessor);
        parser.close();
    }

    @Test
    void shouldProcessValidCsvRecords() throws Exception {

        CSVParser parser = stubParser(oneRowCsv());

        when(checkpointRepository.findByJobId(anyLong()))
                .thenReturn(Optional.empty());

        stubRowMapping();

        when(importJobLeaseService.renewLease(
                1L, "worker-1", "token-1"
        )).thenReturn(true);

        AtomicInteger processedBatchSize = new AtomicInteger(-1);

        doAnswer(invocation -> {
            List<ImportBatchRow> rows = invocation.getArgument(3);
            processedBatchSize.set(rows.size());
            return null;
        }).when(importBatchProcessor).processBatch(
                eq(1L),
                eq("worker-1"),
                eq("token-1"),
                anyList(),
                anySet()
        );

        service.process(
                csvInput(oneRowCsv()),
                MAPPING,
                1L,
                "worker-1",
                "token-1"
        );

        assertEquals(1, processedBatchSize.get());

        verify(importJobLeaseService).renewLease(
                1L, "worker-1", "token-1"
        );

        parser.close();
    }

    @Test
    void shouldRenewLeaseBeforeProcessingFullBatch() throws Exception {

        String csv = createCsvWithRows(500);
        CSVParser parser = stubParser(csv);

        when(checkpointRepository.findByJobId(anyLong()))
                .thenReturn(Optional.empty());

        stubRowMapping();

        when(importJobLeaseService.renewLease(
                1L, "worker-1", "token-1"
        )).thenReturn(true);

        AtomicInteger processedBatchSize = new AtomicInteger(-1);

        doAnswer(invocation -> {
            List<ImportBatchRow> rows = invocation.getArgument(3);
            processedBatchSize.set(rows.size());
            return null;
        }).when(importBatchProcessor).processBatch(
                eq(1L),
                eq("worker-1"),
                eq("token-1"),
                anyList(),
                anySet()
        );

        service.process(
                csvInput(csv),
                MAPPING,
                1L,
                "worker-1",
                "token-1"
        );

        verify(importJobLeaseService).renewLease(
                1L, "worker-1", "token-1"
        );

        assertEquals(500, processedBatchSize.get());

        parser.close();
    }

    @Test
    void shouldStopProcessingWhenLeaseRenewalFails() throws Exception {

        String csv = createCsvWithRows(500);
        CSVParser parser = stubParser(csv);

        when(checkpointRepository.findByJobId(anyLong()))
                .thenReturn(Optional.empty());

        stubRowMapping();

        when(importJobLeaseService.renewLease(
                1L, "worker-1", "token-1"
        )).thenReturn(false);

        assertThrows(
                IllegalStateException.class,
                () -> service.process(
                        csvInput(csv),
                        MAPPING,
                        1L,
                        "worker-1",
                        "token-1"
                )
        );

        verify(importJobLeaseService).renewLease(
                1L, "worker-1", "token-1"
        );

        verifyNoInteractions(importBatchProcessor);

        parser.close();
    }
}

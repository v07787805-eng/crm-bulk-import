
package com.crm.importapi.service;

import com.crm.importapi.csv.CsvReaderService;
import com.crm.importapi.csv.CsvRowHandler;
import com.crm.importapi.csv.CsvRowValidator;
import com.crm.importapi.csv.MappingRulesParser;
import com.crm.importapi.entity.ImportJob;
import com.crm.importapi.entity.Tenant;
import com.crm.importapi.enums.ImportStatus;
import com.crm.importapi.repository.ImportJobRepository;

import org.apache.commons.csv.CSVRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ImportProcessingServiceTest {

    @Mock
    private ImportJobRepository importJobRepository;

    @Mock
    private CsvReaderService csvReaderService;

    @Mock
    private MappingRulesParser mappingRulesParser;

    @Mock
    private CsvRowValidator csvRowValidator;

    @Mock
    private CustomerService customerService;

    @Mock
    private ImportJob job;

    @Mock
    private Tenant tenant;

    @Mock
    private CSVRecord record;

    @InjectMocks
    private ImportProcessingService importProcessingService;

    private final Long jobId = 1L;
    private final Long tenantId = 10L;

    private final Map<String, String> mappingRules = Map.of(
            "externalRef", "External Ref",
            "fullName", "Name",
            "email", "Email"
    );

    @BeforeEach
    void setUp() {

        lenient().when(importJobRepository.findById(jobId))
                .thenReturn(Optional.of(job));

        lenient().when(job.getStatus())
                .thenReturn(ImportStatus.QUEUED);

        lenient().when(job.getTenant())
                .thenReturn(tenant);

        lenient().when(tenant.getId())
                .thenReturn(tenantId);

        lenient().when(job.getStorageKey())
                .thenReturn("customers.csv");

        lenient().when(job.getMappingSnapshot())
                .thenReturn("{}");

        lenient().when(job.getDryRun())
                .thenReturn(false);

        lenient().when(mappingRulesParser.parse("{}"))
                .thenReturn(mappingRules);
    }

    @Test
    void shouldThrowExceptionWhenJobDoesNotExist() {

        when(importJobRepository.findById(jobId))
                .thenReturn(Optional.empty());

        assertThrows(
                IllegalArgumentException.class,
                () -> importProcessingService.processImport(jobId)
        );

        verifyNoInteractions(csvReaderService);
    }

    @Test
    void shouldRejectJobThatIsNotQueued() {

        when(job.getStatus())
                .thenReturn(ImportStatus.PROCESSING);

        assertThrows(
                IllegalStateException.class,
                () -> importProcessingService.processImport(jobId)
        );

        verify(importJobRepository, never()).save(any());
        verifyNoInteractions(csvReaderService);
    }

    @Test
    void shouldProcessValidCustomerSuccessfully() {

        stubValidRecord();
        simulateCsvRow();

        when(customerService.existsByExternalRef(tenantId, "CUST001"))
                .thenReturn(false);

        importProcessingService.processImport(jobId);

        verify(customerService).createCustomer(
                tenantId,
                "CUST001",
                "John Smith",
                "john@example.com",
                "",
                ""
        );

        verify(job).setStatus(ImportStatus.PROCESSING);
        verify(job).setStatus(ImportStatus.COMPLETED);

        verify(job).setTotalRecords(1L);
        verify(job).setProcessedRecords(1L);
        verify(job).setCreatedRecords(1L);
        verify(job, times(2)).setFailedRecords(0L);

        verify(importJobRepository, times(2)).save(job);
    }

    @Test
    void shouldNotCreateCustomersDuringDryRun() {

        when(job.getDryRun()).thenReturn(true);

        when(record.get("External Ref"))
                .thenReturn("CUST001");

        simulateCsvRow();

        when(customerService.existsByExternalRef(tenantId, "CUST001"))
                .thenReturn(false);

        importProcessingService.processImport(jobId);

        verify(customerService, never()).createCustomer(
                anyLong(),
                anyString(),
                anyString(),
                anyString(),
                anyString(),
                anyString()
        );

        verify(job).setStatus(ImportStatus.COMPLETED);
        verify(job).setProcessedRecords(1L);
        verify(job, times(2)).setCreatedRecords(0L);
        verify(job, times(2)).setFailedRecords(0L);
    }

    @Test
    void shouldCountDuplicateCustomerAsFailedRow() {

        when(record.get("External Ref"))
                .thenReturn("CUST001");

        simulateCsvRow();

        when(customerService.existsByExternalRef(tenantId, "CUST001"))
                .thenReturn(true);

        importProcessingService.processImport(jobId);

        verify(customerService, never()).createCustomer(
                anyLong(),
                anyString(),
                anyString(),
                anyString(),
                anyString(),
                anyString()
        );

        verify(job).setTotalRecords(1L);
        verify(job).setProcessedRecords(1L);
        verify(job, times(2)).setCreatedRecords(0L);
        verify(job).setFailedRecords(1L);
        verify(job).setStatus(ImportStatus.COMPLETED);
    }

    @Test
    void shouldCountValidationFailureAsFailedRow() {

        doThrow(new IllegalArgumentException("Invalid customer email"))
                .when(csvRowValidator)
                .validate(
                        anyList(),
                        any(CSVRecord.class),
                        anyMap(),
                        anySet()
                );

        simulateCsvRow();

        importProcessingService.processImport(jobId);

        verify(customerService, never()).createCustomer(
                anyLong(),
                anyString(),
                anyString(),
                anyString(),
                anyString(),
                anyString()
        );

        verify(job).setProcessedRecords(1L);
        verify(job, times(2)).setCreatedRecords(0L);
        verify(job).setFailedRecords(1L);
        verify(job).setStatus(ImportStatus.COMPLETED);
    }

    @Test
    void shouldMarkJobFailedWhenCsvReadingFails() {

        doThrow(new IllegalStateException("Unable to read CSV"))
                .when(csvReaderService)
                .read(eq("customers.csv"), any(CsvRowHandler.class));

        importProcessingService.processImport(jobId);

        verify(job).setStatus(ImportStatus.PROCESSING);
        verify(job).setStatus(ImportStatus.FAILED);
        verify(job).setCompletedAt(any());

        verify(importJobRepository, times(2)).save(job);
    }

    @Test
    void shouldCountInvalidHeadersAsFailedRow() {

        doAnswer(invocation -> {

            CsvRowHandler handler = invocation.getArgument(1);

            handler.handle(
                    1L,
                    List.of("External Ref", "Name"),
                    record
            );

            return null;

        }).when(csvReaderService)
                .read(eq("customers.csv"), any(CsvRowHandler.class));

        doThrow(new IllegalArgumentException("Missing CSV column"))
                .when(csvRowValidator)
                .validateHeaders(anyList(), anyMap());

        importProcessingService.processImport(jobId);

        verify(job).setTotalRecords(1L);
        verify(job).setProcessedRecords(1L);
        verify(job, times(2)).setCreatedRecords(0L);
        verify(job).setFailedRecords(1L);
        verify(job).setStatus(ImportStatus.COMPLETED);

        verify(customerService, never()).createCustomer(
                anyLong(),
                anyString(),
                anyString(),
                anyString(),
                anyString(),
                anyString()
        );
    }

    private void stubValidRecord() {

        when(record.get("External Ref"))
                .thenReturn("CUST001");

        when(record.get("Name"))
                .thenReturn("John Smith");

        when(record.get("Email"))
                .thenReturn("john@example.com");
    }

    private void simulateCsvRow() {

        doAnswer(invocation -> {

            CsvRowHandler handler = invocation.getArgument(1);

            handler.handle(
                    1L,
                    List.of("External Ref", "Name", "Email"),
                    record
            );

            return null;

        }).when(csvReaderService)
                .read(eq("customers.csv"), any(CsvRowHandler.class));
    }
}

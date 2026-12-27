
package com.crm.importapi.service;

import com.crm.importapi.csv.CsvReaderService;
import com.crm.importapi.csv.CsvRowValidator;
import com.crm.importapi.csv.MappingRulesParser;
import com.crm.importapi.entity.ImportJob;
import com.crm.importapi.enums.ImportStatus;
import com.crm.importapi.repository.ImportJobRepository;

import org.apache.commons.csv.CSVRecord;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class ImportProcessingService {

    private final ImportJobRepository importJobRepository;
    private final CsvReaderService csvReaderService;
    private final MappingRulesParser mappingRulesParser;
    private final CsvRowValidator csvRowValidator;
    private final CustomerService customerService;

    public ImportProcessingService(
            ImportJobRepository importJobRepository,
            CsvReaderService csvReaderService,
            MappingRulesParser mappingRulesParser,
            CsvRowValidator csvRowValidator,
            CustomerService customerService
    ) {
        this.importJobRepository = importJobRepository;
        this.csvReaderService = csvReaderService;
        this.mappingRulesParser = mappingRulesParser;
        this.csvRowValidator = csvRowValidator;
        this.customerService = customerService;
    }

    public void processImport(Long jobId) {

        ImportJob job = importJobRepository.findById(jobId)
                .orElseThrow(() ->
                        new IllegalArgumentException("Import job not found")
                );

        if (job.getStatus() != ImportStatus.QUEUED) {
            throw new IllegalStateException(
                    "Only queued import jobs can be processed"
            );
        }

        job.setStatus(ImportStatus.PROCESSING);
        job.setStartedAt(LocalDateTime.now());
        job.setProcessedRecords(0L);
        job.setCreatedRecords(0L);
        job.setFailedRecords(0L);

        importJobRepository.save(job);

        Long tenantId = job.getTenant().getId();
        String storageKey = job.getStorageKey();
        boolean dryRun = Boolean.TRUE.equals(job.getDryRun());

        try {
            Map<String, String> mappingRules =
                    mappingRulesParser.parse(job.getMappingSnapshot());

            Set<String> processedExternalRefs = new HashSet<>();

            long[] processed = {0};
            long[] created = {0};
            long[] failed = {0};
            boolean[] headersValidated = {false};

            csvReaderService.read(storageKey, (rowNumber, headers, record) -> {

                try {
                    if (!headersValidated[0]) {
                        csvRowValidator.validateHeaders(
                                headers,
                                mappingRules
                        );

                        headersValidated[0] = true;
                    }

                    csvRowValidator.validate(
                            headers,
                            record,
                            mappingRules,
                            processedExternalRefs
                    );

                    String externalRef = getValue(
                            record, mappingRules, "externalRef"
                    );

                    if (customerService.existsByExternalRef(
                            tenantId, externalRef
                    )) {
                        throw new IllegalArgumentException(
                                "Customer already exists with external reference: "
                                        + externalRef
                        );
                    }

                    if (!dryRun) {
                        customerService.createCustomer(
                                tenantId,
                                externalRef,
                                getValue(record, mappingRules, "fullName"),
                                getValue(record, mappingRules, "email"),
                                getValue(record, mappingRules, "phone"),
                                getValue(record, mappingRules, "countryCode")
                        );

                        created[0]++;
                    }

                } catch (Exception exception) {
                    failed[0]++;
                }

                processed[0]++;
            });

            job.setTotalRecords(processed[0]);
            job.setProcessedRecords(processed[0]);
            job.setCreatedRecords(created[0]);
            job.setFailedRecords(failed[0]);
            job.setStatus(ImportStatus.COMPLETED);

        } catch (Exception exception) {

            job.setStatus(ImportStatus.FAILED);
        }

        job.setCompletedAt(LocalDateTime.now());

        importJobRepository.save(job);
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
}

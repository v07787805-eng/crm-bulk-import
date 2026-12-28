
package com.crm.importapi.csv;

import com.crm.importapi.dto.ImportBatchRow;
import com.crm.importapi.entity.ImportCheckpoint;
import com.crm.importapi.repository.ImportCheckpointRepository;
import com.crm.importapi.service.ImportBatchProcessor;
import com.crm.importapi.service.ImportJobLeaseService;
import com.crm.importapi.repository.ImportJobRepository;
import com.crm.importapi.validation.CustomerRowValidator;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class CsvBatchImportService {

    private static final int BATCH_SIZE = 500;

    private static final List<String> REQUIRED_FIELDS = List.of(
            "external_ref",
            "full_name",
            "email",
            "phone",
            "country_code"
    );

    private final CsvImportReader csvImportReader;
    private final CsvRowMapper csvRowMapper;
    private final CustomerRowValidator customerRowValidator;
    private final ImportBatchProcessor importBatchProcessor;
    private final JsonMapper objectMapper;
    private final ImportJobLeaseService importJobLeaseService;
    private final ImportCheckpointRepository checkpointRepository;
    private final ImportJobRepository importJobRepository;

    public CsvBatchImportService(
            CsvImportReader csvImportReader,
            CsvRowMapper csvRowMapper,
            CustomerRowValidator customerRowValidator,
            ImportBatchProcessor importBatchProcessor,
            JsonMapper objectMapper,
            ImportJobLeaseService importJobLeaseService,
            ImportCheckpointRepository checkpointRepository
    ) {
        this(
                csvImportReader,
                csvRowMapper,
                customerRowValidator,
                importBatchProcessor,
                objectMapper,
                importJobLeaseService,
                checkpointRepository,
                null
        );
    }

    @Autowired
    public CsvBatchImportService(
            CsvImportReader csvImportReader,
            CsvRowMapper csvRowMapper,
            CustomerRowValidator customerRowValidator,
            ImportBatchProcessor importBatchProcessor,
            JsonMapper objectMapper,
            ImportJobLeaseService importJobLeaseService,
            ImportCheckpointRepository checkpointRepository,
            ImportJobRepository importJobRepository
    ) {
        this.csvImportReader = csvImportReader;
        this.csvRowMapper = csvRowMapper;
        this.customerRowValidator = customerRowValidator;
        this.importBatchProcessor = importBatchProcessor;
        this.objectMapper = objectMapper;
        this.importJobLeaseService = importJobLeaseService;
        this.checkpointRepository = checkpointRepository;
        this.importJobRepository = importJobRepository;
    }

    public void process(
            InputStream inputStream,
            String mappingSnapshot,
            Long jobId,
            String workerId,
            String leaseToken
    ) throws IOException {

        Map<String, String> mapping =
                objectMapper.readValue(
                        mappingSnapshot,
                        new TypeReference<Map<String, String>>() {}
                );

        // Retrieve the last successfully committed CSV record.
        long lastCommittedRecord =
                checkpointRepository.findByJobId(jobId)
                        .map(ImportCheckpoint::getLastCommittedRecordNumber)
                        .orElse(0L);

        try (CSVParser parser = csvImportReader.open(inputStream)) {

            validateMapping(mapping, parser.getHeaderMap());

            List<ImportBatchRow> batch =
                    new ArrayList<>(BATCH_SIZE);
            Set<String> seenDryRunExternalRefs = new HashSet<>();
            String externalRefColumn = mapping.get("external_ref");

            for (CSVRecord record : parser) {

                long recordNumber = record.getRecordNumber();

                // Skip records already committed by a previous worker, while
                // rebuilding the dry-run external_ref set for cross-batch dedup.
                if (recordNumber <= lastCommittedRecord) {
                    if (externalRefColumn != null && record.isMapped(externalRefColumn)) {
                        String committedRef = record.get(externalRefColumn);
                        if (committedRef != null && !committedRef.isBlank()) {
                            seenDryRunExternalRefs.add(committedRef.trim());
                        }
                    }
                    continue;
                }

                ImportBatchRow mappedRow = csvRowMapper.map(
                        record,
                        recordNumber,
                        mapping
                );

                ImportBatchRow validatedRow =
                        customerRowValidator.validate(mappedRow);

                batch.add(validatedRow);

                if (batch.size() == BATCH_SIZE) {
                    if (isCancellationRequested(jobId)) {
                        batch.clear();
                        return;
                    }

                    processBatchWithLeaseRenewal(
                            jobId,
                            workerId,
                            leaseToken,
                            batch,
                            seenDryRunExternalRefs
                    );

                    batch.clear();

                    if (isCancellationRequested(jobId)) {
                        return;
                    }
                }
            }

            // Process remaining records.
            if (!batch.isEmpty()) {
                if (isCancellationRequested(jobId)) {
                    return;
                }

                processBatchWithLeaseRenewal(
                        jobId,
                        workerId,
                        leaseToken,
                        batch,
                        seenDryRunExternalRefs
                );
            }
        }
    }

    private boolean isCancellationRequested(Long jobId) {
        return importJobRepository != null
                && importJobRepository.isCancellationRequested(jobId);
    }

    private void processBatchWithLeaseRenewal(
            Long jobId,
            String workerId,
            String leaseToken,
            List<ImportBatchRow> batch,
            Set<String> seenDryRunExternalRefs
    ) {

        boolean renewed = importJobLeaseService.renewLease(
                jobId,
                workerId,
                leaseToken
        );

        if (!renewed) {
            throw new IllegalStateException(
                    "Import job lease lost. Worker must stop processing."
            );
        }

        importBatchProcessor.processBatch(
                jobId,
                workerId,
                leaseToken,
                batch,
                seenDryRunExternalRefs
        );
    }

    private void validateMapping(
            Map<String, String> mapping,
            Map<String, Integer> csvHeaders
    ) {

        if (mapping == null || csvHeaders == null || csvHeaders.isEmpty()) {
            throw new IllegalArgumentException(
                    "CSV file must contain a header row"
            );
        }

        for (String field : REQUIRED_FIELDS) {

            String csvColumn = mapping.get(field);

            if (csvColumn == null || csvColumn.isBlank()) {
                throw new IllegalArgumentException(
                        "Missing mapping for field: " + field
                );
            }

            if (!csvHeaders.containsKey(csvColumn)) {
                throw new IllegalArgumentException(
                        "Mapped CSV column does not exist: " + csvColumn
                );
            }
        }
    }
}

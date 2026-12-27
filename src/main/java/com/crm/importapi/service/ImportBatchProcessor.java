
package com.crm.importapi.service;

import com.crm.importapi.dto.ImportBatchRow;
import com.crm.importapi.dto.RowValidationError;
import com.crm.importapi.entity.*;
import com.crm.importapi.enums.ImportRowStatus;
import com.crm.importapi.enums.ImportStatus;
import com.crm.importapi.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Service
public class ImportBatchProcessor {

    private final ImportJobRepository jobRepository;
    private final CustomerRepository customerRepository;
    private final ImportErrorRepository errorRepository;
    private final ImportRowRepository rowRepository;
    private final ImportCheckpointRepository checkpointRepository;

    public ImportBatchProcessor(
            ImportJobRepository jobRepository,
            CustomerRepository customerRepository,
            ImportErrorRepository errorRepository,
            ImportRowRepository rowRepository,
            ImportCheckpointRepository checkpointRepository
    ) {
        this.jobRepository = jobRepository;
        this.customerRepository = customerRepository;
        this.errorRepository = errorRepository;
        this.rowRepository = rowRepository;
        this.checkpointRepository = checkpointRepository;
    }

    @Transactional
    public void processBatch(
            Long jobId,
            String workerId,
            String leaseToken,
            List<ImportBatchRow> rows
    ) {
        if (rows == null || rows.isEmpty()) {
            throw new IllegalArgumentException(
                    "Batch cannot be empty"
            );
        }

        ImportJob job = jobRepository.findByIdForUpdate(jobId)
                .orElseThrow(() ->
                        new IllegalArgumentException(
                                "Import job not found: " + jobId
                        )
                );

        verifyOwnership(job, workerId, leaseToken);

        ImportCheckpoint checkpoint =
                checkpointRepository.findByJobIdForUpdate(jobId)
                        .orElseGet(() -> {
                            ImportCheckpoint newCheckpoint =
                                    new ImportCheckpoint();
                            newCheckpoint.setJob(job);
                            return newCheckpoint;
                        });

        long previousRecord =
                checkpoint.getLastCommittedRecordNumber();

        validateRecordSequence(rows, previousRecord);

        Long tenantId = job.getTenant().getId();

        List<Customer> customers = new ArrayList<>();
        List<ImportError> errors = new ArrayList<>();
        List<ImportRow> importRows = new ArrayList<>();

        Set<String> externalRefsInBatch = new HashSet<>();

        long failedCount = 0;
        long createdCount = 0;

        boolean dryRun = Boolean.TRUE.equals(job.getDryRun());

        for (ImportBatchRow row : rows) {

            List<RowValidationError> rowErrors =
                    new ArrayList<>();

            if (row.errors() != null) {
                rowErrors.addAll(row.errors());
            }

            // Detect duplicate external references within this batch.
            if (row.externalRef() != null) {

                boolean duplicateInCurrentBatch =
                        !externalRefsInBatch.add(row.externalRef());

                boolean duplicateInPreviousBatch =
                        !duplicateInCurrentBatch
                                && rowRepository.existsByJobIdAndExternalRef(
                                jobId,
                                row.externalRef()
                        );

                if (duplicateInCurrentBatch || duplicateInPreviousBatch) {
                    rowErrors.add(new RowValidationError(
                            "external_ref",
                            row.externalRef(),
                            "Duplicate external reference in this import"
                    ));
                }
            }

            // Check whether the external reference already exists
            // in the CRM for this tenant.
            if (row.externalRef() != null
                    && customerRepository
                    .existsByTenantIdAndExternalRef(
                            tenantId,
                            row.externalRef()
                    )) {

                rowErrors.add(new RowValidationError(
                        "external_ref",
                        row.externalRef(),
                        "External reference already exists"
                ));
            }

            ImportRow importRow = new ImportRow();
            importRow.setJob(job);
            importRow.setRecordNumber(row.recordNumber());
            importRow.setExternalRef(row.externalRef());

            if (!rowErrors.isEmpty()) {

                failedCount++;

                importRow.setStatus(ImportRowStatus.FAILED);

                for (RowValidationError rowError : rowErrors) {

                    ImportError error = new ImportError();

                    error.setJob(job);
                    error.setRecordNumber(row.recordNumber());
                    error.setColumnName(rowError.columnName());
                    error.setRejectedValue(rowError.rejectedValue());
                    error.setErrorMessage(
                            limitMessage(rowError.errorMessage())
                    );

                    errors.add(error);
                }

            } else {

                importRow.setStatus(ImportRowStatus.SUCCESS);

                if (!dryRun) {
                    Customer customer = new Customer();

                    customer.setTenant(job.getTenant());
                    customer.setExternalRef(row.externalRef());
                    customer.setFullName(row.fullName());
                    customer.setEmail(row.email());
                    customer.setPhone(row.phone());
                    customer.setCountryCode(row.countryCode());

                    customers.add(customer);
                    createdCount++;
                }
            }

            importRows.add(importRow);
        }

        // Persist all database changes within this transaction.
        if (!dryRun && !customers.isEmpty()) {
            customerRepository.saveAll(customers);
        }

        if (!errors.isEmpty()) {
            errorRepository.saveAll(errors);
        }

        rowRepository.saveAll(importRows);

        // Update cumulative counters.
        job.setTotalRecords(
                safeCount(job.getTotalRecords()) + rows.size()
        );

        job.setProcessedRecords(
                safeCount(job.getProcessedRecords()) + rows.size()
        );

        job.setCreatedRecords(
                safeCount(job.getCreatedRecords()) + createdCount
        );

        job.setFailedRecords(
                safeCount(job.getFailedRecords()) + failedCount
        );

        // Advance checkpoint only after all batch writes are staged.
        checkpoint.setLastCommittedRecordNumber(
                rows.get(rows.size() - 1).recordNumber()
        );

        checkpointRepository.save(checkpoint);

        // JPA dirty checking persists the job at transaction commit.
    }

    private void verifyOwnership(
            ImportJob job,
            String workerId,
            String leaseToken
    ) {
        LocalDateTime now = LocalDateTime.now();

        if (workerId == null
                || leaseToken == null
                || job.getStatus() != ImportStatus.PROCESSING
                || !workerId.equals(job.getWorkerId())
                || !leaseToken.equals(job.getLeaseToken())
                || job.getLeaseUntil() == null
                || !job.getLeaseUntil().isAfter(now)) {

            throw new IllegalStateException(
                    "Worker no longer owns this import job"
            );
        }
    }

    private void validateRecordSequence(
            List<ImportBatchRow> rows,
            long previousRecord
    ) {
        long lastRecord = previousRecord;

        for (ImportBatchRow row : rows) {

            if (row == null
                    || row.recordNumber() == null
                    || row.recordNumber() <= lastRecord) {

                throw new IllegalArgumentException(
                        "Batch records must have valid, increasing record numbers"
                );
            }

            lastRecord = row.recordNumber();
        }
    }

    private long safeCount(Long value) {
        return value == null ? 0L : value;
    }

    private String limitMessage(String message) {
        if (message == null || message.isBlank()) {
            return "Row validation failed";
        }

        return message.length() <= 1000
                ? message
                : message.substring(0, 1000);
    }
}

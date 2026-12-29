package com.crm.importapi.service;

import com.crm.importapi.dto.ImportBatchRow;
import com.crm.importapi.dto.RowValidationError;
import com.crm.importapi.entity.Customer;
import com.crm.importapi.entity.ImportCheckpoint;
import com.crm.importapi.entity.ImportError;
import com.crm.importapi.entity.ImportJob;
import com.crm.importapi.entity.ImportRow;
import com.crm.importapi.enums.ImportRowStatus;
import com.crm.importapi.enums.ImportStatus;
import com.crm.importapi.repository.CustomerRepository;
import com.crm.importapi.repository.ImportCheckpointRepository;
import com.crm.importapi.repository.ImportErrorRepository;
import com.crm.importapi.repository.ImportJobRepository;
import com.crm.importapi.repository.ImportRowRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.sql.Savepoint;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Service
public class ImportBatchProcessor {

    private static final int JDBC_BATCH_SIZE = 500;

    private static final String INSERT_CUSTOMER_SQL = """
            INSERT INTO customer (
                tenant_id, external_ref, full_name, email, phone, country_code, created_at, updated_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
            """;

    private static final String INSERT_ERROR_SQL = """
            INSERT INTO import_error (
                job_id, record_number, column_name, rejected_value, error_message, created_at
            ) VALUES (?, ?, ?, ?, ?, ?)
            """;

    private static final String INSERT_ROW_SQL = """
            INSERT INTO import_row (
                job_id, record_number, external_ref, status, processed_at
            ) VALUES (?, ?, ?, ?, ?)
            """;

    private final ImportJobRepository jobRepository;
    private final CustomerRepository customerRepository;
    private final ImportErrorRepository errorRepository;
    private final ImportRowRepository rowRepository;
    private final ImportCheckpointRepository checkpointRepository;
    private final JdbcTemplate jdbcTemplate;

    public ImportBatchProcessor(
            ImportJobRepository jobRepository,
            CustomerRepository customerRepository,
            ImportErrorRepository errorRepository,
            ImportRowRepository rowRepository,
            ImportCheckpointRepository checkpointRepository,
            JdbcTemplate jdbcTemplate
    ) {
        this.jobRepository = jobRepository;
        this.customerRepository = customerRepository;
        this.errorRepository = errorRepository;
        this.rowRepository = rowRepository;
        this.checkpointRepository = checkpointRepository;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Transactional
    public void processBatch(
            Long jobId,
            String workerId,
            String leaseToken,
            List<ImportBatchRow> rows
    ) {
        processBatch(jobId, workerId, leaseToken, rows, new HashSet<>());
    }

    @Transactional
    public void processBatch(
            Long jobId,
            String workerId,
            String leaseToken,
            List<ImportBatchRow> rows,
            Set<String> seenDryRunExternalRefs
    ) {
        if (rows == null || rows.isEmpty()) {
            throw new IllegalArgumentException("Batch cannot be empty");
        }

        ImportJob job = jobRepository.findByIdForUpdate(jobId)
                .orElseThrow(() ->
                        new IllegalArgumentException("Import job not found: " + jobId)
                );

        verifyOwnership(job, workerId, leaseToken);

        ImportCheckpoint checkpoint =
                checkpointRepository.findByJobIdForUpdate(jobId)
                        .orElseGet(() -> {
                            ImportCheckpoint newCheckpoint = new ImportCheckpoint();
                            newCheckpoint.setJob(job);
                            return newCheckpoint;
                        });

        long previousRecord = checkpoint.getLastCommittedRecordNumber();
        validateRecordSequence(rows, previousRecord);

        Long tenantId = job.getTenant().getId();
        boolean dryRun = Boolean.TRUE.equals(job.getDryRun());

        Set<String> batchLookupRefs = new HashSet<>();
        for (ImportBatchRow row : rows) {
            if (row.externalRef() != null) {
                batchLookupRefs.add(row.externalRef());
            }
        }

        Set<String> existingCustomerRefs = batchLookupRefs.isEmpty()
                ? Set.of()
                : customerRepository.findExistingExternalRefsByTenantIdAndExternalRefIn(
                        tenantId, batchLookupRefs
                );

        Set<String> existingJobRefs = (!dryRun && !batchLookupRefs.isEmpty())
                ? rowRepository.findExistingExternalRefsByJobIdAndExternalRefIn(
                        jobId, batchLookupRefs
                )
                : Set.of();

        List<Customer> customers = new ArrayList<>();
        List<Long> customerRecordNumbers = new ArrayList<>();
        List<ImportRow> customerImportRows = dryRun ? List.of() : new ArrayList<>();
        List<ImportError> errors = new ArrayList<>();
        List<ImportRow> importRows = dryRun ? List.of() : new ArrayList<>(rows.size());

        Set<String> externalRefsInBatch = new HashSet<>();
        long failedCount = 0;
        long createdCount = 0;

        for (ImportBatchRow row : rows) {
            List<RowValidationError> rowErrors = new ArrayList<>();
            if (row.errors() != null) {
                rowErrors.addAll(row.errors());
            }

            if (row.externalRef() != null) {
                boolean duplicateInImport;
                if (dryRun) {
                    duplicateInImport = !seenDryRunExternalRefs.add(row.externalRef());
                } else {
                    boolean duplicateInCurrentBatch =
                            !externalRefsInBatch.add(row.externalRef());
                    boolean duplicateInPreviousBatch =
                            !duplicateInCurrentBatch
                                    && existingJobRefs.contains(row.externalRef());
                    duplicateInImport =
                            duplicateInCurrentBatch || duplicateInPreviousBatch;
                }

                if (duplicateInImport) {
                    rowErrors.add(new RowValidationError(
                            "external_ref",
                            row.externalRef(),
                            "Duplicate external reference in this import"
                    ));
                } else if (existingCustomerRefs.contains(row.externalRef())) {
                    rowErrors.add(new RowValidationError(
                            "external_ref",
                            row.externalRef(),
                            "External reference already exists"
                    ));
                }
            }

            if (!rowErrors.isEmpty()) {
                failedCount++;

                if (!dryRun) {
                    ImportRow importRow = new ImportRow();
                    importRow.setJob(job);
                    importRow.setRecordNumber(row.recordNumber());
                    importRow.setExternalRef(row.externalRef());
                    importRow.setStatus(ImportRowStatus.FAILED);
                    importRows.add(importRow);
                }

                for (RowValidationError rowError : rowErrors) {
                    ImportError error = new ImportError();
                    error.setJob(job);
                    error.setRecordNumber(row.recordNumber());
                    error.setColumnName(rowError.columnName());
                    error.setRejectedValue(rowError.rejectedValue());
                    error.setErrorMessage(limitMessage(rowError.errorMessage()));
                    errors.add(error);
                }
            } else {
                if (!dryRun) {
                    ImportRow importRow = new ImportRow();
                    importRow.setJob(job);
                    importRow.setRecordNumber(row.recordNumber());
                    importRow.setExternalRef(row.externalRef());
                    importRow.setStatus(ImportRowStatus.SUCCESS);
                    importRows.add(importRow);

                    Customer customer = new Customer();
                    customer.setTenant(job.getTenant());
                    customer.setExternalRef(row.externalRef());
                    customer.setFullName(row.fullName());
                    customer.setEmail(row.email());
                    customer.setPhone(row.phone());
                    customer.setCountryCode(row.countryCode());
                    customers.add(customer);
                    customerRecordNumbers.add(row.recordNumber());
                    customerImportRows.add(importRow);
                    createdCount++;
                }
            }
        }

        Timestamp nowTs = Timestamp.valueOf(LocalDateTime.now());

        if (!dryRun && !customers.isEmpty()) {
            long duplicateConflicts = insertCustomersWithDuplicateFallback(
                    job,
                    tenantId,
                    customers,
                    customerRecordNumbers,
                    customerImportRows,
                    errors,
                    nowTs
            );
            createdCount -= duplicateConflicts;
            failedCount += duplicateConflicts;
        }

        if (!errors.isEmpty()) {
            batchInsertErrors(jobId, errors, nowTs);
        }

        if (!dryRun && !importRows.isEmpty()) {
            batchInsertImportRows(jobId, importRows, nowTs);
        }

        job.setProcessedRecords(safeCount(job.getProcessedRecords()) + rows.size());
        job.setCreatedRecords(safeCount(job.getCreatedRecords()) + createdCount);
        job.setFailedRecords(safeCount(job.getFailedRecords()) + failedCount);

        checkpoint.setLastCommittedRecordNumber(
                rows.get(rows.size() - 1).recordNumber()
        );
        checkpointRepository.save(checkpoint);
    }

    private long insertCustomersWithDuplicateFallback(
            ImportJob job,
            Long tenantId,
            List<Customer> customers,
            List<Long> customerRecordNumbers,
            List<ImportRow> customerImportRows,
            List<ImportError> errors,
            Timestamp nowTs
    ) {
        DataSource dataSource = jdbcTemplate.getDataSource();
        if (dataSource == null) {
            throw new IllegalStateException("DataSource is required for savepoint-isolated customer batch insert");
        }

        Connection con = DataSourceUtils.getConnection(dataSource);
        if (con == null) {
            throw new IllegalStateException("Transaction-bound JDBC connection is required for customer batch insert");
        }

        Savepoint batchSavepoint;
        try {
            batchSavepoint = con.setSavepoint("batch_customers");
            if (batchSavepoint == null) {
                throw new IllegalStateException("Failed to create batch savepoint before customer insert");
            }

            try {
                batchInsertCustomers(tenantId, customers, nowTs);
                con.releaseSavepoint(batchSavepoint);
                return 0L;
            } catch (DataIntegrityViolationException ex) {
                if (!isDuplicateCustomerKeyException(ex)) {
                    throw ex;
                }
                con.rollback(batchSavepoint);
                return insertCustomersIndividually(
                        job,
                        tenantId,
                        customers,
                        customerRecordNumbers,
                        customerImportRows,
                        errors,
                        nowTs,
                        con
                );
            }
        } catch (SQLException sqlEx) {
            throw new IllegalStateException("Database savepoint error during customer batch insert", sqlEx);
        } finally {
            DataSourceUtils.releaseConnection(con, dataSource);
        }
    }

    private long insertCustomersIndividually(
            ImportJob job,
            Long tenantId,
            List<Customer> customers,
            List<Long> customerRecordNumbers,
            List<ImportRow> customerImportRows,
            List<ImportError> errors,
            Timestamp nowTs,
            Connection con
    ) throws SQLException {
        long duplicateConflicts = 0L;
        for (int i = 0; i < customers.size(); i++) {
            Customer customer = customers.get(i);
            Savepoint rowSavepoint = con.setSavepoint("customer_row_" + i);
            if (rowSavepoint == null) {
                throw new IllegalStateException("Failed to create row savepoint before individual customer insert");
            }
            try {
                jdbcTemplate.update(con1 -> {
                    PreparedStatement ps = con1.prepareStatement(INSERT_CUSTOMER_SQL);
                    setCustomerStatementValues(ps, tenantId, customer, nowTs);
                    return ps;
                });
                con.releaseSavepoint(rowSavepoint);
            } catch (DataIntegrityViolationException rowEx) {
                if (!isDuplicateCustomerKeyException(rowEx)) {
                    throw rowEx;
                }
                con.rollback(rowSavepoint);
                duplicateConflicts++;
                if (i < customerImportRows.size()) {
                    customerImportRows.get(i).setStatus(ImportRowStatus.FAILED);
                }
                ImportError error = new ImportError();
                error.setJob(job);
                error.setRecordNumber(customerRecordNumbers.get(i));
                error.setColumnName("external_ref");
                error.setRejectedValue(customer.getExternalRef());
                error.setErrorMessage("External reference already exists");
                errors.add(error);
            }
        }
        return duplicateConflicts;
    }

    private boolean isDuplicateCustomerKeyException(DataIntegrityViolationException ex) {
        Throwable current = ex;
        while (current != null) {
            if (current instanceof SQLException sqlEx) {
                String msg = sqlEx.getMessage();
                if (sqlEx.getErrorCode() == 1062
                        && msg != null
                        && msg.contains("uk_customer_tenant_external_ref")) {
                    return true;
                }
            }
            current = current.getCause();
        }
        if (ex instanceof DuplicateKeyException) {
            String msg = ex.getMessage();
            return msg != null && msg.contains("uk_customer_tenant_external_ref");
        }
        return false;
    }

    private void setCustomerStatementValues(
            PreparedStatement ps,
            Long tenantId,
            Customer customer,
            Timestamp nowTs
    ) throws SQLException {
        ps.setLong(1, tenantId);
        ps.setString(2, customer.getExternalRef());
        ps.setString(3, customer.getFullName());
        ps.setString(4, customer.getEmail());
        if (customer.getPhone() != null) {
            ps.setString(5, customer.getPhone());
        } else {
            ps.setNull(5, Types.VARCHAR);
        }
        if (customer.getCountryCode() != null) {
            ps.setString(6, customer.getCountryCode());
        } else {
            ps.setNull(6, Types.CHAR);
        }
        ps.setTimestamp(7, nowTs);
        ps.setTimestamp(8, nowTs);
    }

    private void batchInsertCustomers(
            Long tenantId,
            List<Customer> customers,
            Timestamp nowTs
    ) {
        jdbcTemplate.batchUpdate(
                INSERT_CUSTOMER_SQL,
                customers,
                JDBC_BATCH_SIZE,
                (ps, customer) -> setCustomerStatementValues(ps, tenantId, customer, nowTs)
        );
    }

    private void batchInsertErrors(
            Long jobId,
            List<ImportError> errors,
            Timestamp nowTs
    ) {
        jdbcTemplate.batchUpdate(
                INSERT_ERROR_SQL,
                errors,
                JDBC_BATCH_SIZE,
                (ps, error) -> {
                    ps.setLong(1, jobId);
                    ps.setLong(2, error.getRecordNumber());
                    if (error.getColumnName() != null) {
                        ps.setString(3, error.getColumnName());
                    } else {
                        ps.setNull(3, Types.VARCHAR);
                    }
                    if (error.getRejectedValue() != null) {
                        ps.setString(4, error.getRejectedValue());
                    } else {
                        ps.setNull(4, Types.LONGVARCHAR);
                    }
                    ps.setString(5, error.getErrorMessage());
                    ps.setTimestamp(6, nowTs);
                }
        );
    }

    private void batchInsertImportRows(
            Long jobId,
            List<ImportRow> importRows,
            Timestamp nowTs
    ) {
        jdbcTemplate.batchUpdate(
                INSERT_ROW_SQL,
                importRows,
                JDBC_BATCH_SIZE,
                (ps, importRow) -> {
                    ps.setLong(1, jobId);
                    ps.setLong(2, importRow.getRecordNumber());
                    if (importRow.getExternalRef() != null) {
                        ps.setString(3, importRow.getExternalRef());
                    } else {
                        ps.setNull(3, Types.VARCHAR);
                    }
                    ps.setString(4, importRow.getStatus().name());
                    ps.setTimestamp(5, nowTs);
                }
        );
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

            throw new IllegalStateException("Worker no longer owns this import job");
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
        return message.length() <= 1000 ? message : message.substring(0, 1000);
    }
}

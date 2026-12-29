package com.crm.importapi.service;

import com.crm.importapi.dto.ImportBatchRow;
import com.crm.importapi.dto.RowValidationError;
import com.crm.importapi.entity.Customer;
import com.crm.importapi.entity.ImportCheckpoint;
import com.crm.importapi.entity.ImportError;
import com.crm.importapi.entity.ImportJob;
import com.crm.importapi.entity.ImportRow;
import com.crm.importapi.entity.Tenant;
import com.crm.importapi.enums.ImportStatus;
import com.crm.importapi.repository.CustomerRepository;
import com.crm.importapi.repository.ImportCheckpointRepository;
import com.crm.importapi.repository.ImportErrorRepository;
import com.crm.importapi.repository.ImportJobRepository;
import com.crm.importapi.repository.ImportRowRepository;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ParameterizedPreparedStatementSetter;
import org.springframework.jdbc.core.PreparedStatementCreator;
import org.springframework.test.util.ReflectionTestUtils;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.sql.Savepoint;
import java.sql.Types;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ImportBatchProcessorEdgeCasesTest {

    private ImportJob activeJob() {
        Tenant tenant = new Tenant();
        ReflectionTestUtils.setField(tenant, "id", 5L);
        ImportJob job = new ImportJob();
        ReflectionTestUtils.setField(job, "id", 10L);
        job.setTenant(tenant);
        job.setStatus(ImportStatus.PROCESSING);
        job.setWorkerId("w-1");
        job.setLeaseToken("tok-1");
        job.setLeaseUntil(LocalDateTime.now().plusMinutes(5));
        job.setDryRun(false);
        return job;
    }

    private void stubSavepointConnection(JdbcTemplate jdbcTemplate, Connection con, Savepoint sp) throws SQLException {
        DataSource ds = mock(DataSource.class);
        when(jdbcTemplate.getDataSource()).thenReturn(ds);
        when(ds.getConnection()).thenReturn(con);
        when(con.setSavepoint(anyString())).thenReturn(sp);
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldHandleNullFieldsAndExecuteJdbcBatchSettersForAllThreeTables() throws Exception {
        ImportJobRepository jobRepo = mock(ImportJobRepository.class);
        CustomerRepository customerRepo = mock(CustomerRepository.class);
        ImportErrorRepository errorRepo = mock(ImportErrorRepository.class);
        ImportRowRepository rowRepo = mock(ImportRowRepository.class);
        ImportCheckpointRepository cpRepo = mock(ImportCheckpointRepository.class);
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        stubSavepointConnection(jdbcTemplate, mock(Connection.class), mock(Savepoint.class));

        ImportJob job = activeJob();
        when(jobRepo.findByIdForUpdate(10L)).thenReturn(Optional.of(job));
        when(cpRepo.findByJobId(10L)).thenReturn(Optional.empty());
        when(customerRepo.findExistingExternalRefsByTenantIdAndExternalRefIn(any(), any())).thenReturn(java.util.Set.of());
        when(rowRepo.findExistingExternalRefsByJobIdAndExternalRefIn(any(), any())).thenReturn(java.util.Set.of());

        PreparedStatement ps = mock(PreparedStatement.class);
        doAnswer(inv -> {
            Collection<?> items = inv.getArgument(1);
            ParameterizedPreparedStatementSetter<Object> setter = inv.getArgument(3);
            for (Object item : items) {
                setter.setValues(ps, item);
            }
            return new int[][]{};
        }).when(jdbcTemplate).batchUpdate(anyString(), any(Collection.class), anyInt(), any());

        ImportBatchProcessor processor = new ImportBatchProcessor(
                jobRepo, customerRepo, errorRepo, rowRepo, cpRepo, jdbcTemplate
        );

        // Batch 1: one valid row with null phone & countryCode, one invalid row with null externalRef,
        // blank error message, overlong error message, null column/rejectedValue
        List<ImportBatchRow> rows = List.of(
                new ImportBatchRow(1L, "C1", "Alice", "a@example.com", null, null, null),
                new ImportBatchRow(2L, "C2", "Cara", "c@example.com", "1234567", "US", List.of()),
                new ImportBatchRow(3L, null, "Bob", "bad", "1234567", "US", List.of(
                        new RowValidationError(null, null, null),
                        new RowValidationError("email", "bad", "   "),
                        new RowValidationError("email", "bad", "x".repeat(1100))
                ))
        );

        processor.processBatch(10L, "w-1", "tok-1", rows, new HashSet<>());

        verify(ps).setNull(5, Types.VARCHAR); // customer phone null
        verify(ps).setNull(6, Types.CHAR);    // customer country_code null
        verify(ps).setString(5, "1234567");   // customer phone non-null
        verify(ps).setString(6, "US");        // customer country_code non-null
        verify(ps, org.mockito.Mockito.times(2)).setNull(3, Types.VARCHAR); // error column_name null & import_row external_ref null
        verify(ps).setNull(4, Types.LONGVARCHAR); // error rejected_value null
        assertEquals(3L, job.getProcessedRecords());
        assertEquals(2L, job.getCreatedRecords());
        assertEquals(1L, job.getFailedRecords());
    }

    @Test
    void shouldHandleBatchWithOnlyNullExternalRefsOnLiveImport() {
        ImportJobRepository jobRepo = mock(ImportJobRepository.class);
        CustomerRepository customerRepo = mock(CustomerRepository.class);
        ImportErrorRepository errorRepo = mock(ImportErrorRepository.class);
        ImportRowRepository rowRepo = mock(ImportRowRepository.class);
        ImportCheckpointRepository cpRepo = mock(ImportCheckpointRepository.class);
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);

        ImportJob job = activeJob();
        when(jobRepo.findByIdForUpdate(10L)).thenReturn(Optional.of(job));
        when(cpRepo.findByJobId(10L)).thenReturn(Optional.of(new ImportCheckpoint()));

        ImportBatchProcessor processor = new ImportBatchProcessor(
                jobRepo, customerRepo, errorRepo, rowRepo, cpRepo, jdbcTemplate
        );

        List<ImportBatchRow> rows = List.of(
                new ImportBatchRow(1L, null, "Bob", "b@example.com", "1234567", "US",
                        List.of(new RowValidationError("external_ref", null, "required")))
        );

        processor.processBatch(10L, "w-1", "tok-1", rows, new HashSet<>());
        assertEquals(1L, job.getFailedRecords());
    }

    @Test
    void shouldRejectInvalidOwnershipAndNullRowInSequence() {
        ImportJobRepository jobRepo = mock(ImportJobRepository.class);
        CustomerRepository customerRepo = mock(CustomerRepository.class);
        ImportErrorRepository errorRepo = mock(ImportErrorRepository.class);
        ImportRowRepository rowRepo = mock(ImportRowRepository.class);
        ImportCheckpointRepository cpRepo = mock(ImportCheckpointRepository.class);
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);

        ImportBatchProcessor processor = new ImportBatchProcessor(
                jobRepo, customerRepo, errorRepo, rowRepo, cpRepo, jdbcTemplate
        );

        ImportJob job = activeJob();
        when(jobRepo.findByIdForUpdate(10L)).thenReturn(Optional.of(job));
        List<ImportBatchRow> validRows = List.of(
                new ImportBatchRow(1L, "C1", "A", "a@example.com", null, null, List.of())
        );

        assertThrows(IllegalStateException.class,
                () -> processor.processBatch(10L, null, "tok-1", validRows, new HashSet<>()));
        assertThrows(IllegalStateException.class,
                () -> processor.processBatch(10L, "w-1", null, validRows, new HashSet<>()));

        job.setStatus(ImportStatus.QUEUED);
        assertThrows(IllegalStateException.class,
                () -> processor.processBatch(10L, "w-1", "tok-1", validRows, new HashSet<>()));

        job.setStatus(ImportStatus.PROCESSING);
        job.setWorkerId("other");
        assertThrows(IllegalStateException.class,
                () -> processor.processBatch(10L, "w-1", "tok-1", validRows, new HashSet<>()));

        job.setWorkerId("w-1");
        job.setLeaseToken("other-tok");
        assertThrows(IllegalStateException.class,
                () -> processor.processBatch(10L, "w-1", "tok-1", validRows, new HashSet<>()));

        job.setLeaseToken("tok-1");
        job.setLeaseUntil(null);
        assertThrows(IllegalStateException.class,
                () -> processor.processBatch(10L, "w-1", "tok-1", validRows, new HashSet<>()));

        job.setLeaseUntil(LocalDateTime.now().plusMinutes(5));
        when(cpRepo.findByJobId(10L)).thenReturn(Optional.empty());
        List<ImportBatchRow> nullElem = new ArrayList<>();
        nullElem.add(null);
        assertThrows(IllegalArgumentException.class,
                () -> processor.processBatch(10L, "w-1", "tok-1", nullElem, new HashSet<>()));
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldFallbackToPerRowInsertOnDuplicateKeyAndPreserveValidRows() throws Exception {
        ImportJobRepository jobRepo = mock(ImportJobRepository.class);
        CustomerRepository customerRepo = mock(CustomerRepository.class);
        ImportErrorRepository errorRepo = mock(ImportErrorRepository.class);
        ImportRowRepository rowRepo = mock(ImportRowRepository.class);
        ImportCheckpointRepository cpRepo = mock(ImportCheckpointRepository.class);
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);

        ImportJob job = activeJob();
        when(jobRepo.findByIdForUpdate(10L)).thenReturn(Optional.of(job));
        when(cpRepo.findByJobIdForUpdate(10L)).thenReturn(Optional.empty());
        when(customerRepo.findExistingExternalRefsByTenantIdAndExternalRefIn(any(), any())).thenReturn(java.util.Set.of());
        when(rowRepo.findExistingExternalRefsByJobIdAndExternalRefIn(any(), any())).thenReturn(java.util.Set.of());

        Connection fakeCon = mock(Connection.class);
        Savepoint batchSp = mock(Savepoint.class);
        Savepoint rowSp = mock(Savepoint.class);
        DataSource ds = mock(DataSource.class);
        when(jdbcTemplate.getDataSource()).thenReturn(ds);
        when(ds.getConnection()).thenReturn(fakeCon);
        when(fakeCon.setSavepoint(anyString())).thenReturn(batchSp, rowSp);

        // Simulate concurrent duplicate key on batchUpdate, then row 2 fails with DuplicateKeyException while rows 1 & 3 succeed
        when(jdbcTemplate.batchUpdate(
                org.mockito.ArgumentMatchers.startsWith("INSERT INTO customer"),
                any(Collection.class),
                anyInt(),
                any()
        )).thenThrow(new DuplicateKeyException("Duplicate entry '5-C2' for key 'customer.uk_customer_tenant_external_ref'"));

        PreparedStatement fakePs = mock(PreparedStatement.class);
        when(fakeCon.prepareStatement(anyString())).thenReturn(fakePs);
        when(jdbcTemplate.update(any(PreparedStatementCreator.class)))
                .thenAnswer(inv -> {
                    PreparedStatementCreator psc = inv.getArgument(0);
                    psc.createPreparedStatement(fakeCon);
                    return 1;
                })
                .thenThrow(new DuplicateKeyException("Duplicate entry '5-C2' for key 'customer.uk_customer_tenant_external_ref'"))
                .thenAnswer(inv -> {
                    PreparedStatementCreator psc = inv.getArgument(0);
                    psc.createPreparedStatement(fakeCon);
                    return 1;
                });

        ImportBatchProcessor processor = new ImportBatchProcessor(
                jobRepo, customerRepo, errorRepo, rowRepo, cpRepo, jdbcTemplate
        );

        List<ImportBatchRow> rows = List.of(
                new ImportBatchRow(1L, "C1", "Alice", "a@example.com", "1234567", "US", List.of()),
                new ImportBatchRow(2L, "C2", "Bob", "b@example.com", "1234567", "US", List.of()),
                new ImportBatchRow(3L, "C3", "Cara", "c@example.com", "1234567", "US", List.of())
        );

        processor.processBatch(10L, "w-1", "tok-1", rows, new HashSet<>());

        verify(fakeCon).rollback(batchSp);
        verify(fakeCon).rollback(rowSp);
        assertEquals(3L, job.getProcessedRecords());
        assertEquals(2L, job.getCreatedRecords());
        assertEquals(1L, job.getFailedRecords());
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldFailWhenSavepointMissingOrRollbackFailsAndRejectUnrelatedUniqueConstraint() throws Exception {
        ImportJobRepository jobRepo = mock(ImportJobRepository.class);
        CustomerRepository customerRepo = mock(CustomerRepository.class);
        ImportErrorRepository errorRepo = mock(ImportErrorRepository.class);
        ImportRowRepository rowRepo = mock(ImportRowRepository.class);
        ImportCheckpointRepository cpRepo = mock(ImportCheckpointRepository.class);
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);

        ImportJob job = activeJob();
        when(jobRepo.findByIdForUpdate(10L)).thenReturn(Optional.of(job));
        when(cpRepo.findByJobIdForUpdate(10L)).thenReturn(Optional.empty());
        when(customerRepo.findExistingExternalRefsByTenantIdAndExternalRefIn(any(), any())).thenReturn(java.util.Set.of());
        when(rowRepo.findExistingExternalRefsByJobIdAndExternalRefIn(any(), any())).thenReturn(java.util.Set.of());

        ImportBatchProcessor processor = new ImportBatchProcessor(
                jobRepo, customerRepo, errorRepo, rowRepo, cpRepo, jdbcTemplate
        );
        List<ImportBatchRow> rows = List.of(
                new ImportBatchRow(1L, "C1", "Alice", "a@example.com", "1234567", "US", List.of())
        );

        // 1. Missing DataSource -> IllegalStateException, never runs batchUpdate or fallback
        when(jdbcTemplate.getDataSource()).thenReturn(null);
        assertThrows(IllegalStateException.class,
                () -> processor.processBatch(10L, "w-1", "tok-1", rows, new HashSet<>()));

        // 2. Null savepoint -> IllegalStateException
        Connection con = mock(Connection.class);
        DataSource ds = mock(DataSource.class);
        when(jdbcTemplate.getDataSource()).thenReturn(ds);
        when(ds.getConnection()).thenReturn(con);
        when(con.setSavepoint(anyString())).thenReturn(null);
        assertThrows(IllegalStateException.class,
                () -> processor.processBatch(10L, "w-1", "tok-1", rows, new HashSet<>()));

        // 3. Unrelated DuplicateKeyException (not uk_customer_tenant_external_ref) -> rethrown, no fallback
        Savepoint batchSp = mock(Savepoint.class);
        when(con.setSavepoint(anyString())).thenReturn(batchSp);
        when(jdbcTemplate.batchUpdate(
                org.mockito.ArgumentMatchers.startsWith("INSERT INTO customer"),
                any(Collection.class),
                anyInt(),
                any()
        )).thenThrow(new DuplicateKeyException("Duplicate entry 'x' for key 'customer.uk_other_index'"));
        assertThrows(DuplicateKeyException.class,
                () -> processor.processBatch(10L, "w-1", "tok-1", rows, new HashSet<>()));
        verify(con, org.mockito.Mockito.never()).rollback(batchSp);

        // 4. Generic SQLState 23000 (FK 1452) -> rethrown, no fallback
        when(jdbcTemplate.batchUpdate(
                org.mockito.ArgumentMatchers.startsWith("INSERT INTO customer"),
                any(Collection.class),
                anyInt(),
                any()
        )).thenThrow(new DataIntegrityViolationException(
                "FK violation",
                new SQLIntegrityConstraintViolationException("Cannot add child row", "23000", 1452)
        ));
        assertThrows(DataIntegrityViolationException.class,
                () -> processor.processBatch(10L, "w-1", "tok-1", rows, new HashSet<>()));
        verify(con, org.mockito.Mockito.never()).rollback(batchSp);

        // 5. MySQL 1062 on unrelated constraint -> rethrown, no fallback
        when(jdbcTemplate.batchUpdate(
                org.mockito.ArgumentMatchers.startsWith("INSERT INTO customer"),
                any(Collection.class),
                anyInt(),
                any()
        )).thenThrow(new DuplicateKeyException(
                "Duplicate entry 'x' for key 'customer.uk_customer_tenant_email'",
                new SQLIntegrityConstraintViolationException("Duplicate entry 'x' for key 'customer.uk_customer_tenant_email'", "23000", 1062)
        ));
        assertThrows(DuplicateKeyException.class,
                () -> processor.processBatch(10L, "w-1", "tok-1", rows, new HashSet<>()));
        verify(con, org.mockito.Mockito.never()).rollback(batchSp);

        // 6. Savepoint rollback throws SQLException -> IllegalStateException propagates
        when(jdbcTemplate.batchUpdate(
                org.mockito.ArgumentMatchers.startsWith("INSERT INTO customer"),
                any(Collection.class),
                anyInt(),
                any()
        )).thenThrow(new DuplicateKeyException("Duplicate entry '5-C1' for key 'customer.uk_customer_tenant_external_ref'"));
        org.mockito.Mockito.doThrow(new SQLException("rollback failed")).when(con).rollback(batchSp);
        assertThrows(IllegalStateException.class,
                () -> processor.processBatch(10L, "w-1", "tok-1", rows, new HashSet<>()));
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldRethrowNonDuplicateDataIntegrityViolation() throws Exception {
        ImportJobRepository jobRepo = mock(ImportJobRepository.class);
        CustomerRepository customerRepo = mock(CustomerRepository.class);
        ImportErrorRepository errorRepo = mock(ImportErrorRepository.class);
        ImportRowRepository rowRepo = mock(ImportRowRepository.class);
        ImportCheckpointRepository cpRepo = mock(ImportCheckpointRepository.class);
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        stubSavepointConnection(jdbcTemplate, mock(Connection.class), mock(Savepoint.class));

        ImportJob job = activeJob();
        when(jobRepo.findByIdForUpdate(10L)).thenReturn(Optional.of(job));
        when(cpRepo.findByJobIdForUpdate(10L)).thenReturn(Optional.empty());
        when(customerRepo.findExistingExternalRefsByTenantIdAndExternalRefIn(any(), any())).thenReturn(java.util.Set.of());
        when(rowRepo.findExistingExternalRefsByJobIdAndExternalRefIn(any(), any())).thenReturn(java.util.Set.of());

        DataIntegrityViolationException nonDup = new DataIntegrityViolationException(
                "Column 'full_name' cannot be null",
                new SQLIntegrityConstraintViolationException("Column 'full_name' cannot be null", "23000", 1048)
        );
        when(jdbcTemplate.batchUpdate(
                org.mockito.ArgumentMatchers.startsWith("INSERT INTO customer"),
                any(Collection.class),
                anyInt(),
                any()
        )).thenThrow(nonDup);

        ImportBatchProcessor processor = new ImportBatchProcessor(
                jobRepo, customerRepo, errorRepo, rowRepo, cpRepo, jdbcTemplate
        );

        List<ImportBatchRow> rows = List.of(
                new ImportBatchRow(1L, "C1", "Alice", "a@example.com", "1234567", "US", List.of())
        );

        assertThrows(DataIntegrityViolationException.class,
                () -> processor.processBatch(10L, "w-1", "tok-1", rows, new HashSet<>()));
    }
}

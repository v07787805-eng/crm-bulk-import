package com.crm.importapi.service;

import com.crm.importapi.entity.ImportJob;
import com.crm.importapi.enums.ImportFailureType;
import com.crm.importapi.enums.ImportStatus;
import com.crm.importapi.repository.ImportJobRepository;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import software.amazon.awssdk.core.exception.SdkClientException;

import java.sql.SQLException;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ImportJobFailureServiceSanitizationTest {

    @Test
    void shouldSanitizeDatabaseAwsFilesystemAndSecretFailureMessages() {
        ImportJobRepository repo = mock(ImportJobRepository.class);
        ImportJobFailureService service = new ImportJobFailureService(repo);

        ImportJob job = new ImportJob();
        job.setAttemptCount(1);
        when(repo.findById(1L)).thenReturn(Optional.of(job));

        // 1. SQL / DataAccess exception
        service.handleFailure(
                1L, "w-1", "t-1",
                new DataAccessResourceFailureException("jdbc:mysql://db.internal:3306/crm_import failed",
                        new SQLException("Table 'crm_import.customer' doesn't exist")),
                ImportFailureType.PERMANENT
        );
        verify(repo).markJobFailed(eq(1L), any(), eq(ImportStatus.FAILED), eq("w-1"), eq("t-1"),
                eq("Database error occurred while processing import."), any());

        // 2. AWS SDK exception
        service.handleFailure(
                1L, "w-1", "t-1",
                SdkClientException.create("Unable to execute HTTP request: s3.ap-southeast-2.amazonaws.com"),
                ImportFailureType.RETRYABLE
        );
        verify(repo).failJob(eq(1L), eq("w-1"), eq("t-1"), any(), eq(ImportStatus.QUEUED),
                eq("Cloud storage or messaging error occurred while processing import."), any(), any());

        // 3. File system path leak
        service.handleFailure(
                1L, "w-1", "t-1",
                new IllegalStateException("Cannot read C:\\Users\\admin\\uploads\\customers.csv"),
                ImportFailureType.PERMANENT
        );
        verify(repo).markJobFailed(eq(1L), any(), eq(ImportStatus.FAILED), eq("w-1"), eq("t-1"),
                eq("File processing error occurred while reading import data."), any());

        // 4. Secret / token leak
        service.handleFailure(
                1L, "w-1", "t-1",
                new RuntimeException("Auth failed with Bearer eyJhbGciOiJIUzI1NiJ9"),
                ImportFailureType.PERMANENT
        );
        verify(repo).markJobFailed(eq(1L), any(), eq(ImportStatus.FAILED), eq("w-1"), eq("t-1"),
                eq("Import processing failed due to an internal configuration or security error."), any());
    }
}


package com.crm.importapi.service;

import com.crm.importapi.entity.ImportJob;
import com.crm.importapi.enums.ImportFailureType;
import com.crm.importapi.enums.ImportStatus;
import com.crm.importapi.repository.ImportJobRepository;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import software.amazon.awssdk.core.exception.SdkException;

import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.regex.Pattern;

@Service
public class ImportJobFailureService {

    private static final Logger log =
            LoggerFactory.getLogger(ImportJobFailureService.class);

    private static final int MAX_ATTEMPTS = 5;
    private static final long INITIAL_RETRY_DELAY_SECONDS = 30;
    private static final long MAX_RETRY_DELAY_SECONDS = 900;

    private static final Pattern SECRET_PATTERN = Pattern.compile(
            "(?i)(password|secret|token|bearer\\s+|authorization|akia[0-9a-z]{16}|aws_secret|jwt)"
    );
    private static final Pattern PATH_PATTERN = Pattern.compile(
            "([A-Za-z]:\\\\|/(?:app|var|tmp|home|Users|etc)/)"
    );
    private static final Pattern SQL_PATTERN = Pattern.compile(
            "(?i)(jdbc:|preparedstatement|hikari|sqlstate|communicationsexception|duplicate entry|cannot acquire lock|unknown column|table ')"
    );
    private static final Pattern AWS_PATTERN = Pattern.compile(
            "(?i)(amazonaws\\.com|s3client|sqsclient|signaturedoesnotmatch|accessdenied|awsaccesskeyid)"
    );

    private final ImportJobRepository importJobRepository;

    public ImportJobFailureService(
            ImportJobRepository importJobRepository
    ) {
        this.importJobRepository = importJobRepository;
    }

    @Transactional
    public void handleFailure(
            Long jobId,
            String workerId,
            String leaseToken,
            Exception exception,
            ImportFailureType failureType
    ) {
        LocalDateTime now = LocalDateTime.now();

        log.error(
                "Handling failure for import job {} (type={}, exception={})",
                jobId,
                failureType,
                exception.getClass().getSimpleName(),
                exception
        );

        String failureReason = sanitizeFailureReason(exception);

        ImportJob job = importJobRepository.findById(jobId)
                .orElseThrow(() ->
                        new IllegalStateException(
                                "Import job not found: " + jobId
                        )
                );

        if (job.getStatus() == ImportStatus.CANCELLED
                || Boolean.TRUE.equals(job.getCancelRequested())) {
            importJobRepository.cancelProcessingJob(
                    jobId,
                    workerId,
                    leaseToken,
                    ImportStatus.PROCESSING,
                    ImportStatus.CANCELLED,
                    now
            );
            return;
        }

        boolean attemptsExhausted =
                job.getAttemptCount() >= MAX_ATTEMPTS;

        if (failureType == ImportFailureType.PERMANENT
                || attemptsExhausted) {

            int updated = importJobRepository.markJobFailed(
                    jobId,
                    ImportStatus.PROCESSING,
                    ImportStatus.FAILED,
                    workerId,
                    leaseToken,
                    failureReason,
                    now
            );

            if (updated == 0) {
                // The worker no longer owns a valid lease.
                return;
            }

            return;
        }

        long retryDelay = INITIAL_RETRY_DELAY_SECONDS
                * (1L << Math.min(job.getAttemptCount() - 1, 5));

        retryDelay = Math.min(
                retryDelay,
                MAX_RETRY_DELAY_SECONDS
        );

        LocalDateTime nextAttemptAt =
                now.plusSeconds(retryDelay);

        int updated = importJobRepository.failJob(
                jobId,
                workerId,
                leaseToken,
                ImportStatus.PROCESSING,
                ImportStatus.QUEUED,
                failureReason,
                nextAttemptAt,
                now
        );

        if (updated == 0) {
            // The worker no longer owns a valid lease.
            return;
        }
    }

    static String sanitizeFailureReason(Throwable exception) {
        if (containsCause(exception, SQLException.class)
                || containsCause(exception, DataAccessException.class)) {
            return "Database error occurred while processing import.";
        }
        if (containsCause(exception, SdkException.class)) {
            return "Cloud storage or messaging error occurred while processing import.";
        }

        String rawMessage = exception.getMessage();
        if (rawMessage == null || rawMessage.isBlank()) {
            return exception.getClass().getSimpleName();
        }

        if (SECRET_PATTERN.matcher(rawMessage).find()) {
            return "Import processing failed due to an internal configuration or security error.";
        }
        if (SQL_PATTERN.matcher(rawMessage).find()) {
            return "Database error occurred while processing import.";
        }
        if (AWS_PATTERN.matcher(rawMessage).find()) {
            return "Cloud storage or messaging error occurred while processing import.";
        }
        if (PATH_PATTERN.matcher(rawMessage).find()) {
            return "File processing error occurred while reading import data.";
        }

        String trimmed = rawMessage.trim();
        return trimmed.length() > 1000 ? trimmed.substring(0, 1000) : trimmed;
    }

    private static boolean containsCause(Throwable throwable, Class<? extends Throwable> type) {
        Throwable current = throwable;
        while (current != null) {
            if (type.isInstance(current)) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }
}

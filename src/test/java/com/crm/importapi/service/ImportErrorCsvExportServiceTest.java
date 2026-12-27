
package com.crm.importapi.service;

import com.crm.importapi.entity.ImportError;
import com.crm.importapi.repository.ImportErrorRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ImportErrorCsvExportServiceTest {

    @Mock
    private ImportErrorRepository importErrorRepository;

    @InjectMocks
    private ImportErrorCsvExportService exportService;

    @Test
    void shouldExportValidationErrorsAsCsv() throws IOException {

        ImportError emailError = createError(
                4L,
                "email",
                "invalid-email-format",
                "Invalid email address"
        );

        ImportError phoneError = createError(
                5L,
                "phone",
                "12345",
                "Phone must contain 7 to 15 digits"
        );

        when(importErrorRepository.findAllByJobId(
                eq(8L),
                any(Pageable.class)
        )).thenAnswer(invocation -> {
            Pageable pageable = invocation.getArgument(1);

            return new PageImpl<>(
                    List.of(emailError, phoneError),
                    pageable,
                    2
            );
        });

        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();

        exportService.writeErrors(8L, outputStream);

        String csv = outputStream.toString(StandardCharsets.UTF_8);

        assertTrue(csv.startsWith(
                "record_number,column_name,rejected_value,error_message,created_at"
        ));

        assertTrue(csv.contains(
                "4,email,invalid-email-format,Invalid email address"
        ));

        assertTrue(csv.contains(
                "5,phone,12345,Phone must contain 7 to 15 digits"
        ));

        verify(importErrorRepository, times(1))
                .findAllByJobId(eq(8L), any(Pageable.class));
    }

    @Test
    void shouldExportOnlyHeadersWhenNoErrorsExist() throws IOException {

        when(importErrorRepository.findAllByJobId(
                eq(8L),
                any(Pageable.class)
        )).thenAnswer(invocation -> {
            Pageable pageable = invocation.getArgument(1);
            return new PageImpl<>(List.of(), pageable, 0);
        });

        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();

        exportService.writeErrors(8L, outputStream);

        String csv = outputStream.toString(StandardCharsets.UTF_8);

        assertTrue(csv.startsWith(
                "record_number,column_name,rejected_value,error_message,created_at"
        ));

        assertEquals(1, csv.lines().count());

        verify(importErrorRepository, times(1))
                .findAllByJobId(eq(8L), any(Pageable.class));
    }

    @Test
    void shouldExportErrorsAcrossMultiplePages() throws IOException {

        List<ImportError> firstBatch = new ArrayList<>();

        for (long i = 1; i <= 500; i++) {
            firstBatch.add(createError(
                    i,
                    "email",
                    "invalid-" + i,
                    "Invalid email"
            ));
        }

        List<ImportError> secondBatch = List.of(
                createError(
                        501L,
                        "phone",
                        "123",
                        "Invalid phone"
                )
        );

        when(importErrorRepository.findAllByJobId(
                eq(8L),
                any(Pageable.class)
        )).thenAnswer(invocation -> {

            Pageable pageable = invocation.getArgument(1);

            if (pageable.getPageNumber() == 0) {
                return new PageImpl<>(
                        firstBatch,
                        pageable,
                        501
                );
            }

            return new PageImpl<>(
                    secondBatch,
                    pageable,
                    501
            );
        });

        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();

        exportService.writeErrors(8L, outputStream);

        String csv = outputStream.toString(StandardCharsets.UTF_8);

        assertTrue(csv.contains("1,email,invalid-1,Invalid email"));
        assertTrue(csv.contains("500,email,invalid-500,Invalid email"));
        assertTrue(csv.contains("501,phone,123,Invalid phone"));

        assertEquals(502, csv.lines().count());

        verify(importErrorRepository, times(2))
                .findAllByJobId(eq(8L), any(Pageable.class));
    }

    private ImportError createError(
            Long recordNumber,
            String columnName,
            String rejectedValue,
            String errorMessage
    ) {

        ImportError error = new ImportError();

        error.setRecordNumber(recordNumber);
        error.setColumnName(columnName);
        error.setRejectedValue(rejectedValue);
        error.setErrorMessage(errorMessage);

        return error;
    }
}

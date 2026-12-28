package com.crm.importapi.validation;

import com.crm.importapi.exception.InvalidImportFileException;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CsvUploadValidatorTest {

    private final CsvUploadValidator validator = new CsvUploadValidator();

    @Test
    void shouldRejectNullFile() {
        InvalidImportFileException ex = assertThrows(
                InvalidImportFileException.class,
                () -> validator.validate(null)
        );
        assertEquals("Please upload a non-empty CSV file.", ex.getMessage());
    }

    @Test
    void shouldRejectEmptyFile() {
        MockMultipartFile file = new MockMultipartFile(
                "file", "empty.csv", "text/csv", new byte[0]
        );
        InvalidImportFileException ex = assertThrows(
                InvalidImportFileException.class,
                () -> validator.validate(file)
        );
        assertEquals("Please upload a non-empty CSV file.", ex.getMessage());
    }

    @Test
    void shouldRejectOversizedFile() {
        MultipartFile file = mock(MultipartFile.class);
        when(file.isEmpty()).thenReturn(false);
        when(file.getSize()).thenReturn(50L * 1024 * 1024 + 1);

        InvalidImportFileException ex = assertThrows(
                InvalidImportFileException.class,
                () -> validator.validate(file)
        );
        assertEquals("File size must not exceed 50 MB.", ex.getMessage());
    }

    @Test
    void shouldRejectNullFileName() {
        MultipartFile file = mock(MultipartFile.class);
        when(file.isEmpty()).thenReturn(false);
        when(file.getSize()).thenReturn(100L);
        when(file.getOriginalFilename()).thenReturn(null);

        InvalidImportFileException ex = assertThrows(
                InvalidImportFileException.class,
                () -> validator.validate(file)
        );
        assertEquals("File name is required.", ex.getMessage());
    }

    @Test
    void shouldRejectBlankFileName() {
        MultipartFile file = mock(MultipartFile.class);
        when(file.isEmpty()).thenReturn(false);
        when(file.getSize()).thenReturn(100L);
        when(file.getOriginalFilename()).thenReturn("   ");

        InvalidImportFileException ex = assertThrows(
                InvalidImportFileException.class,
                () -> validator.validate(file)
        );
        assertEquals("File name is required.", ex.getMessage());
    }

    @Test
    void shouldRejectNonCsvExtension() {
        MockMultipartFile file = new MockMultipartFile(
                "file", "customers.xlsx", "application/octet-stream",
                "a,b\n1,2\n".getBytes(StandardCharsets.UTF_8)
        );

        InvalidImportFileException ex = assertThrows(
                InvalidImportFileException.class,
                () -> validator.validate(file)
        );
        assertEquals("Only CSV files are supported.", ex.getMessage());
    }

    @Test
    void shouldAcceptValidCsvFile() {
        MockMultipartFile file = new MockMultipartFile(
                "file", "CUSTOMERS.CSV", "text/csv",
                "a,b\n1,2\n".getBytes(StandardCharsets.UTF_8)
        );

        assertDoesNotThrow(() -> validator.validate(file));
    }
}

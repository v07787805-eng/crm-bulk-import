package com.crm.importapi.validation;

import com.crm.importapi.exception.InvalidImportFileException;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import java.util.Locale;

@Component
public class CsvUploadValidator {

    private static final long MAX_FILE_SIZE = 50L * 1024 * 1024;

    public void validate(MultipartFile file) {

        if (file == null || file.isEmpty()) {
            throw new InvalidImportFileException(
                    "Please upload a non-empty CSV file."
            );
        }

        if (file.getSize() > MAX_FILE_SIZE) {
            throw new InvalidImportFileException(
                    "File size must not exceed 50 MB."
            );
        }

        String fileName = file.getOriginalFilename();

        if (fileName == null || fileName.isBlank()) {
            throw new InvalidImportFileException(
                    "File name is required."
            );
        }

        if (!fileName.toLowerCase(Locale.ROOT).endsWith(".csv")) {
            throw new InvalidImportFileException(
                    "Only CSV files are supported."
            );
        }
    }
}

package com.crm.importapi.csv;

import com.crm.importapi.storage.FileStorageService;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.springframework.stereotype.Service;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;

@Service
public class CsvReaderService {

    private final FileStorageService fileStorageService;

    public CsvReaderService(FileStorageService fileStorageService) {
        this.fileStorageService = fileStorageService;
    }

    public void read(
            String storageKey,
            CsvRowHandler rowHandler
    ) {
        try (
                var inputStream = fileStorageService.download(storageKey);
                var reader = new BufferedReader(
                        new InputStreamReader(
                                inputStream,
                                StandardCharsets.UTF_8
                        )
                );
                CSVParser parser = CSVFormat.DEFAULT.builder()
                        .setHeader()
                        .setSkipHeaderRecord(true)
                        .setIgnoreEmptyLines(true)
                        .get()
                        .parse(reader)
        ) {
            List<String> headers = parser.getHeaderNames();

            if (headers.isEmpty()) {
                throw new IllegalArgumentException(
                        "CSV file must contain a header row"
                );
            }

            for (CSVRecord record : parser) {
                rowHandler.handle(record.getRecordNumber(), headers, record);
            }

        } catch (IOException exception) {
            throw new IllegalStateException(
                    "Unable to read CSV file",
                    exception
            );
        }
    }
}

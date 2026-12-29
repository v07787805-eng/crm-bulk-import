
package com.crm.importapi.service;

import com.crm.importapi.entity.ImportError;
import com.crm.importapi.repository.ImportErrorRepository;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;

@Service
public class ImportErrorCsvExportService {

    private static final int BATCH_SIZE = 500;

    private final ImportErrorRepository importErrorRepository;

    public ImportErrorCsvExportService(
            ImportErrorRepository importErrorRepository
    ) {
        this.importErrorRepository = importErrorRepository;
    }

    @Transactional(readOnly = true)
    public void writeErrors(Long jobId, OutputStream outputStream)
            throws IOException {

        CSVFormat csvFormat = CSVFormat.DEFAULT.builder()
                .setHeader(
                        "record_number",
                        "column_name",
                        "rejected_value",
                        "error_message",
                        "created_at"
                )
                .get();

        Writer writer = new OutputStreamWriter(
                outputStream,
                StandardCharsets.UTF_8
        );

        try (CSVPrinter csvPrinter = new CSVPrinter(writer, csvFormat)) {

            int pageNumber = 0;

            while (true) {

                Pageable pageable = PageRequest.of(
                        pageNumber,
                        BATCH_SIZE,
                        Sort.by(Sort.Direction.ASC, "recordNumber")
                                .and(Sort.by(Sort.Direction.ASC, "id"))
                );

                Page<ImportError> errorPage =
                        importErrorRepository.findAllByJobId(jobId, pageable);

                for (ImportError error : errorPage.getContent()) {

                    csvPrinter.printRecord(
                            error.getRecordNumber(),
                            sanitizeCsvCell(error.getColumnName()),
                            sanitizeCsvCell(error.getRejectedValue()),
                            sanitizeCsvCell(error.getErrorMessage()),
                            error.getCreatedAt()
                    );
                }

                csvPrinter.flush();

                if (!errorPage.hasNext()) {
                    break;
                }

                pageNumber++;
            }
        }
    }

    static String sanitizeCsvCell(String value) {
        if (value == null || value.isEmpty()) {
            return value;
        }

        char first = value.charAt(0);
        if (isFormulaTrigger(first)) {
            return "'" + value;
        }

        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (!Character.isWhitespace(ch) && ch != '\t' && ch != '\r' && ch != '\n') {
                if (isFormulaTrigger(ch)) {
                    return "'" + value;
                }
                break;
            }
        }

        return value;
    }

    private static boolean isFormulaTrigger(char ch) {
        return ch == '=' || ch == '+' || ch == '-' || ch == '@' || ch == '\t' || ch == '\r';
    }
}

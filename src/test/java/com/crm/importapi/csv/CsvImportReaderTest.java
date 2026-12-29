package com.crm.importapi.csv;

import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CsvImportReaderTest {

    private final CsvImportReader reader = new CsvImportReader();

    @Test
    void shouldStripUtf8BomFromFirstHeader() throws Exception {
        byte[] bom = new byte[]{(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};
        byte[] body = "Customer ID,Name,Email\nC1,Alice,alice@example.com\n".getBytes(StandardCharsets.UTF_8);
        byte[] content = new byte[bom.length + body.length];
        System.arraycopy(bom, 0, content, 0, bom.length);
        System.arraycopy(body, 0, content, bom.length, body.length);

        try (CSVParser parser = reader.open(new ByteArrayInputStream(content))) {
            assertEquals(List.of("Customer ID", "Name", "Email"), parser.getHeaderNames());
            List<CSVRecord> records = parser.getRecords();
            assertEquals(1, records.size());
            assertEquals("C1", records.get(0).get("Customer ID"));
        }
    }

    @Test
    void shouldHandleEmptyStreamGracefully() throws Exception {
        try (CSVParser parser = reader.open(new ByteArrayInputStream(new byte[0]))) {
            assertTrue(parser.getHeaderNames().isEmpty());
        }
    }

    @Test
    void shouldRejectDuplicateCsvHeaders() {
        String csv = "Customer ID,Name,Email,Email\nC1,Alice,a@example.com,b@example.com\n";

        assertThrows(IllegalArgumentException.class,
                () -> reader.open(new ByteArrayInputStream(csv.getBytes(StandardCharsets.UTF_8))));
    }
}


package com.crm.importapi.storage;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;

import static org.junit.jupiter.api.Assertions.*;

class LocalFileStorageServiceTest {

    @TempDir
    Path temporaryDirectory;

    private LocalFileStorageService storageService;

    @BeforeEach
    void setUp() {
        storageService = new LocalFileStorageService(
                temporaryDirectory.toString()
        );
    }

    @Test
    void shouldUploadFileSuccessfully() throws Exception {
        byte[] content = "customer_id,name\n1,John".getBytes(
                StandardCharsets.UTF_8
        );

        StoredFile storedFile = storageService.upload(
                new ByteArrayInputStream(content),
                "customers.csv",
                "text/csv",
                content.length
        );

        assertNotNull(storedFile.storageKey());
        assertTrue(storedFile.storageKey().endsWith(".csv"));
        assertEquals("customers.csv", storedFile.originalFileName());
        assertEquals(content.length, storedFile.fileSizeBytes());
        assertTrue(Files.exists(
                temporaryDirectory.resolve(storedFile.storageKey())
        ));
    }

    @Test
    void shouldGenerateUniqueStorageKeys() {
        StoredFile first = storageService.upload(
                new ByteArrayInputStream("first".getBytes(StandardCharsets.UTF_8)),
                "first.csv",
                "text/csv",
                5
        );

        StoredFile second = storageService.upload(
                new ByteArrayInputStream("second".getBytes(StandardCharsets.UTF_8)),
                "second.csv",
                "text/csv",
                6
        );

        assertNotEquals(first.storageKey(), second.storageKey());
    }

    @Test
    void shouldCalculateCorrectSha256Checksum() throws Exception {
        byte[] content = "customer-data".getBytes(StandardCharsets.UTF_8);

        StoredFile storedFile = storageService.upload(
                new ByteArrayInputStream(content),
                "customers.csv",
                "text/csv",
                content.length
        );

        String expectedChecksum = HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(content)
        );

        assertEquals(expectedChecksum, storedFile.sha256());
    }

    @Test
    void shouldDownloadUploadedFile() throws Exception {
        byte[] content = "id,name\n1,John".getBytes(StandardCharsets.UTF_8);

        StoredFile storedFile = storageService.upload(
                new ByteArrayInputStream(content),
                "customers.csv",
                "text/csv",
                content.length
        );

        try (InputStream downloaded = storageService.download(
                storedFile.storageKey()
        )) {
            assertArrayEquals(content, downloaded.readAllBytes());
        }
    }

    @Test
    void shouldThrowExceptionWhenDownloadingMissingFile() {
        assertThrows(
                IllegalStateException.class,
                () -> storageService.download("missing.csv")
        );
    }

    @Test
    void shouldDeleteUploadedFile() throws Exception {
        StoredFile storedFile = storageService.upload(
                new ByteArrayInputStream("data".getBytes(StandardCharsets.UTF_8)),
                "customers.csv",
                "text/csv",
                4
        );

        Path storedPath = temporaryDirectory.resolve(
                storedFile.storageKey()
        );

        assertTrue(Files.exists(storedPath));

        storageService.delete(storedFile.storageKey());

        assertFalse(Files.exists(storedPath));
    }

    @Test
    void shouldAllowDeletingMissingFile() {
        assertDoesNotThrow(
                () -> storageService.delete("missing.csv")
        );
    }

    @Test
    void shouldRejectPathTraversalDuringDownload() {
        assertThrows(
                IllegalArgumentException.class,
                () -> storageService.download("../outside.csv")
        );
    }

    @Test
    void shouldRejectPathTraversalDuringDelete() {
        assertThrows(
                IllegalArgumentException.class,
                () -> storageService.delete("../outside.csv")
        );
    }

    @Test
    void shouldCleanUpPartiallyUploadedFileWhenUploadFails() throws Exception {
        InputStream failingStream = new InputStream() {

            private int count;

            @Override
            public int read() throws IOException {
                if (count++ > 5) {
                    throw new IOException("Simulated upload failure");
                }

                return 'A';
            }
        };

        assertThrows(
                IllegalStateException.class,
                () -> storageService.upload(
                        failingStream,
                        "failure.csv",
                        "text/csv",
                        100
                )
        );

        try (var files = Files.list(temporaryDirectory)) {
            assertEquals(0, files.count());
        }
    }
}

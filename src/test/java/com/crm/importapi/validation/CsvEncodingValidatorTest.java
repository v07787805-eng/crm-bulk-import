package com.crm.importapi.validation;

import org.junit.jupiter.api.Test;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CsvEncodingValidatorTest {

    private final CsvEncodingValidator validator =
            new CsvEncodingValidator();

    private MultipartFile fileWithBytes(byte[] bytes) throws IOException {
        MultipartFile file = mock(MultipartFile.class);
        when(file.getInputStream())
                .thenReturn(new ByteArrayInputStream(bytes));
        return file;
    }

    @Test
    void shouldAcceptValidUtf8WithoutBom() throws Exception {
        byte[] content = "name,email\nJohn,john@example.com"
                .getBytes(StandardCharsets.UTF_8);

        assertDoesNotThrow(() ->
                validator.validateUtf8(fileWithBytes(content))
        );
    }

    @Test
    void shouldAcceptValidUtf8WithBom() throws Exception {
        byte[] content = new byte[] {
                (byte) 0xEF, (byte) 0xBB, (byte) 0xBF,
                'n', 'a', 'm', 'e'
        };

        assertDoesNotThrow(() ->
                validator.validateUtf8(fileWithBytes(content))
        );
    }

    @Test
    void shouldAcceptEmptyFile() throws Exception {
        assertDoesNotThrow(() ->
                validator.validateUtf8(fileWithBytes(new byte[0]))
        );
    }

    @Test
    void shouldAcceptFileShorterThanBomLength() throws Exception {
        byte[] content = "A".getBytes(StandardCharsets.UTF_8);

        assertDoesNotThrow(() ->
                validator.validateUtf8(fileWithBytes(content))
        );
    }

    @Test
    void shouldAcceptValidMultibyteUtf8() throws Exception {
        byte[] content = "Name,City\nJos\u00e9,M\u00fcnchen\n??,??"
                .getBytes(StandardCharsets.UTF_8);

        assertDoesNotThrow(() ->
                validator.validateUtf8(fileWithBytes(content))
        );
    }

    @Test
    void shouldRejectInvalidUtf8Bytes() throws Exception {
        byte[] content = {
                'n', 'a', 'm', 'e', ',',
                (byte) 0xC3, (byte) 0x28
        };

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> validator.validateUtf8(fileWithBytes(content))
        );

        assertEquals(
                "File must use valid UTF-8 encoding",
                exception.getMessage()
        );
    }

    @Test
    void shouldRejectTruncatedUtf8Sequence() throws Exception {
        byte[] content = {
                'n', 'a', 'm', 'e', ',',
                (byte) 0xE2, (byte) 0x82
        };

        assertThrows(
                IllegalArgumentException.class,
                () -> validator.validateUtf8(fileWithBytes(content))
        );
    }

    @Test
    void shouldRejectInvalidContinuationByte() throws Exception {
        byte[] content = {
                'A',
                (byte) 0xE2,
                (byte) 0x28,
                (byte) 0xA1
        };

        assertThrows(
                IllegalArgumentException.class,
                () -> validator.validateUtf8(fileWithBytes(content))
        );
    }

    @Test
    void shouldAcceptLargeValidUtf8File() throws Exception {
        String content = "A".repeat(100_000);

        assertDoesNotThrow(() ->
                validator.validateUtf8(
                        fileWithBytes(content.getBytes(StandardCharsets.UTF_8))
                )
        );
    }

    @Test
    void shouldThrowIllegalStateWhenFileCannotBeOpened() throws Exception {
        MultipartFile file = mock(MultipartFile.class);

        when(file.getInputStream())
                .thenThrow(new IOException("Unable to open file"));

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> validator.validateUtf8(file)
        );

        assertEquals(
                "Unable to read uploaded file",
                exception.getMessage()
        );

        assertInstanceOf(IOException.class, exception.getCause());
    }
}

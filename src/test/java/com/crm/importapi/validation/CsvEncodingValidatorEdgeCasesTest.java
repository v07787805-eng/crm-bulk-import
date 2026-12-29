package com.crm.importapi.validation;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CsvEncodingValidatorEdgeCasesTest {

    private final CsvEncodingValidator validator = new CsvEncodingValidator();

    @Test
    void shouldAcceptFileShorterThanThreeBytes() {
        MockMultipartFile file = new MockMultipartFile(
                "file", "tiny.csv", "text/csv", new byte[]{'a'}
        );
        assertDoesNotThrow(() -> validator.validateUtf8(file));
    }

    @Test
    void shouldRejectInvalidUtf8PrefixMatchingBomBytes() {
        // Starts with 0xEF 0xBB but 3rd byte is not 0xBF (invalid UTF-8 sequence)
        MockMultipartFile file = new MockMultipartFile(
                "file", "bad-bom.csv", "text/csv",
                new byte[]{(byte) 0xEF, (byte) 0xBB, 0x41}
        );

        IllegalArgumentException ex = assertThrows(
                IllegalArgumentException.class,
                () -> validator.validateUtf8(file)
        );
        assertEquals("File must use valid UTF-8 encoding", ex.getMessage());
    }

    @Test
    void shouldRejectInvalidSecondByteAfterEf() {
        MockMultipartFile file = new MockMultipartFile(
                "file", "bad-ef.csv", "text/csv",
                new byte[]{(byte) 0xEF, 0x41, 0x42}
        );

        IllegalArgumentException ex = assertThrows(
                IllegalArgumentException.class,
                () -> validator.validateUtf8(file)
        );
        assertEquals("File must use valid UTF-8 encoding", ex.getMessage());
    }

    @Test
    void shouldAcceptMultiByteUtf8SplitAcross8192ByteChunks() {
        // 8191 ASCII bytes + 3-byte UTF-8 char (€ = E2 82 AC) + 8192 more ASCII bytes
        // First read(8192) gets 8191 'a' + 0xE2 (1 leftover byte in byteBuffer);
        // Second read(8192) gets remaining bytes without overflowing byteBuffer.
        byte[] prefix = "a".repeat(8191).getBytes(StandardCharsets.UTF_8);
        byte[] euro = "\u20AC".getBytes(StandardCharsets.UTF_8);
        assertEquals(3, euro.length);
        byte[] suffix = "b".repeat(8192).getBytes(StandardCharsets.UTF_8);
        byte[] content = new byte[prefix.length + euro.length + suffix.length];
        System.arraycopy(prefix, 0, content, 0, prefix.length);
        System.arraycopy(euro, 0, content, prefix.length, euro.length);
        System.arraycopy(suffix, 0, content, prefix.length + euro.length, suffix.length);

        MockMultipartFile file = new MockMultipartFile(
                "file", "split-multibyte.csv", "text/csv", content
        );

        assertDoesNotThrow(() -> validator.validateUtf8(file));
    }

    @Test
    void shouldRejectInvalidUtf8SplitAcross8192ByteChunks() {
        byte[] prefix = "a".repeat(8191).getBytes(StandardCharsets.UTF_8);
        byte[] badLeadAndAscii = new byte[]{(byte) 0xE2, 0x41}; // incomplete UTF-8 lead followed by ASCII
        byte[] suffix = "b".repeat(8192).getBytes(StandardCharsets.UTF_8);
        byte[] content = new byte[prefix.length + badLeadAndAscii.length + suffix.length];
        System.arraycopy(prefix, 0, content, 0, prefix.length);
        System.arraycopy(badLeadAndAscii, 0, content, prefix.length, badLeadAndAscii.length);
        System.arraycopy(suffix, 0, content, prefix.length + badLeadAndAscii.length, suffix.length);

        MockMultipartFile file = new MockMultipartFile(
                "file", "split-bad-multibyte.csv", "text/csv", content
        );

        IllegalArgumentException ex = assertThrows(
                IllegalArgumentException.class,
                () -> validator.validateUtf8(file)
        );
        assertEquals("File must use valid UTF-8 encoding", ex.getMessage());
    }
}

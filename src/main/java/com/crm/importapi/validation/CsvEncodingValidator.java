package com.crm.importapi.validation;

import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.io.PushbackInputStream;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CoderResult;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

@Component
public class CsvEncodingValidator {

    public void validateUtf8(MultipartFile file) {

        try (PushbackInputStream inputStream =
                     new PushbackInputStream(file.getInputStream(), 3)) {

            byte[] prefix = inputStream.readNBytes(3);

            boolean hasBom =
                    prefix.length == 3 &&
                            (prefix[0] & 0xFF) == 0xEF &&
                            (prefix[1] & 0xFF) == 0xBB &&
                            (prefix[2] & 0xFF) == 0xBF;

            if (!hasBom) {
                inputStream.unread(prefix);
            }

            var decoder = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT);

            byte[] bytes = new byte[8192];
            ByteBuffer byteBuffer = ByteBuffer.allocate(8192);
            CharBuffer charBuffer = CharBuffer.allocate(8192);

            int bytesRead;

            while ((bytesRead = inputStream.read(bytes)) != -1) {

                if (byteBuffer.remaining() < bytesRead) {
                    byteBuffer.flip();
                    CoderResult result = decoder.decode(
                            byteBuffer, charBuffer, false
                    );
                    checkResult(result, byteBuffer, charBuffer);
                    byteBuffer.compact();
                }

                byteBuffer.put(bytes, 0, bytesRead);
                byteBuffer.flip();

                CoderResult result = decoder.decode(
                        byteBuffer, charBuffer, false
                );

                checkResult(result, byteBuffer, charBuffer);

                byteBuffer.compact();
                charBuffer.clear();
            }

            byteBuffer.flip();

            CoderResult finalResult = decoder.decode(
                    byteBuffer, charBuffer, true
            );

            checkResult(finalResult, byteBuffer, charBuffer);

            CoderResult flushResult = decoder.flush(charBuffer);
            checkResult(flushResult, byteBuffer, charBuffer);

        } catch (CharacterCodingException exception) {
            throw new IllegalArgumentException(
                    "File must use valid UTF-8 encoding"
            );
        } catch (IOException exception) {
            throw new IllegalStateException(
                    "Unable to read uploaded file",
                    exception
            );
        }
    }

    private void checkResult(
            CoderResult result,
            ByteBuffer byteBuffer,
            CharBuffer charBuffer
    ) throws CharacterCodingException {

        if (result.isError()) {
            result.throwException();
        }

        if (result.isOverflow()) {
            charBuffer.clear();
        }
    }
}
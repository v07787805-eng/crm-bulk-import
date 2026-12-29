
package com.crm.importapi.storage;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.*;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class S3FileStorageServiceTest {

    @Mock
    private S3Client s3Client;

    private S3FileStorageService storageService;

    private static final String BUCKET = "test-bucket";

    @BeforeEach
    void setUp() {
        storageService = new S3FileStorageService(s3Client, BUCKET);
    }

    @Test
    void uploadShouldStoreFileAndReturnCorrectChecksum() throws Exception {

        String content = "name,email\nJohn,john@test.com";
        byte[] bytes = content.getBytes(StandardCharsets.UTF_8);

        doAnswer(invocation -> {
            RequestBody requestBody = invocation.getArgument(1);

            // Simulate the AWS SDK consuming the upload stream.
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            try (InputStream stream =
                         requestBody.contentStreamProvider().newStream()) {
                stream.transferTo(output);
            }

            assertArrayEquals(bytes, output.toByteArray());

            return PutObjectResponse.builder().build();

        }).when(s3Client).putObject(
                any(PutObjectRequest.class),
                any(RequestBody.class)
        );

        StoredFile result = storageService.upload(
                new ByteArrayInputStream(bytes),
                "customers.csv",
                "text/csv",
                bytes.length
        );

        String expectedHash = HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(bytes)
        );

        assertNotNull(result);
        assertTrue(result.storageKey().endsWith(".csv"));
        assertEquals("customers.csv", result.originalFileName());
        assertEquals(bytes.length, result.fileSizeBytes());
        assertEquals(expectedHash, result.sha256());

        ArgumentCaptor<PutObjectRequest> captor =
                ArgumentCaptor.forClass(PutObjectRequest.class);

        verify(s3Client).putObject(
                captor.capture(),
                any(RequestBody.class)
        );

        assertEquals(BUCKET, captor.getValue().bucket());
        assertEquals("text/csv", captor.getValue().contentType());
        assertEquals(bytes.length, captor.getValue().contentLength());
    }

    @Test
    void uploadShouldUseDefaultContentTypeWhenNull() {

        byte[] bytes = "test".getBytes(StandardCharsets.UTF_8);

        doAnswer(invocation -> {
            RequestBody body = invocation.getArgument(1);
            try (InputStream stream =
                         body.contentStreamProvider().newStream()) {
                stream.transferTo(new ByteArrayOutputStream());
            }
            return PutObjectResponse.builder().build();
        }).when(s3Client).putObject(
                any(PutObjectRequest.class),
                any(RequestBody.class)
        );

        storageService.upload(
                new ByteArrayInputStream(bytes),
                "test.csv",
                null,
                bytes.length
        );

        ArgumentCaptor<PutObjectRequest> captor =
                ArgumentCaptor.forClass(PutObjectRequest.class);

        verify(s3Client).putObject(
                captor.capture(),
                any(RequestBody.class)
        );

        assertEquals(
                "application/octet-stream",
                captor.getValue().contentType()
        );
    }

    @Test
    void uploadShouldThrowIllegalStateExceptionWhenS3Fails() {

        when(s3Client.putObject(
                any(PutObjectRequest.class),
                any(RequestBody.class)
        )).thenThrow(
                S3Exception.builder()
                        .message("Upload failed")
                        .statusCode(500)
                        .build()
        );

        byte[] bytes = "test".getBytes(StandardCharsets.UTF_8);

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> storageService.upload(
                        new ByteArrayInputStream(bytes),
                        "test.csv",
                        "text/csv",
                        bytes.length
                )
        );

        assertEquals("Unable to upload file to S3", exception.getMessage());
        assertInstanceOf(S3Exception.class, exception.getCause());
    }

    @Test
    @SuppressWarnings("unchecked")
    void downloadShouldReturnS3ResponseStream() {

        ResponseInputStream<GetObjectResponse> response =
                mock(ResponseInputStream.class);

        when(s3Client.getObject(any(GetObjectRequest.class)))
                .thenReturn(response);

        InputStream result = storageService.download("file-key.csv");

        assertSame(response, result);

        ArgumentCaptor<GetObjectRequest> captor =
                ArgumentCaptor.forClass(GetObjectRequest.class);

        verify(s3Client).getObject(captor.capture());

        assertEquals(BUCKET, captor.getValue().bucket());
        assertEquals("file-key.csv", captor.getValue().key());
    }

    @Test
    void downloadShouldThrowIllegalStateExceptionWhenS3Fails() {

        when(s3Client.getObject(any(GetObjectRequest.class)))
                .thenThrow(
                        S3Exception.builder()
                                .message("Download failed")
                                .statusCode(500)
                                .build()
                );

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> storageService.download("missing.csv")
        );

        assertEquals("Unable to download file from S3", exception.getMessage());
        assertInstanceOf(S3Exception.class, exception.getCause());
    }

    @Test
    void deleteShouldCallS3WithCorrectBucketAndKey() {

        storageService.delete("file-key.csv");

        ArgumentCaptor<DeleteObjectRequest> captor =
                ArgumentCaptor.forClass(DeleteObjectRequest.class);

        verify(s3Client).deleteObject(captor.capture());

        assertEquals(BUCKET, captor.getValue().bucket());
        assertEquals("file-key.csv", captor.getValue().key());
    }

    @Test
    void deleteShouldThrowIllegalStateExceptionWhenS3Fails() {

        when(s3Client.deleteObject(any(DeleteObjectRequest.class)))
                .thenThrow(
                        S3Exception.builder()
                                .message("Delete failed")
                                .statusCode(500)
                                .build()
                );

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> storageService.delete("file-key.csv")
        );

        assertEquals("Unable to delete file from S3", exception.getMessage());
        assertInstanceOf(S3Exception.class, exception.getCause());
    }

    @Test
    void downloadShouldThrowPermanentStorageExceptionForNoSuchKeyAndAccessDenied() {
        when(s3Client.getObject(any(GetObjectRequest.class)))
                .thenThrow(NoSuchKeyException.builder().message("Missing").build());

        assertThrows(PermanentStorageException.class, () -> storageService.download("missing.csv"));
        assertThrows(PermanentStorageException.class, () -> storageService.download("  "));

        when(s3Client.getObject(any(GetObjectRequest.class)))
                .thenThrow(S3Exception.builder().message("Denied").statusCode(403).build());

        assertThrows(PermanentStorageException.class, () -> storageService.download("forbidden.csv"));

        when(s3Client.getObject(any(GetObjectRequest.class)))
                .thenThrow(S3Exception.builder().message("SlowDown").statusCode(503).build());

        IllegalStateException transientEx = assertThrows(
                IllegalStateException.class,
                () -> storageService.download("throttled.csv")
        );
        assertFalse(transientEx instanceof PermanentStorageException);
    }
}

package com.crm.importapi.storage;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.core.exception.SdkException;

import java.io.InputStream;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;

@Service
@Profile("aws")
public class S3FileStorageService implements FileStorageService {

    private final S3Client s3Client;
    private final String bucketName;

    public S3FileStorageService(
            S3Client s3Client,
            @Value("${app.storage.s3.bucket}") String bucketName
    ) {
        this.s3Client = s3Client;
        this.bucketName = bucketName;
    }

    @Override
    public StoredFile upload(
            InputStream inputStream,
            String fileName,
            String contentType,
            long fileSize
    ) {
        String storageKey = UUID.randomUUID() + ".csv";

        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");

            DigestInputStream digestInputStream =
                    new DigestInputStream(inputStream, digest);

            PutObjectRequest request = PutObjectRequest.builder()
                    .bucket(bucketName)
                    .key(storageKey)
                    .contentType(
                            contentType != null
                                    ? contentType
                                    : "application/octet-stream"
                    )
                    .contentLength(fileSize)
                    .build();

            s3Client.putObject(
                    request,
                    RequestBody.fromInputStream(
                            digestInputStream,
                            fileSize
                    )
            );

            String sha256 = HexFormat.of()
                    .formatHex(digest.digest());

            return new StoredFile(
                    storageKey,
                    fileName,
                    fileSize,
                    sha256
            );

        } catch (NoSuchAlgorithmException | SdkException exception) {
            throw new IllegalStateException(
                    "Unable to upload file to S3",
                    exception
            );
        }
    }

    @Override
    public InputStream download(String fileKey) {
        if (fileKey == null || fileKey.isBlank()) {
            throw new PermanentStorageException("Storage key is missing or invalid");
        }

        try {
            GetObjectRequest request = GetObjectRequest.builder()
                    .bucket(bucketName)
                    .key(fileKey)
                    .build();

            ResponseInputStream<GetObjectResponse> response =
                    s3Client.getObject(request);

            return response;

        } catch (NoSuchKeyException exception) {
            throw new PermanentStorageException(
                    "Stored file does not exist in S3",
                    exception
            );
        } catch (S3Exception exception) {
            int status = exception.statusCode();
            if (status == 400 || status == 401 || status == 403 || status == 404) {
                throw new PermanentStorageException(
                        "Permanent S3 error (HTTP " + status + ") while downloading file",
                        exception
                );
            }
            throw new IllegalStateException(
                    "Unable to download file from S3",
                    exception
            );
        } catch (SdkException exception) {
            throw new IllegalStateException(
                    "Unable to download file from S3",
                    exception
            );
        }
    }

    @Override
    public void delete(String fileKey) {
        try {
            DeleteObjectRequest request = DeleteObjectRequest.builder()
                    .bucket(bucketName)
                    .key(fileKey)
                    .build();

            s3Client.deleteObject(request);

        } catch (SdkException exception) {
            throw new IllegalStateException(
                    "Unable to delete file from S3",
                    exception
            );
        }
    }
}
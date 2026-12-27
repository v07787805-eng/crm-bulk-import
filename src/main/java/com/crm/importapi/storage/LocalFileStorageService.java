package com.crm.importapi.storage;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;

@Service
@Profile("local")
public class LocalFileStorageService implements FileStorageService {

    private final Path storageDirectory;

    public LocalFileStorageService(
            @Value("${app.storage.local-directory:uploads}")
            String directory
    ) {
        this.storageDirectory = Path.of(directory)
                .toAbsolutePath()
                .normalize();

        try {
            Files.createDirectories(storageDirectory);
        } catch (IOException exception) {
            throw new IllegalStateException(
                    "Unable to create storage directory",
                    exception
            );
        }
    }

    @Override
    public StoredFile upload(
            InputStream inputStream,
            String fileName,
            String contentType,
            long fileSize
    ) {
        String storageKey = UUID.randomUUID() + ".csv";

        Path destination = storageDirectory.resolve(storageKey)
                .normalize();

        if (!destination.startsWith(storageDirectory)) {
            throw new IllegalArgumentException("Invalid storage path");
        }

        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");

            DigestInputStream digestInputStream =
                    new DigestInputStream(inputStream, digest);

            Files.copy(
                    digestInputStream,
                    destination,
                    StandardCopyOption.REPLACE_EXISTING
            );

            String sha256 = HexFormat.of()
                    .formatHex(digest.digest());

            return new StoredFile(
                    storageKey,
                    fileName,
                    fileSize,
                    sha256
            );

        } catch (IOException | NoSuchAlgorithmException exception) {

            try {
                Files.deleteIfExists(destination);
            } catch (IOException ignored) {
                // Preserve the original upload exception.
            }

            throw new IllegalStateException(
                    "Unable to store uploaded file",
                    exception
            );
        }
    }

    @Override
    public InputStream download(String fileKey) {

        Path filePath = resolveSafePath(fileKey);

        try {
            return Files.newInputStream(filePath);
        } catch (IOException exception) {
            throw new IllegalStateException(
                    "Unable to read stored file",
                    exception
            );
        }
    }

    @Override
    public void delete(String fileKey) {

        Path filePath = resolveSafePath(fileKey);

        try {
            Files.deleteIfExists(filePath);
        } catch (IOException exception) {
            throw new IllegalStateException(
                    "Unable to delete stored file",
                    exception
            );
        }
    }

    private Path resolveSafePath(String fileKey) {

        Path filePath = storageDirectory.resolve(fileKey)
                .normalize();

        if (!filePath.startsWith(storageDirectory)) {
            throw new IllegalArgumentException("Invalid storage key");
        }

        return filePath;
    }
}
package com.crm.importapi.storage;

public record StoredFile(
        String storageKey,
        String originalFileName,
        long fileSizeBytes,
        String sha256
) {
}
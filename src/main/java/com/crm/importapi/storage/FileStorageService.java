package com.crm.importapi.storage;

import java.io.InputStream;

public interface FileStorageService {

    StoredFile upload(
            InputStream inputStream,
            String fileName,
            String contentType,
            long fileSize
    );

    InputStream download(String fileKey);

    void delete(String fileKey);
}
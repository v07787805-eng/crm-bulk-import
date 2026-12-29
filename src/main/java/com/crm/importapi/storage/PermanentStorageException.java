package com.crm.importapi.storage;

/**
 * Indicates a non-retryable cloud storage failure such as a missing object,
 * invalid storage key, or permanent authentication/configuration error.
 */
public class PermanentStorageException extends IllegalStateException {

    public PermanentStorageException(String message) {
        super(message);
    }

    public PermanentStorageException(String message, Throwable cause) {
        super(message, cause);
    }
}

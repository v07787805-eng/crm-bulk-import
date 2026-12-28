package com.crm.importapi.storage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertThrows;

class LocalFileStorageServiceEdgeCasesTest {

    @TempDir
    Path tempDir;

    @Test
    void constructorShouldThrowWhenStoragePathIsAnExistingFile() throws Exception {
        Path existingFile = tempDir.resolve("not-a-dir");
        Files.writeString(existingFile, "content");

        assertThrows(IllegalStateException.class,
                () -> new LocalFileStorageService(existingFile.toString()));
    }

    @Test
    void deleteShouldThrowIllegalStateWhenTargetIsNonEmptyDirectory() throws Exception {
        LocalFileStorageService service = new LocalFileStorageService(tempDir.toString());
        Path subDir = tempDir.resolve("nonempty-dir");
        Files.createDirectories(subDir);
        Files.writeString(subDir.resolve("child.txt"), "data");

        assertThrows(IllegalStateException.class, () -> service.delete("nonempty-dir"));
    }
}

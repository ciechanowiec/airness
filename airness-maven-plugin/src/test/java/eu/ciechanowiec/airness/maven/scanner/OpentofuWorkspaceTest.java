package eu.ciechanowiec.airness.maven.scanner;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class OpentofuWorkspaceTest {

    @Test
    @SneakyThrows
    void readsTheOwnerOfADirectoryWhereTheFileSystemKeepsOne(@TempDir Path directory) {
        Optional<String> owner = OpentofuWorkspace.owner(directory);
        assertAll(
            () -> assertEquals(
                directory.getFileSystem().supportedFileAttributeViews().contains("unix"), owner.isPresent()
            ),
            () -> assertTrue(owner.map(given -> given.matches("\\d+:\\d+")).orElse(true), owner::toString)
        );
    }

    @Test
    @SneakyThrows
    void namesNoOwnerWhereTheFileSystemKeepsNoUnixOwners(@TempDir Path directory) {
        Path zip = directory.resolve("owners.zip");
        try (FileSystem archive = FileSystems.newFileSystem(zip, Map.of("create", "true"))) {
            assertEquals(Optional.empty(), OpentofuWorkspace.owner(archive.getPath("/")));
        }
    }
}

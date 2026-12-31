package eu.ciechanowiec.airness.maven;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.nio.file.Files;
import java.nio.file.Path;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DirectoryTreeTest {

    @Test
    @SneakyThrows
    void deletesEverythingInADirectoryAndNothingALinkLeadsTo(@TempDir Path workspace) {
        Path kept = Files.writeString(Files.createDirectory(workspace.resolve("kept")).resolve("file"), "kept");
        Path tree = workspace.resolve("tree");
        Files.writeString(Files.createDirectories(tree.resolve("inner")).resolve("file"), "gone");
        Files.createSymbolicLink(tree.resolve("link"), kept.getParent());
        DirectoryTree.delete(tree);
        assertAll(
            () -> assertFalse(Files.exists(tree)),
            () -> assertEquals("kept", Files.readString(kept))
        );
    }
}

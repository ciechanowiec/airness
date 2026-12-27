package eu.ciechanowiec.airness.governance.artifact;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import eu.ciechanowiec.airness.governance.ArchiveFixture;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.Map;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The same bytes have one digest, whether they lie in a file, in an archive or in memory.
 */
class FileDigestTest {

    private static final String TEXT = "abc";
    // The SHA-256 of "abc" that FIPS 180-4 publishes as its example.
    private static final String DIGEST = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";

    @TempDir
    private Path directory;

    @Test
    @SneakyThrows
    void digestsAStreamAFileAndAnArchiveEntryAlike() {
        Path file = Files.writeString(this.directory.resolve("abc.txt"), TEXT);
        Path archive = new ArchiveFixture(this.directory).jar(Map.of("inside/abc.txt", TEXT));
        assertEquals(DIGEST, FileDigest.of(new ByteArrayInputStream(TEXT.getBytes(StandardCharsets.UTF_8))));
        assertEquals(DIGEST, FileDigest.of(file));
        assertEquals(DIGEST, FileDigest.of(archive, "inside/abc.txt"));
    }

    @Test
    void refusesWhatItCannotRead() {
        Path missing = this.directory.resolve("missing.jar");
        assertThrows(NoSuchFileException.class, () -> FileDigest.of(missing));
        assertThrows(IOException.class, () -> FileDigest.of(missing, "entry"));
    }
}

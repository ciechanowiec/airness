package eu.ciechanowiec.airness.maven.node.project;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PnpmLockTest {

    @Test
    @SneakyThrows
    void namesALockThatIsNoYaml(@TempDir Path directory) {
        Path lockfile = Files.writeString(directory.resolve(PnpmLock.NAME), "importers: [");
        IOException refusal = assertThrows(IOException.class, () -> PnpmLock.read(lockfile));
        assertTrue(refusal.toString().contains(lockfile + " is not valid YAML"), refusal::toString);
    }
}

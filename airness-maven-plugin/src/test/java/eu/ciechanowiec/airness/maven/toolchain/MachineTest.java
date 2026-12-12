package eu.ciechanowiec.airness.maven.toolchain;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A machine runs CI when {@code CI} is {@code true} in any letter case, and is the dev container when the marker
 * is a file.
 */
class MachineTest {

    @TempDir
    private Path directory;

    @Test
    @SneakyThrows
    void readsContinuousIntegrationFromTheEnvironmentAndTheDevelopmentContainerFromItsMarker() {
        Path marker = Files.createFile(this.directory.resolve("devcontainer"));
        Path missing = this.directory.resolve("missing");
        assertAll(
            () -> assertEquals(new Machine(true, true, true), Machine.of(Map.of("CI", "true"), marker, true)),
            () -> assertEquals(new Machine(true, false, false), Machine.of(Map.of("CI", "True"), missing, false)),
            () -> assertEquals(new Machine(false, false, false), Machine.of(Map.of("CI", "false"), missing, false)),
            () -> assertEquals(new Machine(false, false, false), Machine.of(Map.of(), this.directory, false))
        );
    }
}

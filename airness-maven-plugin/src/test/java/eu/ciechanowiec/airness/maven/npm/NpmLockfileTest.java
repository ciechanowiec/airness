package eu.ciechanowiec.airness.maven.npm;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.maven.NpmFixture;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import lombok.SneakyThrows;
import org.apache.maven.project.MavenProject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A lockfile says whether the product ships an npm package at all, and one that says nothing denies nothing.
 */
class NpmLockfileTest {

    private static final String DEVELOPMENT = """
        lockfileVersion: '9.0'
        importers:
          .:
            devDependencies:
              typescript: {specifier: 6.0.3, version: 6.0.3}
          tools:
            {}
        """;

    @TempDir
    private Path directory;

    @Test
    void tellsAProjectOfDevelopmentPackagesFromOneThatShipsSome() {
        String shipped = "    dependencies:\n      react: {specifier: 19.3.1, version: 19.3.1}\n";
        assertAll(
            () -> assertFalse(this.lockfile(DEVELOPMENT).ships()),
            () -> assertTrue(this.lockfile(DEVELOPMENT.replace("    {}\n", shipped)).ships()),
            () -> assertTrue(
                this.lockfile(DEVELOPMENT.replace("    {}\n", shipped.replace("dependencies", "optionalDependencies")))
                    .ships()
            ),
            () -> assertTrue(this.lockfile("importers: {}\n---\n" + DEVELOPMENT.replace("    {}\n", shipped)).ships())
        );
    }

    @Test
    void deniesNothingItCannotRead() {
        assertTrue(this.lockfile("importers: [").ships(), "broken YAML");
        assertTrue(this.lockfile("lockfileVersion: '9.0'\n").ships(), "no importers");
        assertTrue(new NpmLockfile(this.directory.resolve("absent.yaml")).ships());
    }

    @Test
    @SneakyThrows
    void asksForNoInventoryOfAProjectThatShipsNoPackage() {
        MavenProject project = NpmFixture.module(this.directory, false);
        assertEquals(1, NpmEvidence.unusable(project).size());
        Files.writeString(this.directory.resolve("web/pnpm-lock.yaml"), DEVELOPMENT);
        assertEquals(List.of(), NpmEvidence.unusable(project));
    }

    @SneakyThrows
    private NpmLockfile lockfile(String text) {
        return new NpmLockfile(Files.writeString(this.directory.resolve("pnpm-lock.yaml"), text));
    }
}

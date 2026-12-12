package eu.ciechanowiec.airness.maven.asset;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.maven.ArchiveServer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.List;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The installer the toolchain manifest ships with downloads each archive the manifest pins for the platform it
 * runs on, holds it to its checksum, and installs each toolchain once.
 */
class ToolchainInstallerTest {

    private static final String INSTALL = "install";
    private static final int FAILURE = 1;

    private final ToolchainFixture fixture;

    ToolchainInstallerTest(@TempDir Path workspace) {
        this.fixture = new ToolchainFixture(workspace);
    }

    @AfterEach
    void tearDown() {
        this.fixture.close();
    }

    @Test
    void takesTheGeneralEntryWhereThePlatformHasNoneOfItsOwn() {
        this.fixture.platform("Darwin", "arm64");
        this.fixture.server().serve("/dist/kit-1.0.0-macos.tar.gz", "a macOS archive".getBytes(UTF_8));
        InstallerRun run = this.fixture.run(INSTALL);
        assertAll(
            () -> assertEquals(FAILURE, run.status()),
            () -> assertTrue(run.error().contains("/dist/kit-1.0.0-macos.tar.gz has SHA-256"), run.error())
        );
    }

    @Test
    void takesThePlatformsOwnEntryOverTheGeneralOne() {
        InstallerRun run = this.fixture.run(INSTALL);
        assertAll(
            () -> assertEquals(0, run.status(), run.error()),
            () -> assertTrue(run.error().contains(this.fixture.server().uri(ToolchainFixture.ARCHIVE).toString())),
            () -> assertTrue(Files.isExecutable(this.fixture.toolchain().resolve("kit/home/bin/kit")))
        );
    }

    @Test
    void refusesAnArchiveWhoseChecksumDiffers() {
        this.fixture.pin(ArchiveServer.sha256("another archive".getBytes(UTF_8)));
        InstallerRun run = this.fixture.run(INSTALL);
        Path toolchain = this.fixture.toolchain();
        assertAll(
            () -> assertEquals(FAILURE, run.status()),
            () -> assertTrue(run.error().contains("has SHA-256 " + this.fixture.archiveSha256()), run.error()),
            () -> assertEquals(List.of(), children(toolchain)),
            () -> assertFalse(Files.exists(Path.of(toolchain + ".lock")))
        );
    }

    @Test
    void downloadsNothingOnceTheToolchainIsInstalled() {
        InstallerRun first = this.fixture.run(INSTALL);
        InstallerRun second = this.fixture.run("run", "kit");
        assertAll(
            () -> assertEquals(0, first.status(), first.error()),
            () -> assertEquals(0, second.status(), second.error()),
            () -> assertEquals("", second.error()),
            () -> assertEquals(1, this.fixture.server().requests())
        );
    }

    @Test
    @SneakyThrows
    void installsAToolchainOfItsOwnForAChangedManifest() {
        Path first = this.fixture.toolchain();
        InstallerRun before = this.fixture.run(INSTALL);
        Files.writeString(this.fixture.manifest(), "# A changed manifest\n", StandardOpenOption.APPEND);
        Path second = this.fixture.toolchain();
        InstallerRun after = this.fixture.run(INSTALL);
        assertAll(
            () -> assertEquals(0, before.status(), before.error()),
            () -> assertEquals(0, after.status(), after.error()),
            () -> assertNotEquals(first, second),
            () -> assertTrue(Files.isExecutable(first.resolve("kit/home/bin/kit"))),
            () -> assertTrue(Files.isExecutable(second.resolve("kit/home/bin/kit")))
        );
    }

    @Test
    void refusesAPlatformItDoesNotSupport() {
        this.fixture.platform("Darwin", "x86_64");
        InstallerRun run = this.fixture.run(INSTALL);
        assertAll(
            () -> assertEquals(FAILURE, run.status()),
            () -> assertTrue(run.error().contains("not Darwin x86_64"), run.error()),
            () -> assertEquals(0, this.fixture.server().requests())
        );
    }

    @Test
    @SneakyThrows
    void reportsTheLockAKilledInstallerLeft() {
        Process gone = new ProcessBuilder("true").start();
        assertTrue(gone.waitFor(Duration.ofMinutes(1)));
        Path lock = Files.createDirectories(Path.of(this.fixture.toolchain() + ".lock"));
        Files.writeString(lock.resolve("pid"), gone.pid() + "\n");
        InstallerRun run = this.fixture.run(INSTALL);
        assertAll(
            () -> assertEquals(FAILURE, run.status()),
            () -> assertTrue(run.error().contains("process " + gone.pid() + ", left the lock " + lock), run.error()),
            () -> assertTrue(Files.isDirectory(lock)),
            () -> assertEquals(0, this.fixture.server().requests())
        );
    }

    @SneakyThrows
    private static List<Path> children(Path directory) {
        if (!Files.isDirectory(directory)) {
            return List.of();
        }
        try (Stream<Path> entries = Files.list(directory)) {
            return entries.toList();
        }
    }
}

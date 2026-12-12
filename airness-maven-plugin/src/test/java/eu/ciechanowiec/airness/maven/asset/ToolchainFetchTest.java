package eu.ciechanowiec.airness.maven.asset;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.maven.ArchiveServer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The installer writes the archive of a tool scoped to the dev container image, which the image is built from, for
 * the Linux of the processor it runs on, whatever the system: the dev container runs Linux on a Mac too. Ubuntu Base
 * is what the toolchain manifest pins this scope for. The file is held to the pinned SHA-256 before it replaces
 * anything, and a file that already holds the pinned archive is not downloaded again.
 */
class ToolchainFetchTest {

    private static final int FAILURE = 1;
    private static final String FETCH = "fetch";
    private static final String TOOL = "base";
    private static final byte[] ARM = "the arm64 base".getBytes(UTF_8);
    private static final byte[] INTEL = "the x64 base".getBytes(UTF_8);

    private final ToolchainFixture fixture;
    private final Path target;

    ToolchainFetchTest(@TempDir Path workspace) {
        this.fixture = new ToolchainFixture(workspace);
        this.target = workspace.resolve("base.tgz");
        this.fixture.server().serve("/dist/base-arm64.tgz", ARM);
        this.fixture.server().serve("/dist/base-x64.tgz", INTEL);
    }

    @AfterEach
    void tearDown() {
        this.fixture.close();
    }

    @Test
    void fetchesTheArchiveOfTheLinuxOfThisProcessorOnAMac() {
        this.pinBase(ArchiveServer.sha256(INTEL));
        this.fixture.platform("Darwin", "arm64");
        InstallerRun run = this.fixture.run(FETCH, TOOL, this.target.toString());
        assertAll(
            () -> assertEquals(0, run.status(), run.error()),
            () -> assertArrayEquals(ARM, this.read(), "the linux-arm64 archive, not one for macOS"),
            () -> assertTrue(run.error().contains("base-arm64.tgz"), run.error())
        );
    }

    @Test
    void refusesAToolThatIsNotScopedToTheImage() {
        this.pinBase(ArchiveServer.sha256(INTEL));
        InstallerRun run = this.fixture.run(FETCH, "kit", this.target.toString());
        assertAll(
            () -> assertEquals(FAILURE, run.status()),
            () -> assertTrue(run.error().contains("kit is not one"), run.error()),
            () -> assertEquals(0, this.fixture.server().requests()),
            () -> assertFalse(Files.exists(this.target))
        );
    }

    @Test
    @SneakyThrows
    void keepsAFileThatAlreadyHoldsThePinnedArchive() {
        this.pinBase(ArchiveServer.sha256(INTEL));
        Files.write(this.target, INTEL);
        InstallerRun run = this.fixture.run(FETCH, TOOL, this.target.toString());
        assertAll(
            () -> assertEquals(0, run.status(), run.error()),
            () -> assertEquals(0, this.fixture.server().requests(), "nothing is downloaded")
        );
    }

    @Test
    @SneakyThrows
    void replacesAFileThatHoldsAnythingElse() {
        this.pinBase(ArchiveServer.sha256(INTEL));
        Files.writeString(this.target, "a stale base");
        InstallerRun run = this.fixture.run(FETCH, TOOL, this.target.toString());
        assertAll(
            () -> assertEquals(0, run.status(), run.error()),
            () -> assertArrayEquals(INTEL, this.read())
        );
    }

    @Test
    @SneakyThrows
    void leavesNothingBehindWhenTheDownloadIsNotThePinnedArchive() {
        this.pinBase(ArchiveServer.sha256(ARM));
        InstallerRun run = this.fixture.run(FETCH, TOOL, this.target.toString());
        try (Stream<Path> left = Files.list(this.target.getParent())) {
            List<String> partial = left.map(path -> path.getFileName().toString())
                .filter(name -> name.startsWith("base.tgz"))
                .toList();
            assertAll(
                () -> assertEquals(FAILURE, run.status()),
                () -> assertTrue(run.error().contains("has SHA-256"), run.error()),
                () -> assertEquals(List.of(), partial, "neither the file nor a partial download is left")
            );
        }
    }

    @Test
    void neverInstallsAToolScopedToTheImage() {
        this.pinBase(ArchiveServer.sha256(INTEL));
        InstallerRun run = this.fixture.run("install");
        assertAll(
            () -> assertEquals(0, run.status(), run.error()),
            () -> assertFalse(Files.exists(this.fixture.toolchain().resolve(TOOL)), "the image is built from it"),
            () -> assertEquals(1, this.fixture.server().requests(), "kit alone is downloaded")
        );
    }

    // Pins the base for both Linux platforms, each served under its own name, with the given SHA-256 for linux-x64,
    // which the fixture's machine reports, and the arm64 archive's own for linux-arm64 unless that is overridden.
    private void pinBase(String x64) {
        List<String> base = List.of(
            "base.version=1.0.0",
            "base.license=NOASSERTION",
            "base.scope=image",
            "base.base=" + this.fixture.server().uri("/dist/"),
            "base.archive.linux-x64=base-x64.tgz",
            "base.archive.linux-arm64=base-arm64.tgz",
            "base.sha256.linux-x64=" + x64,
            "base.sha256.linux-arm64=" + ArchiveServer.sha256(ARM)
        );
        this.fixture.pin(this.fixture.archiveSha256(), base);
    }

    @SneakyThrows
    private byte[] read() {
        return Files.readAllBytes(this.target);
    }
}

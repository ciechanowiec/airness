package eu.ciechanowiec.airness.maven.asset;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import lombok.SneakyThrows;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A mirror serves every archive in place of its publisher, at the tool, release and platform under its address, held
 * to the same checksums, and an archive it lacks fails rather than being fetched from the publisher. The mirror
 * command writes every platform's archives into that layout, through the same download, so a directory it filled
 * serves an installation with no publisher at all.
 */
class ToolchainMirrorTest {

    private static final int FAILURE = 1;
    private static final String MIRRORED = "/mirror/kit/1.0.0/linux-x64/kit-1.0.0.tar.gz";
    private static final List<String> PLATFORMS = List.of("linux-x64", "linux-arm64", "macos-arm64");

    private final ToolchainFixture fixture;
    private final Path workspace;

    ToolchainMirrorTest(@TempDir Path workspace) {
        this.workspace = workspace;
        this.fixture = new ToolchainFixture(workspace);
    }

    @AfterEach
    void tearDown() {
        this.fixture.close();
    }

    @Test
    void installsEveryArchiveFromTheMirrorAlone() {
        this.fixture.server().serve(MIRRORED, this.fixture.archive());
        this.fixture.mirror(this.fixture.server().uri("/mirror/").toString());
        InstallerRun run = this.fixture.run("run", "kit", "mirrored");
        assertAll(
            () -> assertEquals(0, run.status(), run.error()),
            () -> assertEquals("kit mirrored\n", run.output()),
            () -> assertTrue(run.error().contains(this.fixture.server().uri(MIRRORED).toString()), run.error()),
            () -> assertEquals(1, this.fixture.server().requests(), "the publisher is never asked")
        );
    }

    @Test
    void namesAMirrorWithoutTheCredentialsItsAddressCarries() {
        this.fixture.server().serve(MIRRORED, this.fixture.archive());
        String mirror = this.fixture.server().uri("/mirror/").toString();
        this.fixture.mirror(this.fixture.server().uri("/absent/").toString().replace("://", "://reader:hidden@token@"));
        InstallerRun missing = this.fixture.run("install");
        this.fixture.mirror(mirror.replace("://", "://reader:hidden%40token@"));
        InstallerRun installed = this.fixture.run("install");
        assertAll(
            () -> assertEquals(0, installed.status(), installed.error()),
            () -> assertTrue(installed.error().contains(mirror + "kit/1.0.0/linux-x64/"), installed.error()),
            () -> assertFalse(installed.error().contains("token"), installed.error()),
            () -> assertEquals(FAILURE, missing.status()),
            () -> assertFalse(missing.error().contains("token"), missing.error())
        );
    }

    @Test
    void failsNamingTheMirrorWhenItLacksAnArchive() {
        String mirror = this.fixture.server().uri("/empty").toString();
        this.fixture.mirror(mirror);
        InstallerRun run = this.fixture.run("install");
        assertAll(
            () -> assertEquals(FAILURE, run.status()),
            () -> assertTrue(
                run.error().contains("could not be downloaded from " + mirror + "/kit/1.0.0/linux-x64/"), run.error()
            ),
            () -> assertEquals(1, this.fixture.server().requests(), "the publisher is never asked")
        );
    }

    @Test
    void treatsAnEmptyMirrorAsNone() {
        this.fixture.mirror("");
        InstallerRun run = this.fixture.run("install");
        assertAll(
            () -> assertEquals(0, run.status(), run.error()),
            () -> assertTrue(run.error().contains(ToolchainFixture.ARCHIVE), run.error())
        );
    }

    @Test
    @SneakyThrows
    void fillsAMirrorWithTheArchiveOfEveryPlatformThatThenServesAnInstallation() {
        this.fixture.server().serve("/dist/kit-1.0.0-macos.tar.gz", this.fixture.archive());
        Path mirror = this.workspace.resolve("mirror");
        InstallerRun filled = this.fixture.run("mirror", mirror.toString());
        int asked = this.fixture.server().requests();
        InstallerRun again = this.fixture.run("mirror", mirror.toString());
        this.fixture.mirror(mirror.toUri().toString());
        InstallerRun installed = this.fixture.run("run", "kit", "offline");
        assertAll(
            () -> assertEquals(0, filled.status(), filled.error()),
            () -> assertEquals(PLATFORMS.size(), asked),
            () -> PLATFORMS.forEach(
                platform -> assertArrayEquals(this.fixture.archive(), read(mirror, platform), platform)
            ),
            () -> assertEquals(0, again.status(), again.error()),
            () -> assertEquals(asked, this.fixture.server().requests(), "an archive the mirror holds is kept"),
            () -> assertEquals(0, installed.status(), installed.error()),
            () -> assertEquals("kit offline\n", installed.output()),
            () -> assertEquals(asked, this.fixture.server().requests(), "the filled mirror alone serves it")
        );
    }

    @Test
    void refusesAMirrorCommandWithoutItsDirectory() {
        InstallerRun run = this.fixture.run("mirror");
        assertAll(
            () -> assertEquals(2, run.status()),
            () -> assertTrue(run.error().contains("mirror <directory>"), run.error())
        );
    }

    @SneakyThrows
    private static byte[] read(Path mirror, String platform) {
        String archive = "linux-x64".equals(platform) ? "kit-1.0.0.tar.gz" : "kit-1.0.0-macos.tar.gz";
        return Files.readAllBytes(mirror.resolve("kit/1.0.0").resolve(platform).resolve(archive));
    }
}

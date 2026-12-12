package eu.ciechanowiec.airness.maven.asset;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.maven.ArchiveServer;
import eu.ciechanowiec.airness.maven.ArchiveServer.Entry;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Beside a tool unpacked from an archive into a bin directory, the installer installs a download that is a single
 * executable, a tool whose archive holds its executables at the top rather than under bin, and leaves a tool scoped
 * to the dev container out of every other place. Docker Compose, Docker Engine and both of them, in that order,
 * are what the toolchain manifest pins these shapes for. A tool that pins a fallback address, as Maven does, is
 * downloaded from there when its base cannot serve the archive. The dev container is recognized by the marker its
 * Dockerfile writes, so the scope case expects the tool exactly where the machine running it carries the marker.
 */
class ToolchainToolShapesTest {

    private static final int FAILURE = 1;
    // Kit and the scoped tool, each downloaded once.
    private static final int BOTH_DOWNLOADED = 2;
    private static final Path MARKER = Path.of("/etc/airness/devcontainer");

    private final ToolchainFixture fixture;

    ToolchainToolShapesTest(@TempDir Path workspace) {
        this.fixture = new ToolchainFixture(workspace);
    }

    @AfterEach
    void tearDown() {
        this.fixture.close();
    }

    @Test
    void installsADownloadThatIsASingleExecutable() {
        byte[] executable = "#!/bin/sh\necho \"single $*\"\n".getBytes(UTF_8);
        this.fixture.server().serve("/dist/single-linux", executable);
        List<String> keys = List.of("single.executable=single");
        this.fixture.pin(this.fixture.archiveSha256(), this.tool("single", "single-linux", executable, keys));
        InstallerRun run = this.fixture.run("run", "single", "called");
        assertAll(
            () -> assertEquals(0, run.status(), run.error()),
            () -> assertEquals("single called\n", run.output()),
            () -> assertTrue(Files.isExecutable(this.fixture.toolchain().resolve("single/bin/single")))
        );
    }

    @Test
    void putsTheDirectoryABinKeyNamesOnThePath() {
        List<Entry> entries = List.of(
            Entry.directory("flat/"),
            Entry.executable("flat/flat", "#!/bin/sh\necho flat\n")
        );
        byte[] archive = ArchiveServer.archive(entries);
        this.fixture.server().serve("/dist/flat.tgz", archive);
        this.fixture.pin(this.fixture.archiveSha256(), this.tool("flat", "flat.tgz", archive, List.of("flat.bin=.")));
        InstallerRun run = this.fixture.run("run", "flat");
        assertAll(
            () -> assertEquals(0, run.status(), run.error()),
            () -> assertEquals("flat\n", run.output())
        );
    }

    @Test
    void installsAToolScopedToTheDevelopmentContainerThereAlone() {
        byte[] executable = "#!/bin/sh\necho inner\n".getBytes(UTF_8);
        this.fixture.server().serve("/dist/inner-linux", executable);
        List<String> keys = List.of("inner.executable=inner", "inner.scope=devcontainer");
        this.fixture.pin(this.fixture.archiveSha256(), this.tool("inner", "inner-linux", executable, keys));
        InstallerRun run = this.fixture.run("run", "sh", "-c", "inner || echo absent");
        boolean inside = Files.exists(MARKER);
        assertAll(
            () -> assertEquals(0, run.status(), run.error()),
            () -> assertEquals(inside ? "inner\n" : "absent\n", run.output()),
            () -> assertEquals(inside, Files.exists(this.fixture.toolchain().resolve("inner"))),
            () -> assertEquals(inside ? BOTH_DOWNLOADED : 1, this.fixture.server().requests())
        );
    }

    @Test
    void downloadsFromTheFallbackWhenTheBaseCannotServeTheArchive() {
        byte[] executable = "#!/bin/sh\necho spare\n".getBytes(UTF_8);
        this.fixture.server().serve("/dist/spare-linux", executable);
        List<String> keys = List.of(
            "spare.executable=spare",
            "spare.base=" + this.fixture.server().uri("/missing/"),
            "spare.fallback=" + this.fixture.server().uri("/dist/")
        );
        this.fixture.pin(this.fixture.archiveSha256(), this.tool("spare", "spare-linux", executable, keys));
        InstallerRun run = this.fixture.run("run", "spare");
        assertAll(
            () -> assertEquals(0, run.status(), run.error()),
            () -> assertEquals("spare\n", run.output()),
            () -> assertTrue(run.error().contains("spare-linux instead"), run.error())
        );
    }

    @Test
    void namesBothAddressesWhenNeitherServesTheArchive() {
        byte[] executable = "#!/bin/sh\necho lost\n".getBytes(UTF_8);
        List<String> keys = List.of(
            "lost.executable=lost",
            "lost.base=" + this.fixture.server().uri("/missing/"),
            "lost.fallback=" + this.fixture.server().uri("/gone/")
        );
        this.fixture.pin(this.fixture.archiveSha256(), this.tool("lost", "lost-linux", executable, keys));
        InstallerRun run = this.fixture.run("install");
        assertAll(
            () -> assertEquals(FAILURE, run.status()),
            () -> assertTrue(run.error().contains("/missing/lost-linux or "), run.error()),
            () -> assertTrue(run.error().contains("/gone/lost-linux"), run.error())
        );
    }

    @Test
    void refusesAScopeItDoesNotKnow() {
        this.fixture.pin(this.fixture.archiveSha256(), List.of("kit.scope=everywhere"));
        InstallerRun run = this.fixture.run("install");
        assertAll(
            () -> assertEquals(FAILURE, run.status()),
            () -> assertTrue(run.error().contains("names everywhere as kit.scope"), run.error()),
            () -> assertEquals(0, this.fixture.server().requests())
        );
    }

    // The manifest lines of a tool served from the fixture's base under the given name, followed by its own keys,
    // where a key of its own replaces the common line of the same key.
    private List<String> tool(String name, String served, byte[] download, List<String> keys) {
        List<String> common = List.of(
            name + ".version=1.0.0",
            name + ".license=MIT",
            name + ".base=" + this.fixture.server().uri("/dist/"),
            name + ".archive=" + served,
            name + ".sha256=" + ArchiveServer.sha256(download)
        );
        Set<String> own = keys.stream().map(ToolchainToolShapesTest::key).collect(Collectors.toSet());
        return Stream.concat(common.stream().filter(line -> !own.contains(key(line))), keys.stream()).toList();
    }

    private static String key(String line) {
        return line.substring(0, line.indexOf('='));
    }
}

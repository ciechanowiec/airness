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
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Beside a tool unpacked from an archive into a bin directory, the installer installs a download that is a single
 * executable, a tool whose archive holds its executables at the top rather than under bin, and leaves a tool scoped
 * to the dev container out of every other place. Docker Compose, Docker Engine and both of them, in that order,
 * are what the toolchain manifest pins these shapes for. The dev container is recognized by the marker its
 * Dockerfile writes, so the scope case expects the tool exactly where the machine running it carries the marker.
 */
class ToolchainToolShapesTest {

    private static final String RUN = "run";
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
        InstallerRun run = this.fixture.run(RUN, "single", "called");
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
        InstallerRun run = this.fixture.run(RUN, "flat");
        assertAll(
            () -> assertEquals(0, run.status(), run.error()),
            () -> assertEquals("flat\n", run.output())
        );
    }

    @Test
    void unpacksAZipWhoseSingleTopDirectoryIsTheTool() {
        byte[] archive = ArchiveServer.zip(
            List.of(
                Entry.directory("zipped-1.0.0/"), Entry.executable("zipped-1.0.0/zipped", "#!/bin/sh\necho zipped\n")
            )
        );
        this.fixture.server().serve("/dist/zipped.zip", archive);
        List<String> keys = List.of("zipped.bin=.");
        this.fixture.pin(this.fixture.archiveSha256(), this.tool("zipped", "zipped.zip", archive, keys));
        InstallerRun run = this.fixture.run(RUN, "zipped");
        assertAll(
            () -> assertEquals(0, run.status(), run.error()),
            () -> assertEquals("zipped\n", run.output())
        );
    }

    @Test
    void keepsTheTopDirectoryOfAToolFoundInTheDirectoryItsVariableNames() {
        byte[] archive = ArchiveServer.zip(
            List.of(
                Entry.directory("browser-linux/"), Entry.executable(
                    "browser-linux/browser", "#!/bin/sh\necho browser\n"
                )
            )
        );
        this.fixture.server().serve("/dist/browser.zip", archive);
        List<String> keys = List.of("browser.directory=browsers/browser-7", "browser.variable=BROWSERS");
        this.fixture.pin(this.fixture.archiveSha256(), this.tool("browser", "browser.zip", archive, keys));
        InstallerRun run = this.fixture.run(
            RUN, "sh", "-c",
            "echo \"$BROWSERS\" && ls \"$BROWSERS\" && \"$BROWSERS/browser-7/browser-linux/browser\""
                + " && (browser || echo apart)"
        );
        assertAll(
            () -> assertEquals(0, run.status(), run.error()),
            () -> assertEquals(
                this.fixture.toolchain().resolve("browsers") + "\nbrowser-7\nbrowser\napart\n", run.output()
            )
        );
    }

    @Test
    void refusesAnArchiveWithoutASingleTopDirectory() {
        byte[] archive = ArchiveServer.archive(
            List.of(Entry.executable("first/one", "#!/bin/sh\n"), Entry.executable("second/two", "#!/bin/sh\n"))
        );
        this.fixture.server().serve("/dist/spread.tgz", archive);
        this.fixture.pin(this.fixture.archiveSha256(), this.tool("spread", "spread.tgz", archive, List.of()));
        InstallerRun run = this.fixture.run("install");
        assertAll(
            () -> assertEquals(FAILURE, run.status()),
            () -> assertTrue(run.error().contains("spread.tgz holds no single top directory"), run.error())
        );
    }

    @Test
    void installsAFlatArchiveAsTheToolItself() {
        byte[] archive = ArchiveServer.archive(
            List.of(Entry.executable("spread", "#!/bin/sh\necho spread\n"), Entry.executable("README.md", "text\n"))
        );
        this.fixture.server().serve("/dist/spread.tgz", archive);
        List<String> keys = List.of("spread.layout=flat", "spread.bin=.");
        this.fixture.pin(this.fixture.archiveSha256(), this.tool("spread", "spread.tgz", archive, keys));
        InstallerRun run = this.fixture.run(RUN, "spread");
        assertAll(
            () -> assertEquals(0, run.status(), run.error()),
            () -> assertEquals("spread\n", run.output())
        );
    }

    @Test
    void refusesALayoutItDoesNotKnow() {
        byte[] archive = ArchiveServer.archive(List.of(Entry.executable("spread", "#!/bin/sh\n")));
        this.fixture.server().serve("/dist/spread.tgz", archive);
        List<String> keys = List.of("spread.layout=nested");
        this.fixture.pin(this.fixture.archiveSha256(), this.tool("spread", "spread.tgz", archive, keys));
        InstallerRun run = this.fixture.run("install");
        assertAll(
            () -> assertEquals(FAILURE, run.status()),
            () -> assertTrue(run.error().contains("names nested as spread.layout"), run.error())
        );
    }

    @Test
    void installsAToolScopedToTheDevelopmentContainerThereAlone() {
        byte[] executable = "#!/bin/sh\necho inner\n".getBytes(UTF_8);
        this.fixture.server().serve("/dist/inner-linux", executable);
        List<String> keys = List.of("inner.executable=inner", "inner.scope=devcontainer");
        this.fixture.pin(this.fixture.archiveSha256(), this.tool("inner", "inner-linux", executable, keys));
        InstallerRun run = this.fixture.run(RUN, "sh", "-c", "inner || echo absent");
        boolean inside = Files.exists(MARKER);
        assertAll(
            () -> assertEquals(0, run.status(), run.error()),
            () -> assertEquals(inside ? "inner\n" : "absent\n", run.output()),
            () -> assertEquals(inside, Files.exists(this.fixture.toolchain().resolve("inner"))),
            () -> assertEquals(inside ? BOTH_DOWNLOADED : 1, this.fixture.server().requests())
        );
    }

    @Test
    void installsAndActivatesOnlyTheToolsNamed() {
        byte[] executable = "#!/bin/sh\necho \"single $*\"\n".getBytes(UTF_8);
        this.fixture.server().serve("/dist/single-linux", executable);
        List<String> keys = List.of("single.executable=single");
        this.fixture.pin(this.fixture.archiveSha256(), this.tool("single", "single-linux", executable, keys));
        InstallerRun named = this.fixture.shell(
            "eval \"$(sh '" + this.fixture.installer() + "' env single)\" && single called && (kit || echo absent)"
        );
        int downloaded = this.fixture.server().requests();
        InstallerRun whole = this.fixture.run(RUN, "kit", "after");
        assertAll(
            () -> assertEquals("single called\nabsent\n", named.output(), named.error()),
            () -> assertEquals(1, downloaded, "only the tool named is downloaded"),
            () -> assertEquals("kit after\n", whole.output(), "a later installation adds the rest"),
            () -> assertEquals(BOTH_DOWNLOADED, this.fixture.server().requests())
        );
    }

    @Test
    void refusesANamedToolItWouldNotInstall() {
        byte[] executable = "#!/bin/sh\n".getBytes(UTF_8);
        List<String> keys = List.of("base.executable=base", "base.scope=image");
        this.fixture.pin(this.fixture.archiveSha256(), this.tool("base", "base-linux", executable, keys));
        InstallerRun scoped = this.fixture.run("install", "kit", "base");
        InstallerRun unknown = this.fixture.run("env", "k.t");
        assertAll(
            () -> assertEquals(FAILURE, scoped.status()),
            () -> assertTrue(scoped.error().contains("scopes base to image"), scoped.error()),
            () -> assertEquals(FAILURE, unknown.status()),
            () -> assertTrue(unknown.error().contains("pins no tool named k.t"), unknown.error()),
            () -> assertEquals("", unknown.output()),
            () -> assertEquals(0, this.fixture.server().requests())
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

    // The manifest lines of a tool served from the fixture's base under the given name, followed by its own keys.
    private List<String> tool(String name, String served, byte[] download, List<String> keys) {
        List<String> common = List.of(
            name + ".version=1.0.0",
            name + ".license=MIT",
            name + ".base=" + this.fixture.server().uri("/dist/"),
            name + ".archive=" + served,
            name + ".sha256=" + ArchiveServer.sha256(download)
        );
        return Stream.concat(common.stream(), keys.stream()).toList();
    }
}

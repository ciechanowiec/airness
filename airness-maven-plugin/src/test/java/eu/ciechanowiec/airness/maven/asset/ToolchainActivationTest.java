package eu.ciechanowiec.airness.maven.asset;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import lombok.SneakyThrows;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The installer the toolchain manifest ships with runs a command with the tools it installed, or prints the
 * settings that let a shell run them, putting each tool on the path and naming its home where the tool reads one.
 */
class ToolchainActivationTest {

    private static final int FAILURE = 1;
    private static final int USAGE = 2;
    private static final int PASSED_THROUGH = 7;

    private final ToolchainFixture fixture;

    ToolchainActivationTest(@TempDir Path workspace) {
        this.fixture = new ToolchainFixture(workspace);
    }

    @AfterEach
    void tearDown() {
        this.fixture.close();
    }

    @Test
    void runsACommandWithTheToolsItInstalled() {
        InstallerRun run = this.fixture.run("run", "kit", "first", "second");
        assertAll(
            () -> assertEquals(0, run.status(), run.error()),
            () -> assertEquals("kit first second\n", run.output()),
            () -> assertTrue(run.error().startsWith("Downloading kit 1.0.0 from "), run.error())
        );
    }

    @Test
    void passesTheCommandsExitStatusThrough() {
        InstallerRun run = this.fixture.run("run", "sh", "-c", "exit " + PASSED_THROUGH);
        assertEquals(PASSED_THROUGH, run.status(), run.error());
    }

    @Test
    void printsSettingsAShellActivatesTheToolchainWith() {
        InstallerRun run = this.fixture.run("env");
        InstallerRun activated = this.fixture.shell(
            "eval \"$(sh '" + this.fixture.installer() + "' env)\" && kit activated && printf '%s' \"${KIT_HOME}\""
        );
        Path tool = this.fixture.toolchain().resolve("kit/home");
        assertAll(
            () -> assertEquals(0, run.status(), run.error()),
            () -> assertTrue(run.output().startsWith("export KIT_HOME='"), run.output()),
            () -> assertEquals(0, activated.status(), activated.error()),
            () -> assertEquals("kit activated\n" + tool, activated.output())
        );
    }

    @Test
    @SneakyThrows
    void refusesAVariableNameAShellCouldNotSet() {
        Path manifest = this.fixture.manifest();
        Files.writeString(manifest, Files.readString(manifest).replace("KIT_HOME", "KIT-HOME"));
        InstallerRun run = this.fixture.run("env");
        assertAll(
            () -> assertEquals(FAILURE, run.status()),
            () -> assertTrue(run.error().contains("names KIT-HOME as kit.variable"), run.error()),
            () -> assertEquals("", run.output())
        );
    }

    @Test
    void namesItsCommandsWhenGivenNone() {
        InstallerRun none = this.fixture.run();
        InstallerRun bare = this.fixture.run("run");
        assertAll(
            () -> assertEquals(USAGE, none.status()),
            () -> assertEquals(USAGE, bare.status()),
            () -> assertTrue(
                none.error().startsWith("Usage: sh .airness/toolchain.sh install [<tool>...] | env [<tool>...] | run")
            )
        );
    }
}

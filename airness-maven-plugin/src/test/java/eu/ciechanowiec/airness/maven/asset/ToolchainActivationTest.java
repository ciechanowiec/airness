package eu.ciechanowiec.airness.maven.asset;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.maven.asset.ToolchainFixture.Run;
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
        Run run = this.fixture.run("run", "kit", "first", "second");
        assertAll(
            () -> assertEquals(0, run.status(), run.error()),
            () -> assertEquals("kit first second\n", run.output()),
            () -> assertTrue(run.error().startsWith("Installing kit 1.0.0 from "), run.error())
        );
    }

    @Test
    void passesTheCommandsExitStatusThrough() {
        Run run = this.fixture.run("run", "sh", "-c", "exit " + PASSED_THROUGH);
        assertEquals(PASSED_THROUGH, run.status(), run.error());
    }

    @Test
    void printsSettingsAShellActivatesTheToolchainWith() {
        Run run = this.fixture.run("env");
        Run activated = this.fixture.shell(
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
        Run run = this.fixture.run("env");
        assertAll(
            () -> assertEquals(FAILURE, run.status()),
            () -> assertTrue(run.error().contains("names KIT-HOME as kit.variable"), run.error()),
            () -> assertEquals("", run.output())
        );
    }

    @Test
    void namesItsCommandsWhenGivenNone() {
        Run none = this.fixture.run();
        Run bare = this.fixture.run("run");
        assertAll(
            () -> assertEquals(USAGE, none.status()),
            () -> assertEquals(USAGE, bare.status()),
            () -> assertTrue(none.error().startsWith("Usage: sh .airness/toolchain.sh install | env | run"))
        );
    }
}

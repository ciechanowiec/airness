package eu.ciechanowiec.airness.it.scanners;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("scanners")
@ResourceLock("scanners")
class ShellCheckTest {

    @Test
    void aSupportedShellScriptPassesTheInstalledGoal() {
        assertEquals(0, Run.CLEAN.status(), Run.CLEAN::toString);
    }

    // The consumer's own script, the managed toolchain installer, .airness/toolchain.sh, and the managed scripts of
    // the dev container, .devcontainer/build.sh, .devcontainer/start-docker.sh and .devcontainer/ci-start.sh.
    @Test
    void theShellReportNamesItsSelectedInputCount() {
        assertTrue(Run.CLEAN.matches("ShellCheck: 5 script"), Run.CLEAN::toString);
    }

    @Test
    void anUnsafeExpansionFailsEnforcement() {
        assertEquals(1, Run.FAILURE.status(), Run.FAILURE::toString);
    }

    @Test
    void theActualShellCheckRuleIsReportedAtThePathOfTheScriptInTheRepository() {
        assertTrue(Run.FAILURE.matches("(^|\\s)run[.]sh:\\d+ SC2086"), Run.FAILURE::toString);
    }

    @Test
    void sourceRedirectionFailsEvenInReportOnlyMode() {
        assertEquals(1, Run.HINT.status(), Run.HINT::toString);
    }

    @Test
    void sourceRedirectionNamesTheActualImportRequirement() {
        assertTrue(Run.HINT.matches("actual repository import"), Run.HINT::toString);
    }

    /**
     * The ShellCheck builds of the scanner consumer.
     */
    private static final class Run {

        private static final Execution CLEAN = ScannerFixtures.execution("shell_clean");
        private static final Execution FAILURE = ScannerFixtures.execution("shell_failure");
        private static final Execution HINT = ScannerFixtures.execution("shell_hint");
    }
}

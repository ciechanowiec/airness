package eu.ciechanowiec.airness.it.scanners;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("scanners")
@ResourceLock("scanners")
class ScannerLifecycleTest {

    private static final String QODANA = "qodana \\(airness-qodana\\)";

    private static final String UNSAFE = """
        #!/bin/sh
        value="two words"
        echo $value
        """;

    private static final String READY = """
        #!/bin/sh
        printf "%s\\n" ready
        """;

    private static final String ROOT_CONTAINER = """
        FROM alpine:3.22
        USER root
        """;

    @Test
    void inheritedExtendedExecutionRejectsShellDefects() {
        assertEquals(1, Run.SHELL.status(), Run.SHELL::toString);
    }

    @Test
    void theShellGoalIsBoundInTheParent() {
        assertTrue(Run.SHELL.matches("shellcheck \\(airness-shell-and-iac\\)"), Run.SHELL::toString);
    }

    @Test
    void shellDefectsStopBeforeQodana() {
        assertFalse(Run.SHELL.matches(QODANA), Run.SHELL::toString);
    }

    @Test
    void inheritedExtendedExecutionRejectsIacDefects() {
        assertEquals(1, Run.CHECKOV.status(), Run.CHECKOV::toString);
    }

    @Test
    void theIacGoalIsBoundInTheParent() {
        assertTrue(Run.CHECKOV.matches("checkov \\(airness-shell-and-iac\\)"), Run.CHECKOV::toString);
    }

    @Test
    void iacDefectsStopBeforeQodana() {
        assertFalse(Run.CHECKOV.matches(QODANA), Run.CHECKOV::toString);
    }

    /**
     * The Extended builds of a consumer whose script, then whose container definition, carries a defect, run once,
     * in that order, when the first test reaches them.
     */
    private static final class Run {

        private static final Consumer CONSUMER = Consumer.copy("scanner-lifecycle").write("run.sh", UNSAFE);
        private static final Execution SHELL = discarded(
            CONSUMER.maven("shell_bound", "clean", "verify", "-Pextended")
        );
        private static final Execution CHECKOV = discarded(
            CONSUMER.write("run.sh", READY).write("Dockerfile", ROOT_CONTAINER)
                .maven("checkov_bound", "clean", "verify", "-Pextended")
        );

        private static Execution discarded(Execution execution) {
            ScannerEvidence.discard(execution);
            return execution;
        }
    }
}

package eu.ciechanowiec.airness.it.maven;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Execution;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("maven")
@ResourceLock("maven")
class LifecycleOrderTest {

    private static final String TESTS = "--- surefire:[^ ]+:test ";
    private static final String TREE_VERIFY = "--- airness:[^ ]+:tree-verify [(]airness-governance[)]";

    @Test
    void theSourceChecksReportBeforeTheTestsRun() {
        Execution run = MavenConsumerFixtures.lifecycle();
        assertTrue(run.before("--- airness:[^ ]+:typography [(]airness-governance-sources[)]", TESTS), run::toString);
    }

    @Test
    void theLastSourceCheckStillPrecedesTheTests() {
        Execution run = MavenConsumerFixtures.lifecycle();
        assertTrue(run.before("--- airness:[^ ]+:message-parity [(]airness-java-sources[)]", TESTS), run::toString);
    }

    @Test
    void checkstyleReportsBeforeTheTestsRun() {
        Execution run = MavenConsumerFixtures.lifecycle();
        assertTrue(run.before("--- checkstyle:[^ ]+:check ", TESTS), run::toString);
    }

    @Test
    void theHeavierAnalyzersStillReportAfterTheTests() {
        Execution run = MavenConsumerFixtures.lifecycle();
        assertTrue(run.before(TESTS, "--- pmd:[^ ]+:check "), run::toString);
    }

    @Test
    void theTreeCheckReadsWhatTheTestsAndAnalyzersWrote() {
        Execution run = MavenConsumerFixtures.lifecycle();
        assertTrue(run.before(TESTS, TREE_VERIFY), run::toString);
    }

    @Test
    void moduleCompletionFollowsTheTreeCheckTheLastOfVerify() {
        Execution run = MavenConsumerFixtures.lifecycle();
        assertTrue(
            run.before(TREE_VERIFY, "--- airness:[^ ]+:module-complete [(]airness-module-complete[)]"), run::toString
        );
    }

    @Test
    void closingRunsOnceEveryModuleHasCompleted() {
        Execution run = MavenConsumerFixtures.lifecycle();
        assertEquals(1, run.count("Every module of this build is complete; closing runs here"), run::toString);
    }

    @Test
    void closingWeighsTheWholeRepositoryAgainstOneSuppressionCeiling() {
        Execution run = MavenConsumerFixtures.lifecycle();
        assertTrue(run.matches("Suppressions in force: 0 of 5 allowed"), run::toString);
    }

    @Test
    void defaultVerificationProducesNoReportPair() {
        Execution run = MavenConsumerFixtures.lifecycle();
        Path compliance = MavenConsumerFixtures.consumer().directory().resolve("target/compliance");
        assertFalse(Files.exists(compliance), run::toString);
    }
}

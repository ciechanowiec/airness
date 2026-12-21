package eu.ciechanowiec.airness.it.analysis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("analysis")
@ResourceLock("analysis")
class AnalysisBatchReportOnlyTest {

    private static final String CHECKSTYLE = "checkstyle";

    @Test
    void analyzerFindingsDoNotStopCompatibleGoals() {
        assertEquals(0, Run.REPORT_ONLY.status(), Run.REPORT_ONLY::toString);
    }

    @Test
    void theCheckstyleGoalActuallyExecuted() {
        assertTrue(Run.REPORT_ONLY.matches("checkstyle:[^:]+:check"), Run.REPORT_ONLY::toString);
    }

    @Test
    void thePmdGoalActuallyExecuted() {
        assertTrue(Run.REPORT_ONLY.matches("pmd:[^:]+:check"), Run.REPORT_ONLY::toString);
    }

    @Test
    void reportOnlyStillExecutesCpdAfterPmdFindings() {
        assertTrue(Run.REPORT_ONLY.matches("pmd:[^:]+:cpd-check"), Run.REPORT_ONLY::toString);
    }

    @Test
    void theRepresentativeFindingStaysVisibleAtItsFile() {
        assertTrue(
            Run.REPORT_ONLY.findings().has(
                CHECKSTYLE, "src/main/java/org/sample/InferredLocal.java:7", "Write the type"
            ),
            Run.REPORT_ONLY.findings()::toString
        );
    }

    @Test
    void theCleanControlStaysFreeOfTheRepresentativeRule() {
        assertTrue(
            Run.REPORT_ONLY.findings().lacks(CHECKSTYLE, "src/main/java/org/sample/Example.java", "Write the type"),
            Run.REPORT_ONLY.findings()::toString
        );
    }

    @Test
    void theRepresentativeRuleIdStaysVisibleAtItsFile() {
        assertTrue(
            Run.REPORT_ONLY.findings().has(
                "pmd", "src/main/java/org/sample/BlankJustification.java:6", "^JustificationNeedsText "
            ),
            Run.REPORT_ONLY.findings()::toString
        );
    }

    @Test
    void theDuplicatedPairStaysVisible() {
        assertTrue(
            Run.REPORT_ONLY.findings().has("cpd", "src/main/java/org/sample/FirstScorer.java", "SecondScorer[.]java"),
            Run.REPORT_ONLY.findings()::toString
        );
    }

    @Test
    void aDistantLocalFailsThePackagedDistanceCheck() {
        assertTrue(
            Run.REPORT_ONLY.findings().has(
                CHECKSTYLE, "src/main/java/org/sample/Reading.java:9", "^VariableDeclarationUsageDistance .*remembered"
            ),
            Run.REPORT_ONLY.findings()::toString
        );
    }

    @Test
    void theDistanceDiagnosticNeverRecommendsFinal() {
        assertFalse(Run.REPORT_ONLY.matches("making that variable final"), Run.REPORT_ONLY::toString);
    }

    @Test
    void aDetachedChainedDotFailsPackagedCheckstyle() {
        assertTrue(
            Run.REPORT_ONLY.findings().has(
                CHECKSTYLE, "src/main/java/org/sample/JoinedValues.java:14", "^AirnessDetachedChainDot .*Join this dot"
            ),
            Run.REPORT_ONLY.findings()::toString
        );
    }

    @Test
    void anAirnessRuleReportsOnTestSourcesToo() {
        assertTrue(
            Run.REPORT_ONLY.findings().has(
                CHECKSTYLE, "src/test/java/org/sample/RatioTest.java:11", "floating-point literal suffix in upper case"
            ),
            Run.REPORT_ONLY.findings()::toString
        );
    }

    @Test
    void thePlainParentKeepsTheFinalityRuleForARepository() {
        assertTrue(
            Run.REPORT_ONLY.findings().has(
                CHECKSTYLE, "src/main/java/org/sample/Catalogue.java:8", "^RequireFinalClass "
            ),
            Run.REPORT_ONLY.findings()::toString
        );
    }

    /**
     * The build every test reads, run once, when the first test reaches it.
     */
    private static final class Run {

        private static final Execution REPORT_ONLY = AnalysisBatchFixtures.batch().maven(
            "analysis_batch", "checkstyle:check", "pmd:check", "pmd:cpd-check", "-Dairness.enforce=false"
        );
    }
}

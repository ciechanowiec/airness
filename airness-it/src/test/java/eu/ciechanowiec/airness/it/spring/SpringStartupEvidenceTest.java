package eu.ciechanowiec.airness.it.spring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("spring")
@ResourceLock("spring")
class SpringStartupEvidenceTest {

    private static final String NOT_STARTED = "Spring application context not started by this build";

    @Test
    void unitTestsAloneDoNotProveApplicationStartup() {
        assertEquals(1, Run.UNIT_MISSING.status(), Run.UNIT_MISSING::toString);
    }

    @Test
    void theMissingCurrentRunStartupEvidenceIsExplicit() {
        assertTrue(Run.UNIT_MISSING.matches(NOT_STARTED), Run.UNIT_MISSING::toString);
    }

    @Test
    void missingStartupEvidenceRemainsVisibleInReportOnlyMode() {
        assertEquals(0, Run.MISSING_REPORT_ONLY.status(), Run.MISSING_REPORT_ONLY::toString);
    }

    @Test
    void reportOnlyStillNamesTheMissingCurrentRunEvidence() {
        assertTrue(Run.MISSING_REPORT_ONLY.matches(NOT_STARTED), Run.MISSING_REPORT_ONLY::toString);
    }

    @Test
    void aConformingSpringBootApplicationVerifies() {
        assertEquals(0, Run.VERIFY.status(), Run.VERIFY::toString);
    }

    @Test
    void theConformingLifecycleReachesABuildVerdict() {
        assertTrue(Run.VERIFY.matches("BUILD SUCCESS"), Run.VERIFY::toString);
    }

    @Test
    void everyClassOfTheApplicationIsReachedFromWhatProductionStarts() {
        assertTrue(
            Run.VERIFY.matches("airness:[^ ]+:unused-classes [(]airness-unused-classes[)]"),
            Run.VERIFY::toString
        );
    }

    @Test
    void aSpringTypeOnlyATestNamesIsNotReportedAsTestOnly() {
        assertFalse(Run.VERIFY.matches("Non-test scoped test only dependencies found"), Run.VERIFY::toString);
    }

    // The model goal is bound rather than invoked, and this is the one consumer here that runs a whole lifecycle.
    @Test
    void theModelGoalRunsFromItsValidateBindingRatherThanFromACommandLine() {
        assertTrue(Run.VERIFY.matches("airness-spring-model"), Run.VERIFY::toString);
    }

    @Test
    void aComposedContextTestRecordsTheProductionApplicationSource() {
        assertTrue(
            Run.VERIFIED.fileMatches("target/airness/spring-context.evidence", "^org.sample.Application$"),
            "the ready production application left no exact runtime evidence"
        );
    }

    /**
     * The builds of the spring consumer every test reads, run once, when the first test reaches them.
     */
    private static final class Run {

        private static final Execution UNIT_MISSING = SpringBuildFixtures.execution("spring_unit_missing");
        private static final Execution MISSING_REPORT_ONLY = SpringBuildFixtures.execution(
            "spring_missing_report_only"
        );
        private static final Execution VERIFY = SpringBuildFixtures.execution("spring_verify");
        private static final Consumer VERIFIED = SpringBuildFixtures.verified();
    }
}

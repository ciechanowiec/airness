package eu.ciechanowiec.airness.it.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

// A production module whose build ran no test has no coverage evidence of its own build, which report-only mode
// still names.
@Tag("repository")
@ResourceLock("repository")
class CoverageCurrentBuildTest {

    private static final String MISSING_EVIDENCE = "Missing current-build JaCoCo evidence";

    @Test
    void aProductionModuleWithNoCurrentTestEvidenceFails() {
        assertEquals(1, Run.MISSING.status(), Run.MISSING::toString);
    }

    @Test
    void theCurrentBuildEvidenceFailureIsExplicit() {
        assertTrue(Run.MISSING.matches(MISSING_EVIDENCE), Run.MISSING::toString);
    }

    @Test
    void missingCurrentEvidenceRemainsVisibleInReportOnlyMode() {
        assertEquals(0, Run.REPORT_ONLY.status(), Run.REPORT_ONLY::toString);
    }

    @Test
    void reportOnlyDoesNotHideTheCurrentBuildFinding() {
        assertTrue(Run.REPORT_ONLY.matches(MISSING_EVIDENCE), Run.REPORT_ONLY::toString);
    }

    /**
     * The builds every test reads, run once and in this order when the first test reaches them.
     */
    private static final class Run {

        private static final Consumer CONSUMER = Consumer.copy("coverage-current-build").delete(
            "src/test/java/org/sample/ExampleTest.java"
        );
        private static final Execution MISSING = CONSUMER.maven("coverage_missing", "clean", "verify");
        private static final Execution REPORT_ONLY = CONSUMER.maven(
            "coverage_report_only", "clean", "verify", "-Dairness.enforce=false"
        );
    }
}

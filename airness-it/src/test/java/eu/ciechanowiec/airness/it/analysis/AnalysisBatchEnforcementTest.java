package eu.ciechanowiec.airness.it.analysis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("analysis")
@ResourceLock("analysis")
class AnalysisBatchEnforcementTest {

    @Test
    void theBatchedPackagedFindingsFailEnforcement() {
        assertEquals(1, Run.ENFORCEMENT.status(), Run.ENFORCEMENT::toString);
    }

    @Test
    void enforcementNamesTheExactFixture() {
        assertTrue(Run.ENFORCEMENT.matches("InferredLocal[.]java:.*Write the type"), Run.ENFORCEMENT::toString);
    }

    @Test
    void enforcementNamesTheDistantLocal() {
        assertTrue(
            Run.ENFORCEMENT.matches("Reading[.]java:.*VariableDeclarationUsageDistance"),
            Run.ENFORCEMENT::toString
        );
    }

    @Test
    void enforcementNamesTheDetachedDot() {
        assertTrue(Run.ENFORCEMENT.matches("JoinedValues[.]java:.*AirnessDetachedChainDot"), Run.ENFORCEMENT::toString);
    }

    @Test
    void enforcementNamesTheTestSourceFinding() {
        assertTrue(
            Run.ENFORCEMENT.matches("RatioTest[.]java:.*floating-point literal suffix in upper case"),
            Run.ENFORCEMENT::toString
        );
    }

    @Test
    void enforcementNamesThePlainParentRepository() {
        assertTrue(Run.ENFORCEMENT.matches("Catalogue[.]java:.*RequireFinalClass"), Run.ENFORCEMENT::toString);
    }

    /**
     * The build every test reads, Checkstyle alone and enforcing, run once, when the first test reaches it.
     */
    private static final class Run {

        private static final Execution ENFORCEMENT = AnalysisBatchFixtures.batch().maven(
            "analysis_batch_enforced", "checkstyle:check"
        );
    }
}

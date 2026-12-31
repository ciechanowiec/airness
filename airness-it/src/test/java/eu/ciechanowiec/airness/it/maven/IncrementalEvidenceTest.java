package eu.ciechanowiec.airness.it.maven;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

/**
 * Both phases first cover the unchanged production class, and the next invocation deliberately loses one branch.
 */
@Tag("maven")
@ResourceLock("maven")
class IncrementalEvidenceTest {

    @Test
    void anOldCoveredBranchCannotSatisfyTheNextInvocation() {
        Execution run = ManagedPluginFixtures.missingBranch();
        assertEquals(1, run.status(), run::toString);
    }

    @Test
    void theUncoveredProductionBranchFailsItsFloor() {
        Execution run = ManagedPluginFixtures.missingBranch();
        assertTrue(
            run.matches("Rule violated for class org[.]sample[.]Decision: branches covered ratio"), run::toString
        );
    }

    @Test
    void oldSpringStartupAndSecurityEvidenceIsClearedBeforeTests() {
        Execution run = ManagedPluginFixtures.missingBranch();
        assertTrue(ManagedPluginFixtures.staleEvidenceCleared(), run::toString);
    }

    @Test
    void bothTestPhasesStillCombineWithinTheNewInvocation() {
        Execution run = ManagedPluginFixtures.combined();
        assertEquals(0, run.status(), run::toString);
    }

    @Test
    void evidenceIsPreparedBeforeSurefire() {
        Execution run = ManagedPluginFixtures.combined();
        assertTrue(run.before("airness:[^ ]+:prepare-test-evidence ", "surefire:[^ ]+:test "), run::toString);
    }

    @Test
    void restoredUnitAndIntegrationCoverageContainsBothBranches() {
        ManagedPluginOutputs outputs = ManagedPluginFixtures.combinedOutputs();
        outputs.assertBothBranchesCovered();
        outputs.assertOneIntegrationTestPassed();
    }
}

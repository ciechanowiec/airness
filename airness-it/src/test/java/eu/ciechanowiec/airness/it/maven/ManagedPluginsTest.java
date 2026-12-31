package eu.ciechanowiec.airness.it.maven;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("maven")
@ResourceLock("maven")
class ManagedPluginsTest {

    private static final String INTEGRATION = "failsafe:[^ ]+:integration-test ";

    @Test
    void inheritedOptionalPluginsVerifyWithNativeItSkippingRefused() {
        Execution run = ManagedPluginFixtures.optionalPlugins();
        assertEquals(0, run.status(), run::toString);
    }

    @Test
    void theIntegrationVerificationGoalIsInherited() {
        Execution run = ManagedPluginFixtures.optionalPlugins();
        assertTrue(run.matches("failsafe:[^ ]+:verify [(]airness-integration-verify[)]"), run::toString);
    }

    @Test
    void integrationTestsContributeBeforeTheCoverageReport() {
        Execution run = ManagedPluginFixtures.optionalPlugins();
        assertTrue(run.before(INTEGRATION, "jacoco:[^ ]+:report "), run::toString);
    }

    @Test
    void integrationTestsRunBeforeTheFinalTreeCheck() {
        Execution run = ManagedPluginFixtures.optionalPlugins();
        assertTrue(run.before(INTEGRATION, "airness:[^ ]+:tree-verify "), run::toString);
    }

    @Test
    void bothTestPhasesCoverTheBranchAndTheAssembledJarHoldsTheAdditionalResource() {
        ManagedPluginOutputs outputs = ManagedPluginFixtures.optionalPluginsOutputs();
        outputs.assertBothBranchesCovered();
        outputs.assertOneIntegrationTestPassed();
        outputs.assertDistributesTheAdditionalResource();
    }
}

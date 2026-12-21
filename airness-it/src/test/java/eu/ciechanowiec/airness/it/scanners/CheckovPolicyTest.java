package eu.ciechanowiec.airness.it.scanners;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("scanners")
@ResourceLock("scanners")
class CheckovPolicyTest {

    @Test
    void aCliContainerNeedsNoHealthEndpoint() {
        assertEquals(0, Run.CLEAN.status(), Run.CLEAN::toString);
    }

    @Test
    void applicationYamlIsNotParsedAsCloudFormation() {
        assertFalse(Run.CLEAN.matches("Invalid infrastructure"), Run.CLEAN::toString);
    }

    @Test
    void theInstalledCheckovPolicyRejectsARootRuntime() {
        assertEquals(1, Run.FAILURE.status(), Run.FAILURE::toString);
    }

    @Test
    void theCheckovRuleIsActionable() {
        assertTrue(Run.FAILURE.matches("CKV_DOCKER_8"), Run.FAILURE::toString);
    }

    @Test
    void aNativePolicyOverrideCannotCreateAPass() {
        assertEquals(1, Run.OVERRIDE.status(), Run.OVERRIDE::toString);
    }

    @Test
    void theOverrideRefusalExplainsOwnership() {
        assertTrue(Run.OVERRIDE.matches("configuration belongs to Airness"), Run.OVERRIDE::toString);
    }

    /**
     * The Checkov builds of the scanner consumer's container definition.
     */
    private static final class Run {

        private static final Execution CLEAN = ScannerFixtures.execution("checkov_clean");
        private static final Execution FAILURE = ScannerFixtures.execution("checkov_failure");
        private static final Execution OVERRIDE = ScannerFixtures.execution("checkov_override");
    }
}

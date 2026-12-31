package eu.ciechanowiec.airness.it.scanners;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

// What the tests of an OpenTofu configuration must prove, held to a consumer whose tests OpenTofu itself passes.
@Tag("scanners")
@ResourceLock("scanners")
class OpenTofuDutiesTest {

    @Test
    void aRootModuleNoTestPlansWholeFails() {
        assertEquals(1, Run.UNPROVEN.status(), Run.UNPROVEN::toString);
        assertTrue(Run.UNPROVEN.matches("infra/live: no test plans this root module whole"), Run.UNPROVEN::toString);
    }

    @Test
    void aConditionNoTestBreaksIsNamed() {
        assertTrue(
            Run.UNPROVEN.matches("infra/live/main.tf:4: no test makes the validation of var.size fail"),
            Run.UNPROVEN::toString
        );
    }

    @Test
    void aRunThatChecksNothingIsNamed() {
        assertTrue(
            Run.UNPROVEN.matches("infra/live/live.tftest.hcl:1: the run idle proves nothing"), Run.UNPROVEN::toString
        );
    }

    @Test
    void aCommittedValueTheConfigurationRefusesFails() {
        assertEquals(1, Run.REFUSED_VALUE.status(), Run.REFUSED_VALUE::toString);
        assertTrue(
            Run.REFUSED_VALUE.matches("infra/live/main.tf:1: error: Invalid value for variable: Too large"),
            Run.REFUSED_VALUE::toString
        );
    }

    @Test
    void aRootModulePlannedWholeWhoseConditionATestBreaksPasses() {
        assertEquals(0, Run.PROVEN.status(), Run.PROVEN::toString);
    }

    /**
     * The OpenTofu builds of a root module with a variable that refuses a large value.
     */
    private static final class Run {

        private static final Execution UNPROVEN = ScannerFixtures.execution("opentofu_unproven");
        private static final Execution REFUSED_VALUE = ScannerFixtures.execution("opentofu_refused_value");
        private static final Execution PROVEN = ScannerFixtures.execution("opentofu_proven");
    }
}

package eu.ciechanowiec.airness.it.scanners;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("scanners")
@ResourceLock("scanners")
class OpenTofuTest {

    @Test
    void aFormattedValidRootModulePasses() {
        assertEquals(0, Run.CLEAN.status(), Run.CLEAN::toString);
    }

    @Test
    void theRootModuleIsFound() {
        assertTrue(Run.CLEAN.matches("OpenTofu: 1 root module"), Run.CLEAN::toString);
    }

    @Test
    void theTestsOfARootModuleAndOfTheModuleItCallsPass() {
        assertEquals(0, Run.TESTED.status(), Run.TESTED::toString);
    }

    @Test
    void everyModuleWithTestsIsFound() {
        assertTrue(Run.TESTED.matches("OpenTofu: 1 root module[(]s[)], 2 with tests"), Run.TESTED::toString);
    }

    @Test
    void aFailedAssertionFails() {
        assertEquals(1, Run.FAILED.status(), Run.FAILED::toString);
    }

    @Test
    void theFailedAssertionNamesItsLine() {
        assertTrue(
            Run.FAILED.matches("infra/size/size.tftest.hcl:5: error: Test assertion failed: not doubled"),
            Run.FAILED::toString
        );
    }

    @Test
    void theVersionRangeOpenTofuIgnoresIsRefused() {
        assertTrue(
            Run.FAILED.matches("infra/live/main.tf: OpenTofu ignores required_version"), Run.FAILED::toString
        );
    }

    @Test
    void anUnformattedFileFails() {
        assertEquals(1, Run.FORMAT.status(), Run.FORMAT::toString);
    }

    @Test
    void theUnformattedFileIsNamed() {
        assertTrue(Run.FORMAT.matches("infra/live/main.tf: not in the canonical"), Run.FORMAT::toString);
    }

    @Test
    void anInvalidReferenceFailsValidation() {
        assertEquals(1, Run.INVALID.status(), Run.INVALID::toString);
    }

    @Test
    void theValidationErrorNamesItsLine() {
        assertTrue(
            Run.INVALID.matches("infra/live/main.tf:2: error: Reference to undeclared input variable"),
            Run.INVALID::toString
        );
    }

    @Test
    void aTofuFileFails() {
        assertEquals(1, Run.TOFU.status(), Run.TOFU::toString);
    }

    @Test
    void theTofuFileIsNamed() {
        assertTrue(Run.TOFU.matches("infra/live/other.tofu: a .tofu file"), Run.TOFU::toString);
    }

    @Test
    void aProviderWithoutACommittedLockFileFails() {
        assertEquals(1, Run.UNLOCKED.status(), Run.UNLOCKED::toString);
    }

    @Test
    void theReadOnlyLockIsWhatRefuses() {
        assertTrue(Run.UNLOCKED.matches("infra/live: Provider dependency changes detected"), Run.UNLOCKED::toString);
    }

    @Test
    void aProviderPinnedByTheCommittedLockFileInitializesAndValidates() {
        assertEquals(0, Run.LOCKED.status(), Run.LOCKED::toString);
    }

    @Test
    void aTestThatTargetsAResourceOfAMockedProviderPasses() {
        assertEquals(0, Run.TARGETED.status(), Run.TARGETED::toString);
    }

    @Test
    void theModuleOfTheTargetedTestIsFound() {
        assertTrue(Run.TARGETED.matches("OpenTofu: 1 root module[(]s[)], 1 with tests"), Run.TARGETED::toString);
    }

    @Test
    void theTerraformRegistryIsRefused() {
        assertEquals(1, Run.REGISTRY.status(), Run.REGISTRY::toString);
    }

    @Test
    void theRefusalNamesTheFile() {
        assertTrue(Run.REGISTRY.matches("infra/live/main.tf: names registry.terraform.io"), Run.REGISTRY::toString);
    }

    /**
     * The OpenTofu builds of the scanner consumer's root module.
     */
    private static final class Run {

        private static final Execution CLEAN = ScannerFixtures.execution("opentofu_clean");
        private static final Execution TESTED = ScannerFixtures.execution("opentofu_tested");
        private static final Execution FAILED = ScannerFixtures.execution("opentofu_failed");
        private static final Execution FORMAT = ScannerFixtures.execution("opentofu_format");
        private static final Execution INVALID = ScannerFixtures.execution("opentofu_invalid");
        private static final Execution TOFU = ScannerFixtures.execution("opentofu_tofu");
        private static final Execution UNLOCKED = ScannerFixtures.execution("opentofu_unlocked");
        private static final Execution LOCKED = ScannerFixtures.execution("opentofu_locked");
        private static final Execution TARGETED = ScannerFixtures.execution("opentofu_targeted");
        private static final Execution REGISTRY = ScannerFixtures.execution("opentofu_registry");
    }
}

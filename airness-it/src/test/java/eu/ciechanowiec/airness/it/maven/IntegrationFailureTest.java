package eu.ciechanowiec.airness.it.maven;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("maven")
@ResourceLock("maven")
class IntegrationFailureTest {

    @Test
    void aFailedIntegrationAssertionFailsVerification() {
        Execution run = ManagedPluginFixtures.integrationFailure();
        assertEquals(1, run.status(), run::toString);
    }

    @Test
    void theFailureReachesFailsafeVerification() {
        Execution run = ManagedPluginFixtures.integrationFailure();
        assertTrue(run.matches("There are test failures"), run::toString);
    }

    @Test
    void reportOnlyModeRetainsIntegrationFindings() {
        Execution run = ManagedPluginFixtures.integrationReportOnly();
        assertEquals(0, run.status(), run::toString);
    }

    @Test
    void reportOnlyKeepsTheFailedAssertionVisible() {
        Execution run = ManagedPluginFixtures.integrationReportOnly();
        assertTrue(run.matches("Failures: 1"), run::toString);
    }

    @Test
    void anOptedInModuleWithoutIntegrationTestsFails() {
        Execution run = ManagedPluginFixtures.integrationEmpty();
        assertEquals(1, run.status(), run::toString);
    }

    @Test
    void missingIntegrationTestsAreExplained() {
        Execution run = ManagedPluginFixtures.integrationEmpty();
        assertTrue(run.matches("No tests were executed"), run::toString);
    }
}

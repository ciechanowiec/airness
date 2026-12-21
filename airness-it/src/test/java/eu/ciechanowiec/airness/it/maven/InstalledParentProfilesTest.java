package eu.ciechanowiec.airness.it.maven;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("maven")
@ResourceLock("maven")
class InstalledParentProfilesTest {

    private static final String MISSING = "requested profiles \\[missing-profile\\].*do not exist";

    @Test
    void theInstalledParentAcceptsItsExtendedProfile() {
        Execution run = MavenConsumerFixtures.extendedProfile();
        assertEquals(0, run.status(), run::toString);
    }

    @Test
    void theInheritedProfileReachesPreflight() {
        Execution run = MavenConsumerFixtures.extendedProfile();
        assertTrue(run.matches("airness:[^ ]+:required-profiles \\(airness-preflight\\)"), run::toString);
    }

    @Test
    void extendedVerificationRefusesAnOfflineBuild() {
        Execution run = MavenConsumerFixtures.extendedOffline();
        assertEquals(1, run.status(), run::toString);
    }

    @Test
    void theOfflineRefusalNamesTheScanItProtects() {
        Execution run = MavenConsumerFixtures.extendedOffline();
        assertTrue(run.matches("offline, so Maven skips the vulnerability scan"), run::toString);
    }

    @Test
    void theDeclaredFormatProfileCanBeDeactivated() {
        Execution run = MavenConsumerFixtures.formatDeactivated();
        assertEquals(0, run.status(), run::toString);
    }

    @Test
    void aMissingActivationFailsInBypassModes() {
        Execution run = MavenConsumerFixtures.missingActivation();
        assertEquals(1, run.status(), run::toString);
    }

    @Test
    void theMissingActivationIsNamedPrecisely() {
        Execution run = MavenConsumerFixtures.missingActivation();
        assertTrue(run.matches(MISSING), run::toString);
    }

    @Test
    void aMissingDeactivationFailsInBypassModes() {
        Execution run = MavenConsumerFixtures.missingDeactivation();
        assertEquals(1, run.status(), run::toString);
    }

    @Test
    void theMissingDeactivationIsNamedPrecisely() {
        Execution run = MavenConsumerFixtures.missingDeactivation();
        assertTrue(run.matches(MISSING), run::toString);
    }
}

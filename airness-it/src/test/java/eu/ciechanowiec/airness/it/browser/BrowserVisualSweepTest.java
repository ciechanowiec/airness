package eu.ciechanowiec.airness.it.browser;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.ConsumerSteps;
import eu.ciechanowiec.airness.it.Execution;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

// The repaired visual pages, with the scaffold and delta-profile cases that share their fixture, in a domain of their
// own, so that this sweep, one of the longest cases of the suite, runs on a machine of its own in CI.
@Tag("browser-visual")
@ResourceLock("browser-visual")
class BrowserVisualSweepTest {

    @Test
    void explicitInitializationCreatesTheFullVerificationScaffold() {
        assertTrue(
            ConsumerSteps.anyLineMatches(Scaffold.INITIALIZED, "Pextended"), () -> "scaffold: " + Scaffold.INITIALIZED
        );
    }

    @Test
    void normalSynchronizationPreservesADeletedScaffold() {
        assertFalse(Scaffold.RECREATED, "the scaffold was recreated");
    }

    @Test
    void theProfileRequiresExtendedEvenInSkipMode() {
        assertEquals(1, Scaffold.DELTA_ALONE.status(), Scaffold.DELTA_ALONE::toString);
    }

    @Test
    void theRefusalGivesTheCompleteCommand() {
        assertTrue(Scaffold.DELTA_ALONE.matches("use mvn verify -Pextended,delta"), Scaffold.DELTA_ALONE::toString);
    }

    @Test
    void releaseValidationRefusesScopedVerification() {
        assertEquals(1, Scaffold.DELTA_RELEASE.status(), Scaffold.DELTA_RELEASE::toString);
    }

    @Test
    void releaseRequiresTheCompleteSweep() {
        assertTrue(Scaffold.DELTA_RELEASE.matches("remove the delta profile"), Scaffold.DELTA_RELEASE::toString);
    }

    @Test
    void repairedRealPagesPassTheChromiumSweep() {
        assertEquals(0, Sweep.RUN.status(), Sweep.RUN::toString);
    }

    @Test
    void browserSweepReportsAirnessSweep() {
        assertTrue(BrowserFixtures.reports(Sweep.RUN, "[airness-sweep]"), Sweep.RUN::toString);
    }

    // A scaffold is created only by initialization, remains editable, and stays deleted after normal sync.
    private static final class Scaffold {

        private static final String QUIET = "--quiet";
        private static final String WORKFLOW = ".github/workflows/verify-full.yml";
        private static final String SKIP_TESTS = "-DskipTests";

        private static final Consumer FIXTURE = BrowserFixtures.prepared("browser-visual")
            .prepare("browser_init", QUIET, "airness:assets-init");
        private static final Optional<String> INITIALIZED = FIXTURE.read(WORKFLOW);
        private static final Path RESYNCED = FIXTURE.delete(WORKFLOW)
            .prepare("browser_resync", QUIET, "airness:assets-sync")
            .directory();
        private static final boolean RECREATED = Files.exists(RESYNCED.resolve(WORKFLOW));
        private static final Execution DELTA_ALONE = FIXTURE.maven(
            "browser_delta_alone", "-Pdelta", SKIP_TESTS, "validate"
        );
        private static final Execution DELTA_RELEASE = FIXTURE.maven(
            "browser_delta_release", "-Pextended,delta,release", SKIP_TESTS, "validate"
        );
    }

    // Reading the scaffold's fixture initializes its holder whole, so the repaired pages replace the accessibility
    // page only once every scaffold and profile case has run.
    private static final class Sweep {

        private static final Execution RUN = BrowserFixtures.swept(
            BrowserFixtures.committed(
                BrowserFixtures.generated(Scaffold.FIXTURE, "create-visual-pages", "valid"), "repaired browser pages"
            ),
            "browser_valid"
        );
    }
}

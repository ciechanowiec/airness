package eu.ciechanowiec.airness.it.containers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("containers")
@ResourceLock("containers")
class ExtendedProfileTest {

    private static final String CHECKSTYLE = "--- checkstyle:[^ ]+:check ";
    private static final String PMD = "--- pmd:[^ ]+:check ";
    private static final String CPD = "--- pmd:[^ ]+:cpd-check ";

    @Test
    void aConsumerCompletesTheInstalledExtendedProfileInReportOnlyMode() {
        assertEquals(0, Run.EXTENDED.status(), Run.EXTENDED::toString);
    }

    @Test
    void everyRepositoryGovernanceGoalIsReached() {
        assertEquals(
            4,
            Run.EXTENDED.count(
                "airness:[^ ]+:(commit-history|commit-typography|linear-history|scan-secrets) "
                    + "\\(airness-governance-extended\\)"
            ),
            Run.EXTENDED::toString
        );
    }

    @Test
    void theRealSecretScannerRunsInTheProfile() {
        assertTrue(Run.EXTENDED.matches("commits scanned|no leaks found"), Run.EXTENDED::toString);
    }

    @Test
    void reportOnlyKeepsTheHistoryFindingVisible() {
        assertTrue(Run.EXTENDED.matches("Commits that break the policy"), Run.EXTENDED::toString);
    }

    @Test
    void checkstylePrecedesPmdInExtendedProfile() {
        assertTrue(Run.EXTENDED.before(CHECKSTYLE, PMD), Run.EXTENDED::toString);
    }

    @Test
    void pmdPrecedesCpdInExtendedProfile() {
        assertTrue(Run.EXTENDED.before(PMD, CPD), Run.EXTENDED::toString);
    }

    /**
     * The Extended build of a consumer whose last commit breaks the history policy, in report-only mode, run once,
     * when the first test reaches it.
     */
    private static final class Run {

        private static final Consumer CONSUMER = Consumer.copy("extended-profile")
            .git("commit", "--quiet", "--allow-empty", "--message", "wip");
        private static final Execution EXTENDED = CONSUMER.maven(
            "extended_profile", "clean", "verify", "-Pextended", "-Dairness.enforce=false"
        );
    }
}

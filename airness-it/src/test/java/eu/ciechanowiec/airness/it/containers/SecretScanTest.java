package eu.ciechanowiec.airness.it.containers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("containers")
@ResourceLock("containers")
class SecretScanTest {

    private static final String SCAN = "airness:scan-secrets";
    private static final String REPORT_ONLY = "-Dairness.enforce=false";
    private static final String COMMITTED = "committed-credential.txt";
    private static final String UNMERGED = "unmerged-credential.txt";

    // The key's markers are written in pieces, so no scanner of this clone reads the fixture as a key of its own.
    private static final String BEGIN = "-----BEGIN " + "OPENSSH PRIVATE " + "KEY-----";
    private static final String END = "-----END " + "OPENSSH PRIVATE " + "KEY-----";
    private static final String COMMITTED_KEY = BEGIN + "\nb3BlbnNzaC1rZXktdjEAAAAABG5vbmUAAAAEbm9uZQAAAAAAAAAB\n"
        + END + "\n";
    private static final String UNMERGED_KEY = BEGIN + "\nb3BlbnNzaC1rZXktdjEAAAAABG5vbmUAAAAEbm9uZQAAAAAAAAAC\n"
        + END + "\n";

    private static final String UNKNOWN_RULE = """

        [[allowlists]]
        description = "An exception scoped to a rule the scanner does not have"
        targetRules = ["no-such-rule"]
        regexTarget = "secret"
        regexes = [
            '''^never-matched$''',
        ]
        """;

    @Test
    void historyWideFindingsRemainReportable() {
        assertEquals(0, Run.HISTORY.status(), Run.HISTORY::toString);
    }

    @Test
    void theRemovedWorkingTreeValueIsStillFoundInHistoryAndAnUnreachedBranchIsNotRead() {
        assertTrue(Run.HISTORY.matches("leaks found: 1"), Run.HISTORY::toString);
    }

    @Test
    void theContainerReportsScanningCommits() {
        assertTrue(Run.HISTORY.matches("[0-9]+ commits scanned"), Run.HISTORY::toString);
    }

    @Test
    void reportOnlyModeStillFailsAScanTheScannerCouldNotRun() {
        assertEquals(1, Run.BROKEN.status(), Run.BROKEN::toString);
    }

    @Test
    void theBrokenScanIsReportedAsAFailureNotAsFindings() {
        assertTrue(Run.BROKEN.matches("failed operationally"), Run.BROKEN::toString);
    }

    @Test
    void theSecretScanRunsInALinkedWorktree() {
        assertEquals(0, Run.WORKTREE.status(), Run.WORKTREE::toString);
    }

    @Test
    void theSecretScanReadsTheHistoryTheCloneHolds() {
        assertTrue(Run.WORKTREE.matches("leaks found: 1"), Run.WORKTREE::toString);
    }

    @Test
    void gitInsideTheScannerFindsTheRepository() {
        assertFalse(Run.WORKTREE.matches("not a git repository"), Run.WORKTREE::toString);
    }

    /**
     * The secret scans every test reads, run once, when the first test reaches them: a consumer whose history holds
     * a credential its working tree no longer does, beside a branch it does not reach that holds another, then the
     * same history read from a worktree linked to that consumer, and a consumer whose scanner configuration names a
     * rule the scanner does not have.
     *
     * <p>A worktree made by {@code git worktree add} keeps its history in the main clone. Mounted alone, it handed
     * the scanner a pointer to nowhere, so the scan read no commit and reported a clean history.
     */
    private static final class Run {

        private static final Consumer HISTORY_CONSUMER = Consumer.copy("secret-history")
            .write(COMMITTED, COMMITTED_KEY).git("add", COMMITTED)
            .git(
                "commit", "--quiet", "--message", "test(secrets): add a committed scanner control", "--message",
                "The credential-shaped fixture proves that the container reads complete Git history."
            );
        private static final Execution HISTORY = HISTORY_CONSUMER.delete(COMMITTED)
            .commit("test(secrets): remove the scanner control from the tree")
            .git("switch", "--quiet", "--create", "unmerged-work").write(UNMERGED, UNMERGED_KEY).git("add", UNMERGED)
            .git(
                "commit", "--quiet", "--message",
                "test(secrets): add a credential on a branch the checked-out commit does not reach"
            ).git("switch", "--quiet", "-").maven("secret_history", SCAN, REPORT_ONLY);
        private static final Execution BROKEN = Consumer.copy("secret-configuration")
            .edit(".gitleaks.toml", configuration -> configuration + UNKNOWN_RULE)
            .commit("test(secrets): scope an exception to an unknown rule").maven("broken_secrets", SCAN, REPORT_ONLY);
        private static final Execution WORKTREE = ContainerSteps.linkedWorktree(
            HISTORY_CONSUMER, "secret-history-worktree"
        ).maven("secret_worktree", SCAN, REPORT_ONLY);
    }
}

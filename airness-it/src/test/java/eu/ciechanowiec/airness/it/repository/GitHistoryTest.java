package eu.ciechanowiec.airness.it.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

// The installed Git goals read real repositories: a linear history, a shallow clone, a merge, a bad header a later
// good commit follows, and a commit an AI agent authored.
@Tag("repository")
@ResourceLock("repository")
class GitHistoryTest {

    private static final String COMMIT_HISTORY = "airness:commit-history";
    private static final String COMMIT = "commit";
    private static final String QUIET = "--quiet";
    private static final String ALLOW_EMPTY = "--allow-empty";
    private static final String MESSAGE = "--message";
    private static final String CHECKOUT = "checkout";
    private static final String BROKEN_POLICY = "Commits that break the policy";

    @Test
    void aRealLinearConsumerRepositoryPasses() {
        assertEquals(0, Run.LINEAR.status(), Run.LINEAR::toString);
    }

    @Test
    void theFullHistoryWasActuallyRead() {
        assertTrue(Run.LINEAR.matches("Linear history read [0-9]+ commit"), Run.LINEAR::toString);
    }

    @Test
    void aRealShallowCloneIsRejected() {
        assertEquals(1, Run.SHALLOW.status(), Run.SHALLOW::toString);
    }

    @Test
    void theShallowTopologyIsNamed() {
        assertTrue(Run.SHALLOW.matches("This is a shallow clone"), Run.SHALLOW::toString);
    }

    @Test
    void mergeTopologyAndItsHeaderReportWithoutStoppingTheBatch() {
        assertEquals(0, Run.MERGE.status(), Run.MERGE::toString);
    }

    @Test
    void theRealMergeTopologyIsRejected() {
        assertTrue(Run.MERGE.matches("Merge commits in the history"), Run.MERGE::toString);
    }

    @Test
    void theMergeHeaderIsReadLikeEveryOtherHeader() {
        assertTrue(Run.MERGE.matches(BROKEN_POLICY), Run.MERGE::toString);
    }

    @Test
    void bothRequestedInstalledGitGoalsExecuted() {
        assertEquals(
            2, Run.MERGE.count("airness:[^ ]+:(linear-history|commit-history) \\(default-cli\\)"), Run.MERGE::toString
        );
    }

    @Test
    void aLaterGoodCommitCannotHideAnEarlierBadOne() {
        assertEquals(1, Run.COMPLETE.status(), Run.COMPLETE::toString);
    }

    @Test
    void completeHistoryEvidenceNamesTheBadHeader() {
        assertTrue(Run.COMPLETE.matches(BROKEN_POLICY + "|wip"), Run.COMPLETE::toString);
    }

    @Test
    void aCommitAuthoredByAnAiAgentIsRejected() {
        assertEquals(1, Run.AGENT.status(), Run.AGENT::toString);
    }

    @Test
    void theAgentAuthorIsNamed() {
        assertTrue(
            Run.AGENT.matches("Commit author is an AI agent: Claude <noreply@anthropic.com>"), Run.AGENT::toString
        );
    }

    /**
     * The builds every test reads, each of a repository of its own, run once when the first test reaches them.
     */
    private static final class Run {

        private static final Consumer LINEAR_REPOSITORY = Consumer.copy("git-linear");
        private static final Execution LINEAR = LINEAR_REPOSITORY.maven("git_linear", "airness:linear-history");
        private static final Execution SHALLOW = Consumer.empty("git-shallow")
            .git("clone", QUIET, "--depth", "1", "file://" + LINEAR_REPOSITORY.directory(), ".")
            .maven("git_shallow", "airness:require-full-history");
        private static final Execution MERGE = Consumer.copy("git-merged").git(CHECKOUT, QUIET, "-b", "side")
            .git(COMMIT, QUIET, ALLOW_EMPTY, MESSAGE, "feat(core): record a side commit to merge back")
            .git(CHECKOUT, QUIET, "-").git("merge", QUIET, "--no-ff", "side", MESSAGE, "Merge branch 'side'")
            .maven("git_merge", "airness:linear-history", COMMIT_HISTORY, "-Dairness.enforce=false");
        private static final Execution COMPLETE = Consumer.copy("git-complete-history")
            .git(COMMIT, QUIET, ALLOW_EMPTY, MESSAGE, "wip")
            .git(COMMIT, QUIET, ALLOW_EMPTY, MESSAGE, "test(core): record a later compliant history entry")
            .maven("git_complete", COMMIT_HISTORY);
        private static final Execution AGENT = Consumer.copy("git-agent-author")
            .git(
                COMMIT, QUIET, ALLOW_EMPTY, "--author", "Claude <noreply@anthropic.com>", MESSAGE,
                "test(core): record a commit under an agent identity"
            ).maven("git_agent", COMMIT_HISTORY);
    }
}

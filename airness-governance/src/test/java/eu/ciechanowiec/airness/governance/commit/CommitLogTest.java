package eu.ciechanowiec.airness.governance.commit;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.governance.GitFixture;
import eu.ciechanowiec.airness.governance.GitPlumbing;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The history is read by one stream, and what it reads is what a command per commit would have read: the
 * same hashes in the same order, the same authors and committers, the same messages, the same change
 * statistics and the same merges.
 */
class CommitLogTest {

    private static final String FILE = "README.md";
    private static final String NUL = Character.toString(0);

    @Test
    void readsEachCommitAsACommandPerCommitWouldReadIt() {
        Path root = new GitFixture("commit-log-equivalent")
            .write(FILE, "First.\n").commit("feat(core): add the first fixture file")
            .write(FILE, "Second.\n").write("notes.txt", "One.\nTwo.\n")
            .commit("docs(core): describe the fixture files\n\nThe notes record why the file exists.")
            .mergeASideBranch()
            .root();
        List<Commit> expected = GitPlumbing.run(root, List.of("rev-list", "--parents", "HEAD")).lines()
            .map(line -> expectedCommit(root, line))
            .toList();
        assertEquals(expected, CommitLog.commits(root), "one stream reads the history a command per commit read");
    }

    @Test
    void readsTheSameCommitsWithoutTheStatisticsWhereNoCheckNeedsThem() {
        Path root = new GitFixture("commit-log-messages")
            .write(FILE, "First.\n").commit("feat(core): add the first fixture file")
            .write(FILE, "Second.\n").commit("docs(core): describe the fixture file\n\nThe file says why it exists.")
            .mergeASideBranch()
            .root();
        List<Commit> withoutStatistics = CommitLog.commits(root).stream()
            .map(CommitLogTest::withoutStatistics)
            .toList();
        assertEquals(
            withoutStatistics,
            CommitLog.messages(root),
            "the same hashes, identities, messages and merges, in the same order, with no statistics"
        );
    }

    @Test
    void keepsAMessageThatQuotesNumstatRowsApartFromTheStatistics() {
        String body = "The rows below are quoted, not changed:\n\n12\t3\tsrc/Main.java\n40\t0\tsrc/Other.java";
        Path root = new GitFixture("commit-log-quoted-rows")
            .write(FILE, "Only.\n").commit("docs(core): quote a numstat row in the body\n\n" + body)
            .root();
        Commit commit = CommitLog.commits(root).getFirst();
        assertEquals(body, commit.message().body(), "the quoted rows stay in the message");
        assertEquals(new DiffStat(1, 1), commit.stat(), "and the statistics count only the file the commit changed");
    }

    /*
     * Each setting changes what a plain git log reports for one of these commits: histogram counts five
     * changed lines where myers counts three, a rename without detection reads as a deletion and an addition,
     * and a log that does not show the root drops the statistics of the first commit.
     */
    @Test
    void readsTheSameStatisticsWhateverTheRepositoryConfiguresForDiffs() {
        GitFixture fixture = new GitFixture("commit-log-configured")
            .write(FILE, "a\nx\nb\n").commit("feat(core): add the first fixture file")
            .write(FILE, "b\na\nb\na\n").commit("feat(core): reorder the fixture file lines");
        fixture.git("mv", FILE, "GUIDE.md");
        fixture.commit("docs(core): rename the fixture file to a guide");
        List<DiffStat> unconfigured = CommitLog.commits(fixture.root()).stream().map(Commit::stat).toList();
        assertEquals(
            List.of(new DiffStat(1, 0), new DiffStat(1, 3), new DiffStat(1, 3)), unconfigured,
            "a rename changes no line, myers counts three changed lines, and the first commit adds three"
        );
        fixture.git("config", "diff.algorithm", "histogram");
        fixture.git("config", "diff.renames", "false");
        fixture.git("config", "log.showRoot", "false");
        assertEquals(
            unconfigured, CommitLog.commits(fixture.root()).stream().map(Commit::stat).toList(),
            "a local setting of the repository does not move the body requirement of any commit"
        );
    }

    @Test
    void readsNoCommitFromAnEmptyOutput() {
        assertEquals(List.of(), CommitLog.parse(""), "an output without a record holds no commit");
    }

    @Test
    void readsARecordWithoutAMessageLineAsACommitWithAnEmptyMessage() {
        CommitIdentity nobody = new CommitIdentity("", "");
        Commit expected = new Commit("abc", nobody, nobody, CommitMessages.parse(""), DiffStats.parse(""), false);
        assertEquals(
            List.of(expected), CommitLog.parse(NUL + "abc def" + NUL + NUL),
            "a record holding only the hashes still yields its commit"
        );
    }

    @Test
    void readsTheAuthorAndCommitterAsStoredWhateverAMailmapSays() {
        Commit commit = CommitLog.commits(agentCommitBehindAMailmap().root()).getFirst();
        assertEquals(
            new CommitIdentity("Claude", "noreply@anthropic.com"), commit.author(),
            "the author is the one git stored, since a tracked mailmap must not rename an agent away"
        );
        assertEquals(
            new CommitIdentity("claude[bot]", "209825114+claude[bot]@users.noreply.github.com"), commit.committer(),
            "and the committer is read apart from the author"
        );
    }

    // One commit an agent authored and committed, in a repository whose mailmap renames the author.
    private static GitFixture agentCommitBehindAMailmap() {
        GitFixture fixture = new GitFixture("commit-log-identities")
            .write(FILE, "Only.\n")
            .write(".mailmap", "Fixture <fixture@example.invalid> Claude <noreply@anthropic.com>\n")
            .stage();
        fixture.git(
            "-c", "user.name=claude[bot]", "-c", "user.email=209825114+claude[bot]@users.noreply.github.com",
            "commit", "--quiet", "--no-verify", "--author=Claude <noreply@anthropic.com>",
            "--message", "feat(core): add the only fixture file"
        );
        return fixture;
    }

    private static Commit withoutStatistics(Commit commit) {
        return new Commit(
            commit.sha(), commit.author(), commit.committer(), commit.message(), DiffStats.parse(""), commit.merge()
        );
    }

    private static Commit expectedCommit(Path root, String line) {
        String[] hashes = line.strip().split("\\s+", -1);
        String sha = hashes[0];
        List<String> identities = GitPlumbing.run(
            root, List.of("show", "--no-patch", "--format=%an%n%ae%n%cn%n%ce", sha)
        ).lines().toList();
        String message = GitPlumbing.run(root, List.of("show", "--no-patch", "--format=%B", sha));
        String numstat = GitPlumbing.run(root, List.of("show", "--numstat", "--format=", sha));
        return new Commit(
            sha,
            new CommitIdentity(identities.getFirst(), identities.get(1)),
            new CommitIdentity(identities.get(2), identities.get(3)),
            CommitMessages.parse(message),
            DiffStats.parse(numstat),
            hashes.length > 2
        );
    }
}

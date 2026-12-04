package eu.ciechanowiec.airness.governance.commit;

import eu.ciechanowiec.airness.governance.GitPlumbing;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.stream.IntStream;
import lombok.experimental.UtilityClass;

/**
 * Reads the whole reachable history as {@link Commit} values. Each one carries whether git recorded it
 * with more than one parent, which is how {@link LinearHistoryCheck} recognizes a merge and why the shape
 * rules stay silent on one. Every commit stays in scope for the typography and attribution checks, and
 * each carries its author and committer as stored, because the attribution ban reads them as well.
 *
 * <p>The history is read by one {@code git log} rather than by a command per commit. A command per commit
 * costs a process start for every row of the history, so the time of a check grew with the age of the
 * repository rather than with what it reads. One stream reads the same facts in a single pass. Each
 * commit is framed by NUL bytes, which git refuses inside a commit message, so a message can hold any
 * other text without being misread as the start of the next commit. The author and committer names and
 * addresses each take a line before the message, since git refuses a line break inside an identity. A
 * merge is measured against its first parent, as {@code git show --numstat} measures it.
 *
 * <p>The statistics cost a diff of every commit, which is most of the time the read takes on a long history. A check
 * that reads only the messages, the identities and the parents asks for {@link #messages(Path)}, which leaves the
 * diffs out and carries no statistics.
 */
@UtilityClass
final class CommitLog {

    private static final String SEPARATOR = Character.toString(0);
    // Each commit framed by NUL bytes: its hash and parents, the two identities, then the message.
    private static final String FORMAT = "--format=%x00%H %P%n%an%n%ae%n%cn%n%ce%n%B%x00";
    /*
     * Every option that changes the statistics is written out, because each one has a setting that would
     * otherwise decide it on the machine running the check: diff.algorithm moves lines between the added and
     * deleted counts, diff.renames turns a rename into a deletion and an addition, log.showRoot drops the
     * statistics of the first commit, and a textconv driver counts converted text rather than the content.
     */
    private static final List<String> COMMAND = List.of(
        "log", "--no-color", "--no-show-signature", "--diff-merges=first-parent", "--numstat",
        "--diff-algorithm=myers", "--find-renames", "--root", "--no-textconv",
        FORMAT, "HEAD"
    );
    private static final List<String> MESSAGES = List.of(
        "log", "--no-color", "--no-show-signature", FORMAT, "HEAD"
    );
    private static final int FIELDS_PER_COMMIT = 2;
    private static final int HEADER_LINES = 5;
    private static final int AUTHOR_NAME = 1;
    private static final int AUTHOR_EMAIL = 2;
    private static final int COMMITTER_NAME = 3;
    private static final int COMMITTER_EMAIL = 4;

    static List<Commit> commits(Path root) {
        return parse(GitPlumbing.run(root, COMMAND));
    }

    /**
     * The history without the statistics, for a check that reads only the messages and the parents.
     *
     * @param root the working tree root
     * @return one commit per record, each with empty statistics, in the order git listed them
     */
    static List<Commit> messages(Path root) {
        return parse(GitPlumbing.run(root, MESSAGES));
    }

    /**
     * Splits the output of the history command into commits.
     *
     * <p>The output opens with a separator and then alternates between a record, the hash, the parents,
     * the author, the committer and the message, and the numstat rows of the same commit, so the first
     * field is empty and every commit owns the two fields after it. A line the record lacks reads as empty.
     *
     * @param output the standard output of the history command
     * @return one commit per record, in the order git listed them
     */
    static List<Commit> parse(String output) {
        List<String> fields = Arrays.asList(output.split(SEPARATOR, -1));
        int count = (fields.size() - 1) / FIELDS_PER_COMMIT;
        return IntStream.range(0, count)
            .map(index -> 1 + index * FIELDS_PER_COMMIT)
            .mapToObj(first -> commit(fields.get(first), fields.get(first + 1)))
            .toList();
    }

    private static Commit commit(String entry, String numstat) {
        List<String> lines = Arrays.asList(entry.split("\n", HEADER_LINES + 1));
        String[] hashes = line(lines, 0).strip().split("\\s+", -1);
        return new Commit(
            hashes[0],
            new CommitIdentity(line(lines, AUTHOR_NAME), line(lines, AUTHOR_EMAIL)),
            new CommitIdentity(line(lines, COMMITTER_NAME), line(lines, COMMITTER_EMAIL)),
            CommitMessages.parse(line(lines, HEADER_LINES)),
            DiffStats.parse(numstat),
            hashes.length > 2
        );
    }

    private static String line(List<String> lines, int index) {
        return index < lines.size() ? lines.get(index) : "";
    }
}

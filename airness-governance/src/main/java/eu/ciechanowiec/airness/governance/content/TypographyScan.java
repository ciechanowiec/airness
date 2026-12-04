package eu.ciechanowiec.airness.governance.content;

import eu.ciechanowiec.airness.governance.AuthoredFiles;
import eu.ciechanowiec.airness.governance.Repository;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * What a typography scan found, and what it never read.
 *
 * <p>The skipped counts travel with the violations rather than being logged where they are computed,
 * because a prefix that skipped nothing is itself a finding: it names a directory that has since moved
 * or gone, and an exemption nobody can see expiring is one that outlives its reason. A caller holding
 * both can say how much of the tree the clean verdict actually covers.
 *
 * <p>The scanned count answers the question the skipped counts cannot. A prefix that excludes nothing is
 * reported, while a set of prefixes that between them exclude everything leaves a scan with no violations
 * to report and no stale prefix to name, which reads exactly as a clean tree reads. The count is how many
 * files the scan opened, so a caller can refuse a verdict that covered none of them.
 *
 * <p>The scan applies {@link TypographyRules} to every tracked text file, skipping the paths the caller declares
 * exempt and counting what each exemption cost. Binary files are skipped by content, having no prose to
 * read.
 *
 * <p>An exemption is a role rather than a convenience: a linter's own style library by nature contains
 * the glyphs it detects, and a vendored theme carries somebody else's typography. What the caller names
 * is therefore its own to justify, which is why the prefixes arrive as an argument and the counts go
 * back with the verdict instead of reaching a log this class does not own.
 *
 * @param violations every banned code point, one entry each, naming its file, line, and column
 * @param skipped    how many files each exclusion prefix kept out of the scan, keyed by that prefix
 * @param scanned    how many files the scan read, which is every tracked file no prefix exempted
 * @param generated  how many tracked files a generator owns, which the scan left unread
 */
record TypographyScan(List<String> violations, Map<String, Long> skipped, int scanned, long generated) {

    /**
     * Copies both collections, so a caller that keeps its own cannot alter a scan already reported.
     *
     * @param violations every banned code point
     * @param skipped    how many files each exclusion prefix kept out
     * @param scanned    how many files the scan read
     * @param generated  how many tracked files a generator owns
     */
    TypographyScan {
        violations = List.copyOf(violations);
        skipped = Map.copyOf(skipped);
    }

    /**
     * Reads every committable file under {@code root} that no prefix exempts.
     *
     * @param root             the working tree root
     * @param excludedPrefixes repository-relative path prefixes to leave unread, matched whole segment by
     *                         whole segment
     * @param generated        repository-relative globs of the files a generator owns, also left unread
     * @return the violations found, how many files each prefix kept out, and how many were read
     */
    static TypographyScan of(Path root, Collection<String> excludedPrefixes, Collection<String> generated) {
        AuthoredFiles files = AuthoredFiles.of(root, generated);
        List<Path> included = files.authored().stream()
            .filter(file -> isIncluded(root, file, excludedPrefixes))
            .toList();
        List<String> violations = included.stream()
            .flatMap(file -> violationsFor(root, file).stream())
            .toList();
        return new TypographyScan(
            violations, skipped(root, files.tracked(), excludedPrefixes), included.size(), files.generated()
        );
    }

    private static boolean isIncluded(Path root, Path file, Collection<String> excludedPrefixes) {
        return excludedPrefixes.stream().noneMatch(prefix -> excludes(prefix, root, file));
    }

    // A prefix names a directory or a file, so it is compared one whole segment at a time rather than one
    // character at a time. Comparing the raw text would let "src" exempt "src-generated" as well, and the
    // stale-exclusion rule cannot report that, because such a prefix did exclude something. It excluded
    // more than it named, which is the reading nobody checks.
    private static boolean excludes(String prefix, Path root, Path file) {
        return root.relativize(file).startsWith(Path.of(prefix));
    }

    // The prefixes arrive from a hand-written comma-separated setting, so the same one can be named
    // twice. A repeated prefix costs exactly what a single one costs, and the merge keeps that reading
    // rather than letting an ordinary typo end the scan with a duplicate-key error and no verdict.
    private static Map<String, Long> skipped(Path root, Collection<Path> tracked, Collection<String> prefixes) {
        return prefixes.stream().collect(
            Collectors.toUnmodifiableMap(
                Function.identity(), prefix -> excludedBy(root, tracked, prefix), (first, _) -> first
            )
        );
    }

    private static long excludedBy(Path root, Collection<Path> tracked, String prefix) {
        return tracked.stream().filter(file -> excludes(prefix, root, file)).count();
    }

    private static List<String> violationsFor(Path root, Path file) {
        return Repository.readText(file)
            .map(content -> render(relative(root, file), content))
            .orElseGet(List::of);
    }

    private static List<String> render(String relative, String content) {
        return TypographyRules.findViolations(content).stream()
            .map(violation -> format(relative, violation))
            .toList();
    }

    private static String format(String relative, TypographyViolation violation) {
        return "%s:%d:%d banned code point U+%04X".formatted(
            relative, violation.lineNumber(), violation.column(), violation.codePoint()
        );
    }

    private static String relative(Path root, Path file) {
        return root.relativize(file).toString();
    }
}

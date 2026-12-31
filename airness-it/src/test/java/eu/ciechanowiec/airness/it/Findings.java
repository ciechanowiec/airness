package eu.ciechanowiec.airness.it;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.FileVisitor;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import org.jspecify.annotations.Nullable;

/**
 * The findings the analyzers reported during one Maven build, brought into one
 * table: a {@code #report} line per tool that wrote a report, then one line per finding with the tool, the location
 * as {@code path:line}, the rule and the message, separated by tabs.
 *
 * <p>Only reports written after the build started are read, so a report an earlier build left in the same fixture is
 * never attributed to this one. A build that wrote no report has an empty table, and a report that cannot be read
 * fails the case, because a table that misses a tool would read as that tool having found nothing.
 *
 * @param readable whether the table could be read
 * @param lines    its lines
 */
public record Findings(boolean readable, List<String> lines) {

    /**
     * The findings of a process that is no Maven build.
     */
    public static final Findings NONE = new Findings(false, List.of());

    private static final Set<String> PRUNED = Set.of("node_modules", ".git");
    private static final String REPORT = "#report\t";
    private static final Pattern LINE_SUFFIX = Pattern.compile(":[0-9]+$");
    private static final int SHOWN = 120;

    public Findings {
        lines = List.copyOf(lines);
    }

    /**
     * Collects the findings of a build that ran in a directory.
     *
     * @param id        the build's execution id, which names the table's log
     * @param directory the directory the build ran in
     * @param marker    a file the build's start touched
     * @return the findings
     */
    @SneakyThrows
    static Findings collect(String id, Path directory, Path marker) {
        ReportSearch search = new ReportSearch(directory, Files.getLastModifiedTime(marker));
        Files.walkFileTree(directory, search);
        List<AnalyzerReport> reports = search.found();
        List<String> table = Stream.concat(
            reports.stream().map(report -> REPORT + report.tool()).distinct(),
            reports.stream().flatMap(report -> report.findings(directory).stream())
        ).toList();
        Files.write(Harness.executionLogs().resolve(id + ".findings"), table);
        return new Findings(true, table);
    }

    /**
     * Whether the named tool wrote a report during the build.
     *
     * @param tool the tool, such as {@code pmd}
     * @return whether its report is in the table
     */
    boolean reported(String tool) {
        return this.readable && this.lines.contains(REPORT + tool);
    }

    /**
     * Whether the named tool reported a finding at a location whose rule and message match a pattern. The location is
     * a path suffix, optionally with {@code :line}, and matches at a path boundary, so {@code A.java:12} matches
     * {@code src/main/java/x/A.java:12} and not {@code XA.java:12}.
     *
     * @param tool     the tool, such as {@code pmd}
     * @param location the path suffix, optionally with {@code :line}
     * @param pattern  a regular expression found within the rule and the message, joined by a blank
     * @return whether such a finding is in the table
     */
    public boolean has(String tool, String location, String pattern) {
        Pattern compiled = Pattern.compile(pattern);
        return this.readable && this.lines.stream().filter(line -> !line.startsWith(REPORT))
            .map(line -> line.split("\t", -1))
            .filter(fields -> fields.length > 2 && fields[0].equals(tool))
            .anyMatch(
                fields -> at(fields[1], location)
                    && compiled.matcher(fields[2] + ' ' + (fields.length > 3 ? fields[3] : "")).find()
            );
    }

    /**
     * Whether the named tool wrote a report and reported no such finding, for a clean control beside planted defects.
     * A tool that wrote nothing cannot pass a control by having said nothing.
     *
     * @param tool     the tool, such as {@code pmd}
     * @param location the path suffix, optionally with {@code :line}
     * @param pattern  a regular expression found within the rule and the message, joined by a blank
     * @return whether the tool reported and the finding is absent
     */
    public boolean lacks(String tool, String location, String pattern) {
        return this.reported(tool) && !this.has(tool, location, pattern);
    }

    /**
     * Prints the table, or its first lines, which is what a failed assertion shows.
     *
     * @return the description
     */
    @Override
    public String toString() {
        return this.readable ? String.join(System.lineSeparator(), this.lines.stream().limit(SHOWN).toList())
            : "no readable findings table";
    }

    private static boolean at(String where, String wanted) {
        String compared = wanted.contains(":") ? where : LINE_SUFFIX.matcher(where).replaceFirst("");
        if (!compared.endsWith(wanted)) {
            return false;
        }
        int offset = compared.length() - wanted.length();
        return offset == 0 || compared.charAt(offset - 1) == '/';
    }

    /**
     * Looks for the reports written beneath a build directory after a build started. Dependency trees and Git metadata
     * are skipped whole, so a fixture with node_modules is not walked file by file.
     */
    private static final class ReportSearch implements FileVisitor<Path> {

        private final Path directory;
        private final FileTime started;
        private final List<AnalyzerReport> found;

        private ReportSearch(Path directory, FileTime started) {
            this.directory = directory;
            this.started = started;
            this.found = new ArrayList<>();
        }

        @Override
        public FileVisitResult preVisitDirectory(Path visited, BasicFileAttributes attributes) {
            boolean pruned = Optional.ofNullable(visited.getFileName()).map(Path::toString).filter(PRUNED::contains)
                .isPresent();
            return pruned ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
        }

        @Override
        public FileVisitResult visitFile(Path visited, BasicFileAttributes attributes) {
            boolean recent = this.directory.relativize(visited).toString().contains("target/")
                && attributes.lastModifiedTime().compareTo(this.started) > 0;
            if (recent) {
                AnalyzerReport.of(visited).ifPresent(this.found::add);
            }
            return FileVisitResult.CONTINUE;
        }

        @Override
        public FileVisitResult visitFileFailed(Path visited, IOException exception) throws IOException {
            throw exception;
        }

        @Override
        public FileVisitResult postVisitDirectory(Path visited, @Nullable IOException exception) throws IOException {
            Optional<IOException> failed = Optional.ofNullable(exception);
            if (failed.isPresent()) {
                throw failed.get();
            }
            return FileVisitResult.CONTINUE;
        }

        private List<AnalyzerReport> found() {
            return this.found.stream()
                .sorted(Comparator.comparing(AnalyzerReport::tool).thenComparing(AnalyzerReport::file)).toList();
        }
    }
}

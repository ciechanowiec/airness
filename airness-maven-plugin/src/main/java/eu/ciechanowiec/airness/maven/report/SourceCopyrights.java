package eu.ciechanowiec.airness.maven.report;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;
import lombok.experimental.UtilityClass;

/**
 * The copyright lines a component's source files state in their leading comments.
 *
 * <p>MIT, ISC and the BSD licenses ask every copy to carry the component's copyright notice, which a component that
 * ships no license file of its own states only at the head of its source files. Those are read from its sources
 * archive inside the archive, without extracting a path: the leading comment of each source file, of at most a
 * bounded length, for its lines that name a copyright with a year or a copyright sign. The lines are freed of their
 * comment markers, sorted and capped, so the same archive always gives the same text.
 */
@UtilityClass
final class SourceCopyrights {

    /**
     * The name the lines carry among the component's notices.
     */
    static final String HEADING = "Copyright notices in the component's source";

    /**
     * The licenses whose condition is the copyright notice itself.
     */
    static final Set<String> LICENSES = Set.of("MIT", "X11", "ISC", "BSD-2-Clause", "BSD-3-Clause");

    private static final int HEAD_BYTES = 16_384;
    private static final int MAX_FILES = 20_000;
    private static final int MAX_LINES = 50;
    private static final Pattern SOURCE = Pattern.compile(
        ".*\\.(?:java|kt|groovy|scala|c|h|cc|cpp|hpp|js|ts|proto)"
    );
    private static final Pattern COPYRIGHT = Pattern.compile("(?i).*copyright.*");
    private static final Pattern DATED = Pattern.compile("(?i).*(?:\\b(?:19|20)\\d{2}\\b|\\(c\\)|\\x{A9}).*");
    private static final Pattern MARKERS = Pattern.compile("^(?:/\\*+|\\*+|//+)\\s*|\\s*\\*+/$");
    private static final Pattern SPACES = Pattern.compile("\\s+");
    private static final String BLOCK_START = "/*";
    private static final String BLOCK_END = "*/";

    /**
     * Reads the distinct copyright lines of a sources archive.
     *
     * @param sources the sources archive
     * @return the lines, sorted and capped, with a closing line naming how many more there are; empty when the
     *         archive holds none or cannot be read
     */
    static List<String> lines(Path sources) {
        ReportNotices.readable(sources);
        Set<String> found = new TreeSet<>();
        try (ZipFile zip = new ZipFile(sources.toFile())) {
            zip.stream().filter(SourceCopyrights::source).sorted(Comparator.comparing(ZipEntry::getName))
                .limit(MAX_FILES).flatMap(entry -> ReportNotices.head(zip, entry, HEAD_BYTES).stream())
                .flatMap(text -> leading(text).stream()).map(SourceCopyrights::normalized)
                .filter(line -> COPYRIGHT.matcher(line).matches() && DATED.matcher(line).matches())
                .forEach(found::add);
        } catch (ZipException _) {
            return List.of();
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not read sources archive " + sources, exception);
        }
        List<String> kept = found.stream().limit(MAX_LINES).toList();
        return found.size() > MAX_LINES
            ? Stream.concat(kept.stream(), Stream.of("and " + (found.size() - MAX_LINES) + " more")).toList() : kept;
    }

    /**
     * The notice entry for a component whose source was searched for copyright lines.
     *
     * @param coordinate the coordinate of the sources archive
     * @param resolved   whether the sources archive was resolved
     * @param lines      the copyright lines it holds
     * @return the entry's text
     */
    static String text(String coordinate, boolean resolved, List<String> lines) {
        if (!resolved) {
            return "The sources artifact " + coordinate + " could not be resolved, so no copyright line of the"
                + " component was read.";
        }
        return lines.isEmpty()
            ? "The leading comments of the source files in " + coordinate + " state no copyright line."
            : "Stated in the leading comments of the source files in " + coordinate + ":\n\n"
                + String.join("\n", lines);
    }

    private static boolean source(ZipEntry entry) {
        return !entry.isDirectory() && SOURCE.matcher(entry.getName()).matches()
            && ReportNotices.safe(entry.getName());
    }

    // The comment a file opens with, before its first line of code: a block comment, line comments, or both.
    private static List<String> leading(String text) {
        List<String> lines = text.lines().map(String::strip).toList();
        int end = 0;
        boolean block = false;
        while (end < lines.size() && (block || commented(lines.get(end)))) {
            block = open(block, lines.get(end));
            end++;
        }
        return lines.subList(0, end);
    }

    private static boolean commented(String line) {
        return line.isEmpty() || line.startsWith(BLOCK_START) || line.startsWith("//");
    }

    // Whether a block comment is still open after the line.
    private static boolean open(boolean block, String line) {
        boolean opening = !block && line.startsWith(BLOCK_START);
        String rest = opening ? line.substring(BLOCK_START.length()) : line;
        return (block || opening) && !rest.contains(BLOCK_END);
    }

    private static String normalized(String line) {
        return SPACES.matcher(MARKERS.matcher(line).replaceAll("")).replaceAll(" ").strip();
    }
}

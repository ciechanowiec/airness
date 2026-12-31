package eu.ciechanowiec.airness.it;

import eu.ciechanowiec.airness.governance.Xml;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import org.w3c.dom.Element;

/**
 * One machine-readable report an analyzer wrote beneath a build directory.
 *
 * @param tool the analyzer: {@code checkstyle}, {@code pmd} or {@code cpd}
 * @param file the report
 */
record AnalyzerReport(String tool, Path file) {

    private static final String CHECKSTYLE = "checkstyle";
    private static final String PMD = "pmd";
    private static final String CPD = "cpd";
    private static final Map<String, String> TOOLS = Map.of(
        "checkstyle-result.xml", CHECKSTYLE, "pmd.xml", PMD, "cpd.xml", CPD
    );
    private static final String FILE = "file";
    private static final String LINE = "line";
    private static final char RULE_ID = '#';

    /**
     * The report a file is, by its name.
     *
     * @param file the file
     * @return the report, or nothing when no analyzer writes a report of that name
     */
    static Optional<AnalyzerReport> of(Path file) {
        return Optional.ofNullable(TOOLS.get(file.getFileName().toString()))
            .map(tool -> new AnalyzerReport(tool, file));
    }

    /**
     * Its findings, a line each: the tool, the location as {@code path:line}, the rule and the message, separated by
     * tabs. The analyzers name absolute files, and each path is written relative to the project with forward slashes.
     * A finding without a line carries the path alone.
     *
     * @param project the directory the build ran in
     * @return the lines
     * @throws IllegalStateException when the report cannot be parsed
     */
    @SneakyThrows
    List<String> findings(Path project) {
        Path root = project.toRealPath();
        Element report = Xml.parse(Files.readString(this.file)).getDocumentElement();
        Stream<List<String>> rows = switch (this.tool) {
            case CHECKSTYLE -> checkstyle(root, report);
            case PMD -> pmd(root, report);
            default -> duplications(root, report);
        };
        return rows.map(row -> this.tool + '\t' + String.join("\t", row)).toList();
    }

    private static Stream<List<String>> checkstyle(Path root, Element report) {
        return Xml.children(report, FILE).stream().flatMap(
            file -> Xml.children(file, "error").stream().map(
                error -> List.of(
                    located(root, file.getAttribute("name"), error.getAttribute(LINE)),
                    rule(error.getAttribute("source")), flat(error.getAttribute("message"))
                )
            )
        );
    }

    // A configured id follows the class name after a number sign, and stands for the rule in its place.
    private static String rule(String source) {
        int identified = source.indexOf(RULE_ID);
        return identified < 0 ? source.substring(source.lastIndexOf('.') + 1).replaceFirst("Check$", "")
            : source.substring(identified + 1);
    }

    private static Stream<List<String>> pmd(Path root, Element report) {
        return Xml.children(report, FILE).stream().flatMap(
            file -> Xml.children(file, "violation").stream().map(
                violation -> List.of(
                    located(root, file.getAttribute("name"), violation.getAttribute("beginline")),
                    violation.getAttribute("rule"), flat(violation.getTextContent())
                )
            )
        );
    }

    private static Stream<List<String>> duplications(Path root, Element report) {
        return Xml.children(report, "duplication").stream()
            .flatMap(duplication -> occurrences(root, duplication, Xml.children(duplication, FILE)));
    }

    // One finding for each place the duplicated lines stand in, which names the other places.
    private static Stream<List<String>> occurrences(Path root, Element duplication, List<Element> places) {
        List<String> paths = places.stream().map(place -> relative(root, place.getAttribute("path"))).toList();
        return IntStream.range(0, places.size()).mapToObj(
            index -> {
                String path = paths.get(index);
                String others = paths.stream().filter(other -> !other.equals(path)).collect(Collectors.joining(", "));
                String message = duplication.getAttribute("lines") + " duplicated lines, also in "
                    + (others.isEmpty() ? path : others);
                return List.of(at(path, places.get(index).getAttribute(LINE)), "duplication", message);
            }
        );
    }

    private static String located(Path root, String name, String line) {
        return at(relative(root, name), line);
    }

    private static String at(String path, String line) {
        return line.isEmpty() ? path : path + ':' + line;
    }

    @SneakyThrows(IOException.class)
    private static String relative(Path root, String name) {
        Path path = Path.of(name);
        Path real = Files.exists(path) ? path.toRealPath() : path.normalize();
        return (path.isAbsolute() && real.startsWith(root) ? root.relativize(real) : path).toString();
    }

    private static String flat(String text) {
        return text.strip().replaceAll("\\s+", " ");
    }
}

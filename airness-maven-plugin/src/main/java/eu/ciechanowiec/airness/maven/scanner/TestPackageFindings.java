package eu.ciechanowiec.airness.maven.scanner;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.util.DefaultIndenter;
import com.fasterxml.jackson.core.util.DefaultPrettyPrinter;
import com.fasterxml.jackson.core.util.Separators;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.apache.maven.project.MavenProject;

/**
 * The ExceptionPackage findings Qodana reports on a package that only test sources hold, which the check sets
 * aside.
 *
 * <p>IntelliJ's inspection passes over a test class rather than count it as a class that is not an exception,
 * so a package holding only tests, the shape a package split along the package-size cap gives a test tree,
 * reads as a package of exceptions alone. The finding judges a package rather than a file, so neither a scope
 * of the inspection profile nor a path exclusion reaches it, and the check removes it from the report itself.
 * A package that any production source root also holds keeps its finding.
 *
 * @param production the source roots of the reactor's production code
 * @param tests      the source roots of the reactor's tests
 */
record TestPackageFindings(List<Path> production, List<Path> tests) {

    private static final String RULE = "ExceptionPackage";
    private static final Pattern PACKAGE = Pattern.compile("^Package '([^']+)' contains only exception classes");
    private static final ObjectMapper MAPPER = new ObjectMapper();
    // The layout Qodana writes the report in, two spaces a level and a space after each colon only, so that a
    // rewritten report reads, and is searched, as the one the scan left.
    private static final DefaultIndenter INDENT = new DefaultIndenter("  ", "\n");
    private static final Separators SEPARATORS = Separators.createDefaultInstance()
        .withObjectFieldValueSpacing(Separators.Spacing.AFTER)
        .withObjectEmptySeparator("")
        .withArrayEmptySeparator("");
    private static final DefaultPrettyPrinter LAYOUT = new DefaultPrettyPrinter().withSeparators(SEPARATORS)
        .withObjectIndenter(INDENT)
        .withArrayIndenter(INDENT);

    TestPackageFindings {
        production = List.copyOf(production);
        tests = List.copyOf(tests);
    }

    /**
     * The source roots every module of the reactor declares.
     *
     * @param modules the reactor's modules
     * @return the findings to set aside in that reactor
     */
    static TestPackageFindings of(Collection<MavenProject> modules) {
        return new TestPackageFindings(
            modules.stream().flatMap(module -> module.getCompileSourceRoots().stream()).map(Path::of).toList(),
            modules.stream().flatMap(module -> module.getTestCompileSourceRoots().stream()).map(Path::of).toList()
        );
    }

    /**
     * Removes the findings set aside from the report and tells whether any finding remains.
     *
     * @param report the SARIF report of the scan
     * @return true when the report still holds a finding
     * @throws UncheckedIOException when the report cannot be read, parsed or written
     */
    boolean remain(Path report) {
        JsonNode root = read(report);
        List<ArrayNode> results = root.path("runs")
            .valueStream()
            .map(run -> run.path("results"))
            .filter(ArrayNode.class::isInstance)
            .map(ArrayNode.class::cast)
            .toList();
        int reported = count(results);
        results.forEach(this::removeSetAside);
        int remaining = count(results);
        if (remaining < reported) {
            write(report, root);
        }
        return remaining > 0;
    }

    private static JsonNode read(Path report) {
        try {
            return MAPPER.readTree(report.toFile());
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not read the Qodana report " + report + " as JSON", exception);
        }
    }

    private static void write(Path report, JsonNode root) {
        try {
            Files.writeString(report, MAPPER.writer(LAYOUT).writeValueAsString(root));
        } catch (JsonProcessingException exception) {
            throw new UncheckedIOException("Could not serialize the Qodana report " + report, exception);
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not write the Qodana report " + report, exception);
        }
    }

    private static int count(Collection<ArrayNode> results) {
        return results.stream().mapToInt(ArrayNode::size).sum();
    }

    private void removeSetAside(ArrayNode results) {
        List<JsonNode> kept = results.valueStream().filter(result -> !this.isSetAside(result)).toList();
        results.removeAll();
        results.addAll(kept);
    }

    private boolean isSetAside(JsonNode result) {
        Matcher matcher = PACKAGE.matcher(result.path("message").path("text").asText(""));
        return RULE.equals(result.path("ruleId").asText()) && matcher.find() && this.testOnly(matcher.group(1));
    }

    private boolean testOnly(String name) {
        return holds(this.tests, name) && !holds(this.production, name);
    }

    private static boolean holds(Collection<Path> roots, String name) {
        String relative = name.replace('.', File.separatorChar);
        return roots.stream().map(root -> root.resolve(relative)).anyMatch(TestPackageFindings::holdsFile);
    }

    private static boolean holdsFile(Path directory) {
        if (!Files.isDirectory(directory)) {
            return false;
        }
        try (Stream<Path> entries = Files.list(directory)) {
            return entries.anyMatch(Files::isRegularFile);
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }
}

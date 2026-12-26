package eu.ciechanowiec.airness.maven.scanner;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * What {@code tofu test -json} printed, one JSON object to a line.
 *
 * @param source   the file its standard output went to
 * @param messages the objects, in the order printed
 */
record OpentofuTestReport(Path source, List<JsonNode> messages) {

    private static final String TARGETING = "Resource targeting is in effect";

    /**
     * Copies the messages, so the report cannot change after it was read.
     *
     * @param source   the file its standard output went to
     * @param messages the objects
     */
    OpentofuTestReport {
        messages = List.copyOf(messages);
    }

    /**
     * Reads the report.
     *
     * @param source the file the standard output of the command went to
     * @return the report
     * @throws IOException when it cannot be read or a line of it is no JSON object
     */
    static OpentofuTestReport read(Path source) throws IOException {
        List<JsonNode> messages = new ArrayList<>();
        for (String line : Files.readAllLines(source)) {
            messages.add(ScannerJson.parse(line, source));
        }
        return new OpentofuTestReport(source, messages);
    }

    /**
     * What the tests of a module found. The warning that a run block targets resources is no finding, because the
     * test file asks for the targeting and OpenTofu offers no way to silence the warning.
     *
     * @param module the module tested, relative to the repository root
     * @param exit   the exit code of the command
     * @return one finding per other diagnostic, a failed assertion among them, and one when the test files run nothing
     * @throws IOException when a diagnostic is malformed, or the report disagrees with the exit code
     */
    List<String> findings(Path module, int exit) throws IOException {
        List<String> findings = this.diagnostics(module);
        boolean passed = this.objects("test_summary").stream()
            .anyMatch(summary -> "pass".equals(summary.path("status").asText()));
        int expected = passed ? 0 : 1;
        if (exit != expected || unexplained(passed, findings)) {
            throw new IOException("tofu test exit " + exit + " disagrees with its report at " + this.source);
        }
        return Stream.concat(findings.stream(), this.idle(module, passed)).toList();
    }

    private List<String> diagnostics(Path module) throws IOException {
        List<String> findings = new ArrayList<>();
        for (JsonNode diagnostic : this.objects("diagnostic")) {
            if (!targeting(diagnostic)) {
                findings.add(OpentofuReport.diagnostic(module, diagnostic));
            }
        }
        return List.copyOf(findings);
    }

    private static boolean unexplained(boolean passed, List<String> findings) {
        return !passed && findings.isEmpty();
    }

    private static boolean targeting(JsonNode diagnostic) {
        return "warning".equals(diagnostic.path("severity").asText())
            && TARGETING.equals(diagnostic.path("summary").asText());
    }

    private Stream<String> idle(Path module, boolean passed) {
        int ran = this.objects("test_summary").stream().mapToInt(summary -> summary.path("passed").asInt()).sum();
        return passed && ran == 0
            ? Stream.of(module + ": its test files hold no run block, so they test nothing")
            : Stream.empty();
    }

    private List<JsonNode> objects(String field) {
        return this.messages.stream().map(message -> message.path(field)).filter(JsonNode::isObject).toList();
    }
}

package eu.ciechanowiec.airness.it.maven;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.Xml;
import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.ConsumerSteps;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import lombok.SneakyThrows;
import org.w3c.dom.Element;

/**
 * What one verification of the consumer of the optional plugins left, copied aside before the next one replaces it.
 *
 * @param copy the copy, which holds each file at the place it has in the project
 */
record ManagedPluginOutputs(Consumer copy) {

    private static final String COVERAGE = "target/site/jacoco/jacoco.csv";
    private static final String SUMMARY = "target/failsafe-reports/failsafe-summary.xml";
    private static final String DISTRIBUTION = "target/consumer-9.4.2-bundle.zip";

    /**
     * Copies aside what a verification left.
     *
     * @param project the project
     * @param name    the name of the copy's directory, unique within the run
     * @return the outputs
     */
    static ManagedPluginOutputs of(Consumer project, String name) {
        return new ManagedPluginOutputs(
            ConsumerSteps.copyAside(project, name, List.of(COVERAGE, SUMMARY, DISTRIBUTION))
        );
    }

    /**
     * Holds the coverage report to both branches of the one decision, which the unit test and the integration test
     * cover one each.
     */
    void assertBothBranchesCovered() {
        List<String> branches = this.text(COVERAGE).lines().map(line -> line.split(",", -1))
            .filter(columns -> "Decision".equals(columns[2])).map(columns -> columns[5] + " missed, " + columns[6])
            .toList();
        assertEquals(List.of("0 missed, 2"), branches);
    }

    /**
     * Holds the integration test summary to one test that passed.
     */
    void assertOneIntegrationTestPassed() {
        Element summary = Xml.parse(this.text(SUMMARY)).getDocumentElement();
        assertEquals(
            List.of("1", "0", "0"),
            Stream.of("completed", "failures", "errors").map(count -> Xml.text(summary, count).orElseThrow()).toList(),
            "completed, failures and errors"
        );
    }

    /**
     * Holds the assembled distribution to a consumer JAR that carries the resource of the additional directory.
     */
    @SneakyThrows
    void assertDistributesTheAdditionalResource() {
        byte[] distribution = Files.readAllBytes(this.copy.directory().resolve(DISTRIBUTION));
        byte[] resource = entry(entry(distribution, "lib/consumer-9.4.2.jar"), "plugin-resource.txt");
        assertEquals("Managed Build Helper resource.\n", new String(resource, StandardCharsets.UTF_8));
    }

    private String text(String relative) {
        return this.copy.read(relative).orElseThrow(() -> new AssertionError("the verification left no " + relative));
    }

    @SneakyThrows
    private static byte[] entry(byte[] archive, String name) {
        try (ZipInputStream entries = new ZipInputStream(new ByteArrayInputStream(archive))) {
            boolean found = Stream.iterate(entries.getNextEntry(), ZipEntry.class::isInstance, _ -> next(entries))
                .anyMatch(entry -> name.equals(entry.getName()));
            assertTrue(found, () -> "the archive holds " + name);
            return entries.readAllBytes();
        }
    }

    @SneakyThrows
    private static ZipEntry next(ZipInputStream entries) {
        return entries.getNextEntry();
    }
}

package eu.ciechanowiec.airness.it.maven;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.ConsumerSteps;
import eu.ciechanowiec.airness.it.Sbom;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import lombok.SneakyThrows;

/**
 * The software report a build published with its SBOM, copied aside before a later build of the same project replaces
 * it.
 *
 * @param copy   the copy, which holds each report directory at the place it has in the project
 * @param commit the full hash of the commit the build judged
 */
record ComplianceReport(Consumer copy, String commit) {

    private static final String DIRECTORY = "target/compliance";
    private static final String JSON = ".json";
    private static final String PDF = ".pdf";
    private static final int SHORT_COMMIT = 12;

    /**
     * Copies aside the report of a project and any its modules published.
     *
     * @param project the project
     * @param name    the name of the copy's directory, unique within the run
     * @param modules the directories of the modules
     * @return the report
     */
    static ComplianceReport of(Consumer project, String name, String... modules) {
        List<String> directories = Stream.concat(
            Stream.of(DIRECTORY), Stream.of(modules).map(module -> module + '/' + DIRECTORY)
        ).toList();
        String commit = project.run(name + "_commit", List.of("git", "rev-parse", "HEAD")).lines().getFirst();
        return new ComplianceReport(ConsumerSteps.copyAside(project, name, directories), commit);
    }

    /**
     * Whether a module published a report of its own beside the one of the reactor.
     *
     * @param module the module's directory
     * @return whether it did
     */
    boolean publishedBy(String module) {
        return Files.exists(this.copy.directory().resolve(module).resolve(DIRECTORY));
    }

    /**
     * The SBOM beside the report, which lists the same components.
     *
     * @return the SBOM
     */
    @SneakyThrows
    Sbom sbom() {
        return Sbom.of(Files.readString(this.file(JSON)));
    }

    /**
     * Holds the report to one PDF and one SBOM, both named after the project and the commit.
     */
    void assertPairOfItsCommit() {
        String named = "consumer-" + this.commit.substring(0, SHORT_COMMIT);
        assertAll(
            () -> assertTrue(new String(this.pdf(), StandardCharsets.ISO_8859_1).startsWith("%PDF-"), "the PDF"),
            () -> assertEquals("software-report-" + named + PDF, this.file(PDF).getFileName().toString()),
            () -> assertEquals("sbom-" + named + JSON, this.file(JSON).getFileName().toString())
        );
    }

    @SneakyThrows
    private byte[] pdf() {
        return Files.readAllBytes(this.file(PDF));
    }

    // The report directory holds one file of each kind and nothing else.
    @SneakyThrows
    private Path file(String extension) {
        try (Stream<Path> listed = Files.list(this.copy.directory().resolve(DIRECTORY))) {
            List<Path> files = listed.sorted().toList();
            assertEquals(
                List.of(JSON, PDF),
                files.stream().map(Path::toString).map(name -> name.substring(name.lastIndexOf('.'))).sorted().toList(),
                () -> "exactly one report and its SBOM, found " + files
            );
            return files.stream().filter(file -> file.toString().endsWith(extension)).findFirst().orElseThrow();
        }
    }
}

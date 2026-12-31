package eu.ciechanowiec.airness.maven.report;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ReportPublicationTest {

    private static final ReportNames NAMES = new ReportNames("shop", "a".repeat(40));
    private static final byte[] PDF = "%PDF".getBytes(StandardCharsets.UTF_8);

    @TempDir
    private Path directory;

    @Test
    void namesTheProjectAndTheCommit() {
        assertEquals("software-report-shop-aaaaaaaaaaaa.pdf", NAMES.report());
        assertEquals("sbom-my-shop-aaaaaaaaaaaa.json", new ReportNames("my shop", "a".repeat(40)).sbom());
        assertFalse(NAMES.earlier("software-report-shop-two-aaaaaaaaaaaa.pdf"), "another project's report");
    }

    @Test
    @SneakyThrows
    void replacesEarlierReportsOfTheProjectAlone() {
        Path output = Files.createDirectories(this.directory.toRealPath().resolve("out"));
        String older = "-shop-bbbbbbbbbbbb.";
        for (
            String name : List.of(
                "software-report" + older + "pdf", "sbom" + older + "json", "oss-compliance-report" + older + "html",
                "oss-compliance-report-other-bbbbbbbbbbbb.html", "notes.txt"
            )
        ) {
            Files.writeString(output.resolve(name), name);
        }
        new ReportPublication(this.directory.resolve("repository"), output, NAMES).publish("{}", PDF);
        try (Stream<Path> files = Files.list(output)) {
            assertEquals(
                List.of(
                    "notes.txt", "oss-compliance-report-other-bbbbbbbbbbbb.html", NAMES.sbom(), NAMES.report()
                ), files.map(file -> file.getFileName().toString()).sorted().toList()
            );
        }
    }

    @Test
    @SneakyThrows
    void restoresTheEarlierSbomWhenTheReportCannotBeReplaced() {
        Path output = Files.createDirectories(this.directory.toRealPath().resolve("out"));
        Files.writeString(output.resolve(NAMES.sbom()), "earlier");
        Files.createDirectories(output.resolve(NAMES.report()).resolve("occupied"));
        ReportPublication publication = new ReportPublication(this.directory.resolve("repository"), output, NAMES);
        assertThrows(Exception.class, () -> publication.publish("{}", PDF));
        assertEquals("earlier", Files.readString(output.resolve(NAMES.sbom())));
        assertTrue(Files.isDirectory(output.resolve(NAMES.report())));
    }
}

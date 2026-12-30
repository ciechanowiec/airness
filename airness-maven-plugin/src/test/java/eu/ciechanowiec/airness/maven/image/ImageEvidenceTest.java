package eu.ciechanowiec.airness.maven.image;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.maven.npm.NpmEvidence;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The images the image gate listed are read from the files its result names, and a named file that is missing or
 * malformed fails rather than standing for an image that holds nothing.
 */
class ImageEvidenceTest {

    private static final String LISTED = """
        {"contract": 2, "dockerfile": "web/Dockerfile", "sbom": {"bomFormat": "CycloneDX", "components": []},
         "contents": "runtime\\tnode\\t/usr/local/bin/node\\n", "versions": {"/usr/local/bin/node": "v26.15.1\\n"}}
        """;

    @TempDir
    private Path directory;

    @Test
    void readsNothingWhereTheImageGateWroteNoResult() {
        assertEquals(Optional.empty(), ImageEvidence.of(ImageSource.of(this.node())));
    }

    @Test
    void readsEveryImageTheResultNamesAndNothingElseBesideIt() {
        NpmEvidence node = this.node();
        this.write(node, "image-web-Dockerfile.json", LISTED);
        this.write(node, "image-stale.json", LISTED);
        this.write(node, ImageEvidence.RESULT, "{\"evidence\": [\"image-web-Dockerfile.json\", \"notes.json\"]}");
        List<ImageEvidence> images = ImageEvidence.of(ImageSource.of(node)).orElseThrow();
        assertAll(
            () -> assertEquals(1, images.size(), "a file the result does not name is left over from another run"),
            () -> assertEquals("web/Dockerfile", images.getFirst().dockerfile()),
            () -> assertEquals(node.directory().resolve("web/Dockerfile"), images.getFirst().file()),
            () -> assertEquals("CycloneDX", images.getFirst().sbom().path("bomFormat").asText()),
            () -> assertEquals(
                "pkg:generic/node@26.15.1",
                images.getFirst().sbom().path("components").path(0).path("purl").asText(),
                "the runtime the scanner leaves out joins its document"
            )
        );
    }

    @Test
    void failsOnANamedImageThatIsMissingOrNotTheContractItReads() {
        NpmEvidence missing = this.node();
        this.write(missing, ImageEvidence.RESULT, "{\"evidence\": [\"image-Dockerfile.json\"]}");
        IllegalStateException absent = assertThrows(
            IllegalStateException.class, () -> ImageEvidence.of(ImageSource.of(missing))
        );
        this.write(missing, "image-Dockerfile.json", LISTED.replace("\"contract\": 2", "\"contract\": 1"));
        IllegalStateException malformed = assertThrows(
            IllegalStateException.class, () -> ImageEvidence.of(ImageSource.of(missing))
        );
        assertAll(
            () -> assertTrue(
                Objects.requireNonNull(absent.getMessage()).contains("the image listing names image-Dockerfile.json"),
                absent.getMessage()
            ),
            () -> assertTrue(
                Objects.requireNonNull(malformed.getMessage()).contains("is not the contract 2 list"), malformed
                    .getMessage()
            )
        );
    }

    @Test
    void failsOnAnImageWhoseContentsOrVersionsWereNotRead() {
        NpmEvidence node = this.node();
        this.write(node, ImageEvidence.RESULT, "{\"evidence\": [\"image-Dockerfile.json\"]}");
        for (String field : List.of("contents", "versions")) {
            this.write(node, "image-Dockerfile.json", LISTED.replace('"' + field + '"', "\"other\""));
            assertThrows(IllegalStateException.class, () -> ImageEvidence.of(ImageSource.of(node)), field);
        }
    }

    @SneakyThrows
    private NpmEvidence node() {
        Path results = Files.createDirectories(this.directory.resolve("target/airness/node/projects/web"));
        return new NpmEvidence("com.example:shop:pom:1", "web", this.directory.resolve("web"), results);
    }

    @SneakyThrows
    private void write(NpmEvidence node, String name, String content) {
        Files.writeString(node.results().resolve(name), content);
    }
}

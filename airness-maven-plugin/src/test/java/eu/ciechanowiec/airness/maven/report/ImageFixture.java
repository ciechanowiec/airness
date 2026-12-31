package eu.ciechanowiec.airness.maven.report;

import com.fasterxml.jackson.databind.JsonNode;
import eu.ciechanowiec.airness.maven.NpmFixture;
import eu.ciechanowiec.airness.maven.image.ImageEvidence;
import eu.ciechanowiec.airness.maven.report.evidence.ReportJson;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import lombok.SneakyThrows;
import lombok.experimental.UtilityClass;
import org.apache.maven.project.MavenProject;

/**
 * A module whose node project holds a Dockerfile, with the list the image gate made of the image it builds.
 */
@UtilityClass
final class ImageFixture {

    static MavenProject module(Path directory, JsonNode sbom, String dockerfile) {
        MavenProject project = NpmFixture.module(directory, true);
        list(directory, sbom, dockerfile);
        return project;
    }

    @SneakyThrows
    private static void list(Path directory, JsonNode sbom, String dockerfile) {
        Files.writeString(directory.resolve("web/Dockerfile"), dockerfile);
        Path results = directory.resolve("target/airness/node/projects/web");
        Files.writeString(results.resolve(ImageEvidence.RESULT), "{\"evidence\": [\"image-Dockerfile.json\"]}");
        ReportJson.write(results.resolve("image-Dockerfile.json"), evidence(sbom));
    }

    static Map<String, Object> evidence(JsonNode sbom) {
        return Map.of(
            "contract", 2, "dockerfile", "Dockerfile", "sbom", sbom, "contents", "", "versions", Map.of()
        );
    }
}

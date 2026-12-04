package eu.ciechanowiec.airness.maven.image;

import com.fasterxml.jackson.databind.JsonNode;
import eu.ciechanowiec.airness.maven.npm.NpmEvidence;
import eu.ciechanowiec.airness.maven.report.evidence.ReportJson;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * The packages one image held, as the {@code image} gate of a node project, or the closing step for a module's own
 * Dockerfiles, listed them beside its result before removing the image.
 *
 * <p>Each names every file it wrote in its result's evidence, and those are the files read here: a file an
 * earlier run left behind is cleared before the listing runs, so it cannot stand in for an image this run built. A
 * listed file that is missing or malformed fails the check that reads it, never an empty image that passes.
 *
 * @param dockerfile the Dockerfile that built the image, relative to its source's directory
 * @param file       the Dockerfile itself
 * @param sbom       Trivy's CycloneDX document of what the image holds
 */
public record ImageEvidence(String dockerfile, Path file, JsonNode sbom) {

    /**
     * The result file a listing writes beside its evidence.
     */
    public static final String RESULT = "image.json";

    /**
     * The contract every list of an image's packages is written to.
     */
    static final int CONTRACT = 1;

    /**
     * The prefix of every list's file name.
     */
    static final String PREFIX = "image-";

    /**
     * The images listed for one source.
     *
     * @param project where the images were listed
     * @return the images, or empty when no result was written, as by a build that never reached the listing
     * @throws IllegalStateException when a listed file is missing or is not the contract this reads
     */
    public static Optional<List<ImageEvidence>> of(ImageSource project) {
        Path result = project.results().resolve(RESULT);
        if (!Files.isRegularFile(result)) {
            return Optional.empty();
        }
        return Optional.of(
            ReportJson.read(result).path("evidence").valueStream().map(JsonNode::asText)
                .filter(name -> name.startsWith(PREFIX)).map(name -> read(project, name)).toList()
        );
    }

    private static ImageEvidence read(ImageSource project, String name) {
        Path path = project.results().resolve(name);
        if (!Files.isRegularFile(path)) {
            throw new IllegalStateException(
                project.subject() + ": the image listing names " + name + ", which is not at " + path
            );
        }
        JsonNode document = ReportJson.read(path);
        JsonNode sbom = document.path("sbom");
        String dockerfile = document.path("dockerfile").asText();
        if (
            document.path(NpmEvidence.CONTRACT_FIELD).asInt() != CONTRACT || dockerfile.isEmpty()
                || !NpmEvidence.CYCLONEDX.equals(sbom.path(NpmEvidence.FORMAT).asText())
        ) {
            throw new IllegalStateException(
                project.subject() + ": " + name + " is not the contract " + CONTRACT + " list of an image's packages,"
                    + " which names its Dockerfile and holds a CycloneDX document"
            );
        }
        return new ImageEvidence(dockerfile, project.directory().resolve(dockerfile).normalize(), sbom);
    }
}

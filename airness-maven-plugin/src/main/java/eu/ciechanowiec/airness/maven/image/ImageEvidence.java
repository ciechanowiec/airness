package eu.ciechanowiec.airness.maven.image;

import com.fasterxml.jackson.databind.JsonNode;
import eu.ciechanowiec.airness.maven.npm.NpmEvidence;
import eu.ciechanowiec.airness.maven.report.evidence.ReportJson;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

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
 * @param sbom       Trivy's CycloneDX document of what the image holds, completed as {@link ImageListing} describes
 */
public record ImageEvidence(String dockerfile, Path file, JsonNode sbom) {

    /**
     * The result file a listing writes beside its evidence.
     */
    public static final String RESULT = "image.json";

    /**
     * The key of the result's verdict, which the {@code image} gate writes alike.
     */
    static final String STATUS = "status";

    /**
     * The verdict of a listing that could not list every image.
     */
    static final String FAILED = "failed";

    /**
     * The contract every list of an image's packages is written to: the Dockerfile, Trivy's document, the lines the
     * image's files were read as, and what each runtime the image holds printed for its version, by its path.
     */
    static final int CONTRACT = 2;

    /**
     * The key of the lines the image's files were read as.
     */
    static final String CONTENTS = "contents";

    /**
     * The key of what each runtime printed for its version.
     */
    static final String VERSIONS = "versions";

    /**
     * The prefix of every list's file name.
     */
    static final String PREFIX = "image-";

    /**
     * Whether every image of a source was listed, so what its images hold is known in full.
     *
     * @param project where the images were listed
     * @param ships   whether the source holds a Dockerfile
     * @return whether the listing passed, or there was none to make
     */
    public static boolean complete(ImageSource project, boolean ships) {
        Path result = project.results().resolve(RESULT);
        return Files.isRegularFile(result) ? !FAILED.equals(ReportJson.read(result).path(STATUS).asText()) : !ships;
    }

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
        boolean listed = document.path(NpmEvidence.CONTRACT_FIELD).asInt() == CONTRACT && !dockerfile.isEmpty()
            && NpmEvidence.CYCLONEDX.equals(sbom.path(NpmEvidence.FORMAT).asText());
        if (listed && read(document)) {
            return new ImageEvidence(
                dockerfile, project.directory().resolve(dockerfile).normalize(), listing(sbom, document).document()
            );
        }
        throw new IllegalStateException(
            project.subject() + ": " + name + " is not the contract " + CONTRACT + " list of an image's packages,"
                + " which names its Dockerfile and holds a CycloneDX document, the contents of the image and the"
                + " versions of its runtimes"
        );
    }

    // Whether the files of the image were read, and each runtime found among them was asked for its version.
    private static boolean read(JsonNode document) {
        return document.path(CONTENTS).isTextual() && document.path(VERSIONS).isObject();
    }

    private static ImageListing listing(JsonNode sbom, JsonNode document) {
        Map<String, String> versions = document.path(VERSIONS).properties().stream()
            .collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, entry -> entry.getValue().asText()));
        return new ImageListing(sbom, document.path(CONTENTS).asText(), versions);
    }
}

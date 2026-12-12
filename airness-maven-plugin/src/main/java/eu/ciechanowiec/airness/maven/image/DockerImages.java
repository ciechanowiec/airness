package eu.ciechanowiec.airness.maven.image;

import com.fasterxml.jackson.databind.JsonNode;
import eu.ciechanowiec.airness.maven.npm.NpmEvidence;
import eu.ciechanowiec.airness.maven.report.evidence.ReportJson;
import eu.ciechanowiec.airness.maven.scanner.HostDocker;
import eu.ciechanowiec.airness.maven.scanner.ScannerProcess;
import eu.ciechanowiec.airness.maven.scanner.ScannerTools;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import lombok.SneakyThrows;

/**
 * Lists what an image holds, builds and removes a module's own, and finds what a tag of a registry image names today,
 * through the host's Docker client.
 *
 * <p>The packages are listed the way the {@code image} gate lists a built image's: the image is saved to a file and
 * handed to the pinned scanner on its standard input, in a container with no network, no capability and no mount,
 * which writes Trivy's CycloneDX document and judges nothing.
 *
 * @param scanner the scanner image the installed harness pins
 * @param docker  the host's Docker client
 */
public record DockerImages(String scanner, HostDocker docker) {

    /**
     * The Docker client, as the path names its executable and the toolchain manifest names the tool.
     */
    public static final String DOCKER = "docker";
    private static final String DIGEST_SEPARATOR = "@";
    // What runs inside the scanner image, as the image gate runs it: no vulnerability database is read, and Java
    // archives are left to the dependency scan.
    private static final String TRIVY_SCRIPT = "cat > /tmp/image.tar && exec trivy image --quiet --skip-version-check"
        + " --disable-telemetry --input /tmp/image.tar --format cyclonedx --skip-files '**/*.jar'"
        + " --skip-files '**/*.war' --skip-files '**/*.ear'";

    /**
     * The installed harness's scanner on the host's Docker client.
     *
     * @return the images
     */
    public static DockerImages system() {
        return new DockerImages(ScannerTools.image("trivy"), HostDocker.system());
    }

    /**
     * Builds the image of a Dockerfile under a tag of the caller's own. What the build prints is kept out of the log
     * unless it fails, when the failure names it.
     *
     * @param dockerfile the Dockerfile
     * @param context    the build context
     * @param tag        the tag the image is built under
     * @throws IllegalStateException when the build fails
     */
    void build(Path dockerfile, Path context, String tag) {
        this.docker.run(
            List.of(DOCKER, "build", "--quiet", "--file", dockerfile.toString(), "--tag", tag, context.toString()),
            Optional.empty()
        );
    }

    /**
     * Removes an image this machine holds, and does nothing for one it does not.
     *
     * @param tag the image
     */
    void remove(String tag) {
        this.docker.succeeds(List.of(DOCKER, "image", "rm", "--force", tag));
    }

    /**
     * Lists the packages an image holds. An image this machine already holds is read as it is, since that is the one a
     * build here used. Any other is pulled first.
     *
     * @param reference the image
     * @return Trivy's CycloneDX document of it
     * @throws IllegalStateException when the image cannot be pulled, saved or listed
     */
    @SneakyThrows
    public JsonNode packages(String reference) {
        List<String> inspect = List.of(DOCKER, "image", "inspect", reference);
        if (!this.docker.succeeds(inspect)) {
            this.docker.run(List.of(DOCKER, "pull", "--quiet", reference), Optional.empty());
        }
        Path directory = Files.createTempDirectory("airness-image-");
        Path archive = directory.resolve("image.tar");
        try {
            this.docker.run(List.of(DOCKER, "save", "--output", archive.toString(), reference), Optional.empty());
            String listed = this.docker.run(
                Stream.concat(
                    ScannerProcess.HARDENED_RUN.stream(),
                    Stream.of(
                        "--interactive", "--network", "none", "--entrypoint", "sh", this.scanner, "-c", TRIVY_SCRIPT
                    )
                ).toList(), Optional.of(archive)
            );
            JsonNode document = ReportJson.parse(listed);
            if (!NpmEvidence.CYCLONEDX.equals(document.path(NpmEvidence.FORMAT).asText())) {
                throw new IllegalStateException("The scanner listed no CycloneDX document for " + reference);
            }
            return document;
        } finally {
            delete(archive, directory);
        }
    }

    /**
     * The image a tag names in its registry today, pinned by the digest it resolves to.
     *
     * @param tagged the repository and tag, without a digest, such as {@code node:26.8.2-alpine}
     * @return the tag with the digest it names now, such as {@code node:26.8.2-alpine@sha256:...}
     * @throws IllegalStateException when the tag cannot be pulled or names no digest
     */
    String current(String tagged) {
        this.docker.run(List.of(DOCKER, "pull", "--quiet", tagged), Optional.empty());
        JsonNode digests = ReportJson.parse(
            this.docker.run(
                List.of(DOCKER, "image", "inspect", "--format", "{{json .RepoDigests}}", tagged), Optional.empty()
            )
        );
        return digests.valueStream().map(JsonNode::asText).filter(entry -> entry.contains(DIGEST_SEPARATOR))
            .map(entry -> tagged + entry.substring(entry.indexOf(DIGEST_SEPARATOR))).findFirst()
            .orElseThrow(() -> new IllegalStateException("Docker records no registry digest for " + tagged));
    }

    private static void delete(Path archive, Path directory) {
        try {
            Files.deleteIfExists(archive);
            Files.deleteIfExists(directory);
        } catch (IOException exception) {
            throw new UncheckedIOException("The saved image could not be removed: " + archive, exception);
        }
    }
}

package eu.ciechanowiec.airness.maven.image;

import com.fasterxml.jackson.databind.JsonNode;
import eu.ciechanowiec.airness.maven.npm.NpmEvidence;
import eu.ciechanowiec.airness.maven.report.evidence.ReportJson;
import eu.ciechanowiec.airness.maven.scanner.HostDocker;
import eu.ciechanowiec.airness.maven.scanner.ScannerProcess;
import eu.ciechanowiec.airness.maven.scanner.ScannerTools;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.SneakyThrows;

/**
 * Lists what an image holds, builds and removes a module's own, and finds what a tag of a registry image names today,
 * through the host's Docker client.
 *
 * <p>The packages are listed the way the {@code image} gate lists a built image's: the image is saved to a file and
 * handed to the pinned scanner on its standard input, in a container with no network, no capability and no mount,
 * which writes Trivy's CycloneDX document and judges nothing. The files of the image, exported from a container that
 * never starts, are then read in the same way for what the scanner leaves out, and each Node.js or Java found there is
 * run once, with no network, to print its version.
 *
 * @param scanner the scanner image the installed harness pins
 * @param docker  the host's Docker client
 */
public record DockerImages(String scanner, HostDocker docker) {

    /**
     * The Docker client, as the path names its executable and the toolchain manifest names the tool.
     */
    public static final String DOCKER = "docker";
    /**
     * What lists an image's packages in the scanner's container, which the {@code image} gate runs alike: no
     * vulnerability database is read, and Java archives are left to the dependency scan.
     */
    public static final String PACKAGES_SCRIPT = "cat > /tmp/image.tar && exec trivy image --quiet"
        + " --skip-version-check --disable-telemetry --input /tmp/image.tar --format cyclonedx"
        + " --skip-files '**/*.jar' --skip-files '**/*.war' --skip-files '**/*.ear'";
    private static final String DIGEST_SEPARATOR = "@";
    private static final String CONTENTS_RESOURCE = "/eu/ciechanowiec/airness/image/image-contents.sh";
    private static final String IMAGE = "image";
    private static final String INSPECT = "inspect";
    private static final String OUTPUT = "--output";
    private static final String NETWORK = "--network";
    private static final String NONE = "none";
    private static final String ENTRYPOINT = "--entrypoint";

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
        this.docker.succeeds(List.of(DOCKER, IMAGE, "rm", "--force", tag));
    }

    /**
     * Lists what an image holds. An image this machine already holds is read as it is, since that is the one a
     * build here used. Any other is pulled first.
     *
     * @param reference the image
     * @return Trivy's CycloneDX document of it, completed as {@link ImageListing} describes
     * @throws IllegalStateException when the image cannot be pulled, saved or listed
     */
    public JsonNode packages(String reference) {
        return this.listing(reference).document();
    }

    /**
     * Reads what an image holds: the packages the scanner lists, what the script reads from its files, and what each
     * runtime the script found prints for its version.
     *
     * @param reference the image
     * @return the listing
     * @throws IllegalStateException when the image cannot be pulled, saved, listed or run
     */
    @SneakyThrows
    ImageListing listing(String reference) {
        if (!this.docker.succeeds(List.of(DOCKER, IMAGE, INSPECT, reference))) {
            this.docker.run(List.of(DOCKER, "pull", "--quiet", reference), Optional.empty());
        }
        Path directory = Files.createTempDirectory("airness-image-");
        Path image = directory.resolve("image.tar");
        Path files = directory.resolve("files.tar");
        try {
            JsonNode sbom = this.scanned(reference, image);
            Files.deleteIfExists(image);
            String contents = this.contents(reference, files);
            return new ImageListing(
                sbom, contents, ImageListing.runtimes(contents).stream().distinct()
                    .collect(Collectors.toUnmodifiableMap(path -> path, path -> this.version(reference, path)))
            );
        } finally {
            delete(image, files, directory);
        }
    }

    private JsonNode scanned(String reference, Path archive) {
        this.docker.run(List.of(DOCKER, "save", OUTPUT, archive.toString(), reference), Optional.empty());
        JsonNode document = ReportJson.parse(this.scanner(PACKAGES_SCRIPT, archive));
        if (!NpmEvidence.CYCLONEDX.equals(document.path(NpmEvidence.FORMAT).asText())) {
            throw new IllegalStateException("The scanner listed no CycloneDX document for " + reference);
        }
        return document;
    }

    // The files of the image as a container of it would see them, exported from one that is created and never started.
    private String contents(String reference, Path archive) {
        // An image that names no command needs one to be created, which nothing runs.
        String container = this.docker.run(List.of(DOCKER, "create", reference, "/airness"), Optional.empty()).strip();
        try {
            this.docker.run(List.of(DOCKER, "export", OUTPUT, archive.toString(), container), Optional.empty());
            return this.scanner(contentsScript(), archive);
        } finally {
            this.discard(container);
        }
    }

    private String scanner(String script, Path input) {
        return this.docker.run(
            Stream.concat(
                ScannerProcess.HARDENED_RUN.stream(),
                Stream.of("--interactive", NETWORK, NONE, ENTRYPOINT, "sh", this.scanner, "-c", script)
            ).toList(), Optional.of(input)
        );
    }

    // What a runtime prints for its version, run in the image that holds it, which nobody may have reviewed. So the run
    // has no network, writes nothing and is held to a share of the machine, and its container is removed even when the
    // run is given up. The options an image sets for its application, which can load code of the application's, are
    // emptied.
    private String version(String reference, String path) {
        String name = "airness-runtime-" + UUID.randomUUID();
        try {
            return this.docker.run(
                Stream.concat(
                    ScannerProcess.HARDENED_RUN.stream(),
                    Stream.of(
                        "--name", name, NETWORK, NONE, "--read-only", "--memory", "512m", "--pids-limit", "256",
                        "--env",
                        "NODE_OPTIONS=", "--env", "_JAVA_OPTIONS=", "--env", "JAVA_TOOL_OPTIONS=", "--env",
                        "JDK_JAVA_OPTIONS=", ENTRYPOINT, path, reference, "--version"
                    )
                ).toList(), Optional.empty()
            );
        } finally {
            this.discard(name);
        }
    }

    // Docker answers with a failure where the container is gone already, which is what its removal is for.
    private void discard(String container) {
        this.docker.succeeds(List.of(DOCKER, "rm", "--force", "--volumes", container));
    }

    /**
     * The script that reads an image's exported files in the scanner's container, which the {@code image} gate runs
     * alike.
     *
     * @return the script
     * @throws IllegalStateException when the plugin carries none
     */
    public static String contentsScript() {
        URL resource = Optional.ofNullable(DockerImages.class.getResource(CONTENTS_RESOURCE))
            .orElseThrow(() -> new IllegalStateException("The plugin jar carries no " + CONTENTS_RESOURCE));
        try (InputStream script = resource.openStream()) {
            return new String(script.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not read " + CONTENTS_RESOURCE, exception);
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
                List.of(DOCKER, IMAGE, INSPECT, "--format", "{{json .RepoDigests}}", tagged), Optional.empty()
            )
        );
        return digests.valueStream().map(JsonNode::asText).filter(entry -> entry.contains(DIGEST_SEPARATOR))
            .map(entry -> tagged + entry.substring(entry.indexOf(DIGEST_SEPARATOR))).findFirst()
            .orElseThrow(() -> new IllegalStateException("Docker records no registry digest for " + tagged));
    }

    private static void delete(Path... files) {
        for (Path file : files) {
            try {
                Files.deleteIfExists(file);
            } catch (IOException exception) {
                throw new UncheckedIOException("The saved image could not be removed: " + file, exception);
            }
        }
    }
}

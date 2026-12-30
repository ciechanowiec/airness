package eu.ciechanowiec.airness.maven.image;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.Repository;
import eu.ciechanowiec.airness.maven.ContainerTools;
import eu.ciechanowiec.airness.maven.RepositoryProjects;
import eu.ciechanowiec.airness.maven.npm.NpmEvidence;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.Collection;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.apache.maven.project.MavenProject;
import org.eclipse.aether.SessionData;

/**
 * Lists the packages of the images a module ships from the Dockerfiles in its own base directory, which no
 * {@code image} gate builds because no node project holds them, such as the image of a Java service.
 *
 * <p>It runs in the closing step of Extended verification, and before a compliance report written on its own, once
 * every module is packaged, so a Dockerfile that copies the archive of another module builds too. Each image is built
 * with the module's base directory as its context,
 * listed by the pinned scanner the way the {@code image} gate lists one, and removed. The lists are written where the
 * compliance report reads the gate's, so the same lookup judges every shipped image.
 *
 * <p>Only the base directory is read. A Dockerfile deeper in a module is a fixture or a template rather than an image
 * the module ships, and a base directory that is itself a node project is left to its {@code image} gate.
 *
 * @param docker the host's Docker client and the pinned scanner
 */
public record ModuleImages(DockerImages docker) {

    /**
     * A Dockerfile's name: {@code Dockerfile}, {@code Dockerfile.<name>} or {@code <name>.Dockerfile}.
     */
    public static final Pattern DOCKERFILE = Pattern.compile("^(?:Dockerfile(?:\\..+)?|.+\\.[Dd]ockerfile)$");

    private static final int TAG_BYTES = 6;
    private static final Pattern UNSAFE_NAME = Pattern.compile("[^A-Za-z0-9.]+");
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final SecureRandom RANDOM = new SecureRandom();

    /**
     * The Dockerfiles a module ships images from: those a commit would carry in its own base directory, unless that
     * directory is one of its node projects. A harness parent ships none.
     *
     * @param project the module
     * @return the Dockerfiles, sorted
     */
    public static List<Path> dockerfiles(MavenProject project) {
        Path base = project.getBasedir().toPath().toAbsolutePath().normalize();
        boolean node = NpmEvidence.directories(project).stream()
            .anyMatch(directory -> directory.toAbsolutePath().normalize().equals(base));
        if (RepositoryProjects.harnessParent(project) || node) {
            return List.of();
        }
        return Repository.committableFiles(base).orElse(List.of()).stream()
            .filter(file -> base.equals(file.getParent()))
            .filter(file -> DOCKERFILE.matcher(String.valueOf(file.getFileName())).matches())
            .sorted().toList();
    }

    /**
     * Lists the images every module ships from its own base directory, through the host's Docker client and the
     * pinned scanner, which is recorded as a tool the build ran when it listed any.
     *
     * @param projects the modules, each packaged already
     * @param data     session-scoped resolver data
     * @return the images that could not be listed, as one verdict
     */
    public static Findings listEvery(Collection<MavenProject> projects, SessionData data) {
        return new ModuleImages(DockerImages.system()).list(projects, data);
    }

    /**
     * Lists the images every module ships from its own base directory.
     *
     * @param projects the modules, each packaged already
     * @param data     session-scoped resolver data
     * @return the images that could not be listed, as one verdict
     */
    Findings list(Collection<MavenProject> projects, SessionData data) {
        if (projects.stream().map(ModuleImages::dockerfiles).anyMatch(files -> !files.isEmpty())) {
            ContainerTools.ran(data, this.docker.scanner());
        }
        return new Findings(
            "Images built from the Dockerfiles in a module's base directory that could not be listed",
            projects.stream().flatMap(project -> this.list(project).stream()).toList()
        );
    }

    /**
     * Builds, lists and removes the image of every Dockerfile a module ships from, after clearing every list an
     * earlier run left.
     *
     * @param project the module
     * @return why an image could not be listed, one line for each Dockerfile, none when every one was
     */
    List<String> list(MavenProject project) {
        ImageSource source = ImageSource.of(project);
        clear(source.results());
        List<Path> dockerfiles = dockerfiles(project);
        if (dockerfiles.isEmpty()) {
            return List.of();
        }
        List<Listing> listings = dockerfiles.stream().map(dockerfile -> this.listing(source, dockerfile)).toList();
        ObjectNode result = JSON.createObjectNode();
        result.putArray("evidence").addAll(
            listings.stream().flatMap(listing -> listing.evidence().stream()).map(JSON.getNodeFactory()::textNode)
                .toList()
        );
        List<String> problems = listings.stream().flatMap(listing -> listing.problem().stream()).toList();
        result.put(ImageEvidence.STATUS, problems.isEmpty() ? "passed" : ImageEvidence.FAILED);
        write(source.results().resolve(ImageEvidence.RESULT), result);
        return problems;
    }

    private Listing listing(ImageSource source, Path dockerfile) {
        String relative = source.directory().relativize(dockerfile).toString();
        String tag = "airness-image-" + HexFormat.of().formatHex(bytes()) + ":verification";
        try {
            this.docker.build(dockerfile, source.directory(), tag);
            ObjectNode document = document(relative, this.docker.listing(tag));
            String name = ImageEvidence.PREFIX + UNSAFE_NAME.matcher(relative).replaceAll("-") + ".json";
            write(source.results().resolve(name), document);
            return new Listing(Optional.of(name), Optional.empty());
        } catch (IllegalStateException | UncheckedIOException exception) {
            return new Listing(
                Optional.empty(),
                Optional.of(
                    source.module() + ": " + relative + ": the image could not be built and listed: "
                        + exception.getMessage()
                )
            );
        } finally {
            this.docker.remove(tag);
        }
    }

    // The list of one image's packages, in the contract the image gate writes it to.
    private static ObjectNode document(String dockerfile, ImageListing listing) {
        ObjectNode document = JSON.createObjectNode();
        document.put(NpmEvidence.CONTRACT_FIELD, ImageEvidence.CONTRACT);
        document.put("dockerfile", dockerfile);
        document.set("sbom", listing.sbom());
        document.put(ImageEvidence.CONTENTS, listing.contents());
        document.set(ImageEvidence.VERSIONS, JSON.valueToTree(listing.versions()));
        return document;
    }

    private static byte[] bytes() {
        byte[] bytes = new byte[TAG_BYTES];
        RANDOM.nextBytes(bytes);
        return bytes;
    }

    private static void write(Path file, JsonNode document) {
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, document.toPrettyString());
        } catch (IOException exception) {
            throw new UncheckedIOException("The list of an image's packages cannot be written: " + file, exception);
        }
    }

    private static void clear(Path directory) {
        if (!Files.isDirectory(directory)) {
            return;
        }
        try (Stream<Path> files = Files.list(directory)) {
            for (Path file : files.toList()) {
                Files.delete(file);
            }
        } catch (IOException exception) {
            throw new UncheckedIOException("The lists an earlier run left cannot be cleared: " + directory, exception);
        }
    }

    /**
     * What listing one Dockerfile's image came back with: the file its list was written to, or why there is none.
     *
     * @param evidence the list's file name
     * @param problem  why the image could not be listed
     */
    private record Listing(Optional<String> evidence, Optional<String> problem) {
    }
}

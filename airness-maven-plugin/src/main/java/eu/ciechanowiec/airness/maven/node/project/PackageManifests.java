package eu.ciechanowiec.airness.maven.node.project;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import eu.ciechanowiec.airness.governance.node.PackageManifest;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;

/**
 * Reads what a {@code package.json} declares that an instruction file may name.
 */
@UtilityClass
public final class PackageManifests {

    static final List<String> INSTALLED = List.of("dependencies", "devDependencies", "optionalDependencies");
    private static final String PEERS = "peerDependencies";

    /**
     * The manifest in a directory.
     *
     * @param directory the directory
     * @return its scripts and dependencies, or empty where it holds no {@code package.json}
     */
    public static Optional<PackageManifest> in(Path directory) {
        Path file = directory.resolve(NodeManifests.MANIFEST);
        if (!Files.isRegularFile(file)) {
            return Optional.empty();
        }
        JsonNode document = read(file)
            .filter(JsonNode::isObject)
            .orElseThrow(
                () -> new IllegalStateException(file + " is not a JSON object, so its scripts cannot be read")
            );
        return Optional.of(
            new PackageManifest(
                keys(document.path("scripts")),
                Stream.concat(INSTALLED.stream(), Stream.of(PEERS))
                    .map(document::path)
                    .flatMap(node -> keys(node).stream())
                    .collect(Collectors.toUnmodifiableSet()),
                INSTALLED.stream()
                    .map(document::path)
                    .flatMap(node -> keys(node).stream())
                    .collect(Collectors.toUnmodifiableSet())
            )
        );
    }

    /**
     * Every dependency a manifest installs, under the section that declares it. A file another check refuses as
     * unreadable declares nothing here, so it is reported once.
     *
     * @param manifest the text of the manifest
     * @return the section, the name and the specifier of each, in file order within a section
     */
    static Stream<Declaration> installed(String manifest) {
        JsonNode document = lenient(manifest);
        return INSTALLED.stream().flatMap(
            section -> document.path(section).propertyStream()
                .map(entry -> new Declaration(section, entry.getKey(), entry.getValue().asText()))
        );
    }

    private static JsonNode lenient(String manifest) {
        ObjectMapper mapper = new ObjectMapper();
        try {
            return mapper.readTree(manifest);
        } catch (JsonProcessingException _) {
            return mapper.missingNode();
        }
    }

    private static Optional<JsonNode> read(Path file) {
        try {
            return Optional.ofNullable(new ObjectMapper().readTree(file.toFile()));
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not read " + file, exception);
        }
    }

    private static Set<String> keys(JsonNode node) {
        return node.isObject()
            ? node.propertyStream().map(Map.Entry::getKey).collect(Collectors.toUnmodifiableSet())
            : Set.of();
    }

    /**
     * A dependency a manifest installs.
     *
     * @param section   the section that declares it
     * @param name      the name it is declared by
     * @param specifier what it asks for
     */
    public record Declaration(String section, String name, String specifier) {
    }
}

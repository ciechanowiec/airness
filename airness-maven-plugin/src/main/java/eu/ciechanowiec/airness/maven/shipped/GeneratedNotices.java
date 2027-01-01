package eu.ciechanowiec.airness.maven.shipped;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import eu.ciechanowiec.airness.governance.artifact.ArtifactNotices;
import eu.ciechanowiec.airness.governance.notices.ProductLicense;
import eu.ciechanowiec.airness.governance.notices.ThirdPartyNotices;
import eu.ciechanowiec.airness.maven.npm.NpmEvidence;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.SneakyThrows;

/**
 * The third-party notices a module's build generated, and the components file beside them that the checks of the
 * finished product read.
 *
 * <p>Both are written under {@code target/airness/notices}. {@code components.json} names each component with the
 * license the product ships it under and whether that license is the GNU Lesser General Public License whatever it
 * chooses, and locates it: a Maven component by its archive, an npm package by its node project, name and version. Each
 * entry also holds what the SBOM says of the component, which {@link ListedComponent} reads.
 * The finished-archive check and the node build gate read it rather than judging the licenses again, so what they
 * enforce is what the notices say. It also names the module's compiled output when the module's archive packs it,
 * where the node build gate looks for files a development-only npm package supplied.
 */
public final class GeneratedNotices {

    /**
     * The directory of the generated files, relative to the module's build directory.
     */
    public static final String DIRECTORY = "airness/notices";

    static final String ARCHIVE = "archive";
    static final String KIND = "kind";
    static final String NAME = "name";
    static final String LGPL = "lgplOnly";
    static final String MAVEN = "maven";
    static final String NPM = "npm";
    static final String FILE = "file";
    static final String DECLARED = "declared";
    static final String DIGEST = "fileDigest";
    static final String FILE_NAME = "fileName";
    private static final String LIST = "components";
    private static final String COMPONENTS = "components.json";
    private static final String OUTPUTS = "outputs";
    private static final String PACKED = "PACKED-NOTICES.txt";
    private static final ObjectMapper JSON = new ObjectMapper();

    private final Path directory;

    /**
     * Names the build directory the files are written under.
     *
     * @param build the module's build directory
     */
    public GeneratedNotices(Path build) {
        this.directory = build.resolve(DIRECTORY);
    }

    /**
     * The generated notices file.
     *
     * @return its path, which exists only when the module ships a third-party component
     */
    public Path notices() {
        return this.directory.resolve(ThirdPartyNotices.FILE);
    }

    /**
     * The notices the module's archive was packed with. They are the generated ones, unless the build learned after
     * packing the archive what else the module ships, as it does from the production build of a Next.js application.
     *
     * @return their path, which exists only when the notices do
     */
    private Path packed() {
        Path earlier = this.directory.resolve(PACKED);
        return Files.isRegularFile(earlier) ? earlier : this.notices();
    }

    /**
     * Keeps the notices the archive was packed with, before they are generated again.
     */
    @SneakyThrows
    void keepPacked() {
        if (Files.isRegularFile(this.notices()) && !Files.exists(this.directory.resolve(PACKED))) {
            Files.copy(this.notices(), this.directory.resolve(PACKED));
        }
    }

    /**
     * Forgets the notices an earlier build packed.
     */
    @SneakyThrows
    void forgetPacked() {
        Files.deleteIfExists(this.directory.resolve(PACKED));
    }

    /**
     * Copies the notices and the product license into the outputs that carry them to a container image.
     *
     * @param outputs the directories, each skipped when the build left none there
     */
    void carry(List<Path> outputs) {
        outputs.stream().filter(Files::isDirectory).forEach(
            output -> Stream.of(this.notices(), this.productLicense()).filter(Files::isRegularFile)
                .forEach(file -> copy(file, output.resolve(file.getFileName())))
        );
    }

    @SneakyThrows
    private static void copy(Path file, Path target) {
        Files.copy(file, target, StandardCopyOption.REPLACE_EXISTING);
    }

    /**
     * The generated product license, written beside the notices.
     *
     * @return its path, which exists only when the notices do
     */
    public Path productLicense() {
        return this.directory.resolve(ProductLicense.FILE);
    }

    /**
     * What the finished-archive check reads: the notices and the LGPL-only Maven archives.
     *
     * @param thirdParty  the archives of the module's resolved dependencies outside its own group
     * @param relocations the package prefixes the module's packaging renames
     * @return the generated data, with no notices and no LGPL archive when the build generated none
     * @throws UncheckedIOException when the generated files cannot be read
     */
    public ArtifactNotices artifactNotices(List<Path> thirdParty, List<String> relocations) {
        Path components = this.directory.resolve(COMPONENTS);
        if (!Files.isRegularFile(this.notices()) || !Files.isRegularFile(components)) {
            return new ArtifactNotices("", Map.of(), thirdParty, relocations, "");
        }
        try {
            JsonNode document = JSON.readTree(components.toFile());
            Map<Path, String> lgplOnly = document.path(LIST).valueStream()
                .filter(entry -> MAVEN.equals(entry.path(KIND).asText()) && entry.path(LGPL).asBoolean())
                .collect(
                    Collectors.toUnmodifiableMap(
                        entry -> Path.of(entry.path(ARCHIVE).asText()), entry -> entry.path(NAME).asText()
                    )
                );
            return new ArtifactNotices(
                Files.readString(this.packed()), lgplOnly, thirdParty, relocations, textOf(this.productLicense())
            );
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not read the generated notices in " + this.directory, exception);
        }
    }

    // A generated file that a build of an earlier harness, which wrote none, leaves absent reads as empty.
    private static String textOf(Path file) throws IOException {
        return Files.isRegularFile(file) ? Files.readString(file) : "";
    }

    /**
     * Writes the notices, the product license and the components file, or removes all three when the module ships no
     * component.
     *
     * @param text       the notices, empty when there are none
     * @param license    the product license
     * @param components the components file's entries, each a JSON object
     * @param outputs    the directories the module's archive packs whole
     */
    @SneakyThrows
    void write(String text, String license, List<ObjectNode> components, List<Path> outputs) {
        if (components.isEmpty()) {
            Files.deleteIfExists(this.notices());
            Files.deleteIfExists(this.productLicense());
            Files.deleteIfExists(this.directory.resolve(COMPONENTS));
            return;
        }
        Files.createDirectories(this.directory);
        Files.writeString(this.notices(), text);
        Files.writeString(this.productLicense(), license);
        ObjectNode document = JSON.createObjectNode().put(NpmEvidence.CONTRACT_FIELD, 1);
        ArrayNode list = document.putArray(LIST);
        components.forEach(list::add);
        ArrayNode packed = document.putArray(OUTPUTS);
        outputs.forEach(output -> packed.add(output.toString()));
        JSON.writerWithDefaultPrettyPrinter().writeValue(this.directory.resolve(COMPONENTS).toFile(), document);
    }

    /**
     * The components the notices name, as the SBOM lists them.
     *
     * @return the components, none when the module ships no third-party component
     */
    public List<ListedComponent> listed() {
        return this.entries().stream().map(ListedComponent::of).toList();
    }

    /**
     * The entries of the components file.
     *
     * @return the entries, none when the module ships no third-party component
     */
    @SneakyThrows
    List<JsonNode> entries() {
        Path components = this.directory.resolve(COMPONENTS);
        return Files.isRegularFile(components) ? JSON.readTree(components.toFile()).path(LIST).valueStream().toList()
            : List.of();
    }

    static ObjectNode location(String kind) {
        return JSON.createObjectNode().put(KIND, kind);
    }
}

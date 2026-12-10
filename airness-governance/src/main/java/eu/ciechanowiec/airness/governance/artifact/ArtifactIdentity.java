package eu.ciechanowiec.airness.governance.artifact;

import eu.ciechanowiec.airness.governance.Findings;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.jar.JarFile;
import java.util.stream.Stream;

/**
 * A finished archive says which product it is.
 *
 * <p>A reader, a scanner and the product itself at runtime all ask the manifest what an archive is, and an archive
 * whose manifest names only its main class answers nothing: a repackaged product then reads as whichever dependency's
 * files it happens to carry, and the product has to keep its own version in a resource of its own to report it. The
 * inherited configuration of the archive plugin writes {@code Implementation-Title} and {@code Implementation-Version}
 * from the project's model, the shade and Spring Boot plugins keep that manifest, and the version written must be the
 * version the build produced.
 */
public final class ArtifactIdentity {

    private static final String MANIFEST = "META-INF/MANIFEST.MF: ";
    private static final String TITLE = "Implementation-Title";
    private static final String VERSION = "Implementation-Version";

    private final Path artifact;
    private final String version;

    /**
     * Creates the reading of one finished archive's identity.
     *
     * @param artifact the JAR to inspect
     * @param version  the version of the project that produced it
     */
    public ArtifactIdentity(Path artifact, String version) {
        this.artifact = artifact;
        this.version = version;
    }

    /**
     * The one rule, with one offence per missing or wrong attribute.
     *
     * @return the verdict
     */
    public List<Findings> findings() {
        PackagedManifest manifest = this.manifest();
        Optional<String> stated = manifest.attribute(VERSION).map(String::strip).filter(value -> !value.isEmpty());
        return List.of(
            new Findings(
                "JAR manifests that do not state the product's identity (the inherited maven-jar-plugin configuration"
                    + " writes it with addDefaultImplementationEntries)",
                Stream.of(
                    manifest.attribute(TITLE).filter(value -> !value.isBlank()).isPresent()
                        ? Optional.<String>empty() : Optional.of(MANIFEST + TITLE + " is missing"),
                    stated.isEmpty() ? Optional.of(MANIFEST + VERSION + " is missing") : stated
                        .filter(value -> !value.equals(this.version))
                        .map(value -> MANIFEST + VERSION + " is " + value + " rather than " + this.version)
                ).flatMap(Optional::stream).toList()
            )
        );
    }

    private PackagedManifest manifest() {
        try (JarFile jar = new JarFile(this.artifact.toFile())) {
            return PackagedManifest.of(jar);
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not inspect artifact " + this.artifact, exception);
        }
    }
}

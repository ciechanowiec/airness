package eu.ciechanowiec.airness.governance.artifact;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.governance.ArchiveFixture;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A finished archive's manifest names the product and the version the build produced.
 */
class ArtifactIdentityTest {

    private static final String HEADLINE = "JAR manifests that do not state the product's identity (the inherited"
        + " maven-jar-plugin configuration writes it with addDefaultImplementationEntries)";
    private static final String MANIFEST = "META-INF/MANIFEST.MF";

    @TempDir
    private Path directory;

    @Test
    void acceptsAManifestThatNamesTheProductAndTheVersionTheBuildProduced() {
        assertEquals(List.of(), this.offences("Implementation-Title: consumer\nImplementation-Version: 9.4.2\n"));
    }

    @Test
    void namesEachIdentityLineAManifestOmitsOrStatesWrongly() {
        assertEquals(
            List.of(
                "META-INF/MANIFEST.MF: Implementation-Title is missing",
                "META-INF/MANIFEST.MF: Implementation-Version is missing"
            ),
            this.offences("Main-Class: org.sample.Main\n")
        );
        assertEquals(
            List.of("META-INF/MANIFEST.MF: Implementation-Version is 9.4.1 rather than 9.4.2"),
            this.offences("Implementation-Title: consumer\nImplementation-Version: 9.4.1\n")
        );
    }

    @Test
    void readsAnArchiveWithoutAManifestAsOneThatStatesNothing() {
        Path jar = new ArchiveFixture(this.directory).jar(Map.of("org/sample/Main.class", "bytecode"));
        assertEquals(2, ArchiveFixture.offences(new ArtifactIdentity(jar, "9.4.2").findings(), HEADLINE).size());
    }

    private List<String> offences(String attributes) {
        Path jar = new ArchiveFixture(this.directory).jar(Map.of(MANIFEST, "Manifest-Version: 1.0\n" + attributes));
        return ArchiveFixture.offences(new ArtifactIdentity(jar, "9.4.2").findings(), HEADLINE);
    }
}

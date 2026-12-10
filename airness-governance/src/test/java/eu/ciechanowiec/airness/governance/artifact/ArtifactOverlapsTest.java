package eu.ciechanowiec.airness.governance.artifact;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.governance.ArchiveFixture;
import eu.ciechanowiec.airness.governance.ModuleOutput;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A resource two dependencies carry with different bytes is merged, filtered or one of them dropped, rather than
 * whichever the packaging read first kept.
 */
class ArtifactOverlapsTest {

    private static final String HEADLINE = "Dependency resources of which the archive kept one copy (merge them with a"
        + " shade transformer, leave all but one out with a filter, or drop one of the dependencies)";
    private static final String DEFAULTS = "config/defaults.properties";
    private static final String SERVICE = "META-INF/services/org.sample.Codec";

    @TempDir
    private Path directory;

    @Test
    void namesTheDependencyWhoseDifferentCopyTheArchiveDropped() {
        ArchiveFixture fixture = new ArchiveFixture(this.directory);
        Path first = fixture.jar(Map.of(DEFAULTS, "colour=red\n", SERVICE, "org.sample.First\n"));
        Path second = fixture.jar(Map.of(DEFAULTS, "colour=blue\n", SERVICE, "org.sample.Second\n"));
        Path shaded = fixture.jar(
            Map.of(
                DEFAULTS, "colour=red\n", SERVICE, "org.sample.First\n", "META-INF/MANIFEST.MF",
                "Manifest-Version: 1.0\n"
            )
        );
        assertEquals(
            List.of(
                SERVICE + ": the archive keeps the copy of " + first.getFileName() + " and drops the different one of "
                    + second.getFileName(),
                DEFAULTS + ": the archive keeps the copy of " + first.getFileName() + " and drops the different one of "
                    + second.getFileName()
            ),
            this.offences(shaded, first, second)
        );
    }

    /*
     * Identical copies lose nothing, a transformer's merge holds bytes neither dependency carries, and a library's
     * legal and documentation files are the license rules' to judge.
     */
    @Test
    void acceptsIdenticalCopiesMergedResourcesAndForeignFiles() {
        ArchiveFixture fixture = new ArchiveFixture(this.directory);
        Path first = fixture.jar(Map.of(DEFAULTS, "colour=red\n", SERVICE, "org.sample.First\n", "README.md", "one"));
        Path second = fixture.jar(Map.of(DEFAULTS, "colour=red\n", SERVICE, "org.sample.Second\n", "README.md", "two"));
        Path shaded = fixture.jar(
            Map.of(DEFAULTS, "colour=red\n", SERVICE, "org.sample.First\norg.sample.Second\n", "README.md", "one")
        );
        assertEquals(List.of(), this.offences(shaded, first, second));
    }

    @Test
    void leavesTheModulesOwnResourcesAndClassesAlone() {
        ArchiveFixture fixture = new ArchiveFixture(this.directory);
        Path main = fixture.output("main", DEFAULTS, "colour=green\n");
        Path first = fixture.jar(Map.of(DEFAULTS, "colour=red\n", "org/sample/Shared.class", "one"));
        Path second = fixture.jar(Map.of(DEFAULTS, "colour=green\n", "org/sample/Shared.class", "two"));
        Path shaded = fixture.jar(Map.of(DEFAULTS, "colour=green\n", "org/sample/Shared.class", "one"));
        ModuleOutput output = new ModuleOutput(main, this.directory.resolve("test"));
        assertEquals(
            List.of(),
            ArchiveFixture.offences(new ArtifactOverlaps(shaded, output, List.of(first, second)).findings(), HEADLINE)
        );
    }

    private List<String> offences(Path shaded, Path... vendored) {
        ModuleOutput output = new ModuleOutput(this.directory.resolve("main"), this.directory.resolve("test"));
        return ArchiveFixture.offences(new ArtifactOverlaps(shaded, output, List.of(vendored)).findings(), HEADLINE);
    }
}

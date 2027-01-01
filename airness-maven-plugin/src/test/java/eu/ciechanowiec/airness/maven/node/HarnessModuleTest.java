package eu.ciechanowiec.airness.maven.node;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.maven.FixtureProjects;
import eu.ciechanowiec.airness.maven.LocalRepository;
import eu.ciechanowiec.airness.maven.node.project.NodeProjects;
import eu.ciechanowiec.airness.maven.node.project.NodeProjects.NodeProject;
import java.nio.file.Path;
import java.util.List;
import org.apache.maven.project.MavenProject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * What a module of the build needs of a SNAPSHOT harness, read from any module of the reactor and not only from the one
 * being built.
 */
class HarnessModuleTest {

    private static final String SNAPSHOT = "9.8.8-SNAPSHOT";
    private static final String TARBALL = "airness-node-9.8.8-SNAPSHOT.tgz";
    private static final String INSTALLED = "eu/ciechanowiec/airness-node/9.8.8-SNAPSHOT/" + TARBALL;
    private static final String MANIFEST = "{\"devDependencies\": {\"@airness/node\": \"9.8.8-SNAPSHOT\"}}\n";

    @TempDir
    private Path directory;

    @Test
    void namesEachProjectThatWaitsForTheInstalledTarball() {
        HarnessModule needed = this.needed(SNAPSHOT, List.of());
        assertEquals(List.of("first", "second"), needed.projects().stream().map(NodeProject::key).toList());
        assertEquals(List.of(this.directory.resolve(INSTALLED)), needed.tarballs());
        assertFalse(needed.idle());
        Path logs = this.directory.resolve("build");
        assertEquals(
            List.of(
                this.directory.resolve("site/first/pnpm-lock.yaml"), this.directory.resolve(
                    "site/second/pnpm-lock.yaml"
                )
            ),
            needed.locks(List.of(), logs).stream().map(served -> served.lock().file()).toList()
        );
        assertEquals(
            logs.resolve("airness/node-logs/projects/first"),
            needed.locks(List.of(), logs).getFirst().logs(), "each refresh logs beneath the build directory it is given"
        );
    }

    @Test
    void isPackedOnceTheTarballIsThere() {
        assertFalse(this.needed(SNAPSHOT, List.of()).packed(), "a later module of the reactor may pack it yet");
        FixtureProjects.write(this.directory.resolve(INSTALLED), "");
        assertTrue(this.needed(SNAPSHOT, List.of()).packed());
    }

    @Test
    void prefersTheTarballAModuleOfTheReactorPacked() {
        MavenProject packing = built(
            FixtureProjects.project(this.directory.resolve("airness-node"), "airness-node", null)
        );
        Path packed = this.directory.resolve("airness-node/target").resolve(TARBALL);
        FixtureProjects.write(packed, "");
        assertEquals(List.of(packed), this.needed(SNAPSHOT, List.of(packing)).tarballs());
    }

    @Test
    void leavesAProjectToTheRegistryItsSettingsName() {
        FixtureProjects.write(
            this.directory.resolve("site/first/.npmrc"), "@airness:registry=https://registry.example.invalid/\n"
        );
        assertEquals(
            List.of("second"),
            this.needed(SNAPSHOT, List.of()).projects().stream().map(NodeProject::key).toList()
        );
    }

    @Test
    void needsNothingOnceEveryProjectHasARegistryOfItsOwn() {
        List.of("first", "second").forEach(
            project -> FixtureProjects.write(
                this.directory.resolve("site").resolve(project).resolve(".npmrc"),
                "@airness:registry=https://registry.example.invalid/\n"
            )
        );
        HarnessModule needed = this.needed(SNAPSHOT, List.of());
        assertTrue(needed.idle());
        assertEquals(List.of(), needed.tarballs());
    }

    @Test
    void needsNothingOfAReleasedHarness() {
        HarnessModule needed = this.needed("9.8.7", List.of());
        assertTrue(needed.idle());
        assertEquals(List.of(), needed.tarballs());
    }

    private HarnessModule needed(String version, List<MavenProject> reactor) {
        Path site = this.directory.resolve("site");
        MavenProject module = built(
            FixtureProjects.project(site, "site", FixtureProjects.project("airness-parent", version))
        );
        List.of("first", "second").forEach(
            project -> FixtureProjects.write(site.resolve(project).resolve("package.json"), MANIFEST)
        );
        return HarnessModule.of(
            module, NodeProjects.of(site, "first, second"), reactor, LocalRepository.at(this.directory)
        );
    }

    private static MavenProject built(MavenProject module) {
        module.getBuild().setDirectory(module.getBasedir().toPath().resolve("target").toString());
        return module;
    }
}

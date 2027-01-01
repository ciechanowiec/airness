package eu.ciechanowiec.airness.maven.asset;

import static eu.ciechanowiec.airness.maven.FixtureProjects.write;
import static eu.ciechanowiec.airness.maven.asset.RepositorySitesTest.nodeProjects;
import static eu.ciechanowiec.airness.maven.asset.RepositorySitesTest.pom;
import static eu.ciechanowiec.airness.maven.asset.RepositorySitesTest.sorted;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.asset.AssetLocation;
import eu.ciechanowiec.airness.governance.asset.AssetSite;
import eu.ciechanowiec.airness.governance.asset.Layer;
import eu.ciechanowiec.airness.maven.FixtureGit;
import eu.ciechanowiec.airness.maven.shipped.ReportMavenFixture;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The project files the sites are read from are the ones a commit would carry, as Git lists them, without the
 * ones that are data rather than modules, and a project file Maven cannot build stops nothing.
 */
class RepositorySitesSelectionTest {

    private static final String PACKAGE = "package.json";
    private static final String PACKAGE_BODY = "{}\n";
    private static final List<AssetSite> MONOREPO_SITES = List.of(
        AssetSite.root(Set.of(Layer.JAVA, Layer.NODE)),
        new AssetSite("shop/src/main/frontend", AssetLocation.NODE_PROJECT, Set.of(Layer.NODE)),
        new AssetSite("web", AssetLocation.NODE_PROJECT, Set.of(Layer.NODE))
    );

    @TempDir
    private Path directory;

    @Test
    void passesOverAProjectFileMavenCannotBuildRatherThanFailingTheRead() {
        Path root = RepositorySitesTest.monorepo(this.directory);
        write(root.resolve("docs/example/pom.xml"), "");
        write(
            root.resolve("docs/orphan/pom.xml"), pom(
                "<parent><groupId>com.example</groupId><artifactId>absent</artifactId><version>1</version></parent>"
                    + "<artifactId>orphan</artifactId>", nodeProjects(".")
            )
        );
        write(root.resolve("docs/orphan").resolve(PACKAGE), PACKAGE_BODY);
        write(
            root.resolve("docs/governed/pom.xml"), pom(
                "<parent><groupId>eu.ciechanowiec</groupId><artifactId>airness-parent-node</artifactId>"
                    + "<version>0</version></parent><artifactId>governed</artifactId>", ""
            )
        );
        write(
            root.resolve("docs/below/pom.xml"), pom(
                "<parent><groupId>com.example</groupId><artifactId>platform</artifactId><version>9</version>"
                    + "<relativePath/></parent><artifactId>below</artifactId>", ""
            )
        );
        List<LeftOutProject> leftOut = new ArrayList<>();
        try (ReportMavenFixture maven = new ReportMavenFixture(this.directory)) {
            assertEquals(
                MONOREPO_SITES,
                sorted(RepositorySites.read(maven.builder(), maven.request(), root, leftOut::add)),
                "a project file no build of this repository can read carries no stack and stops nothing"
            );
        }
        assertEquals(
            Map.of(
                "docs/example/pom.xml", true, "docs/orphan/pom.xml", false, "docs/below/pom.xml", true,
                "docs/governed/pom.xml", true
            ),
            leftOut.stream().collect(
                Collectors.toMap(project -> project.file().toString(), LeftOutProject::mayCarryLayer)
            ),
            "a file nobody can read and one below a project of the repository may be modules, and a sample is none"
        );
        assertTrue(
            leftOut.stream().anyMatch(project -> project.description().contains("com.example:absent:pom:1")),
            () -> "the reason of Maven is given: " + leftOut
        );
    }

    @Test
    void readsOnlyTheProjectFilesACommitWouldCarry() {
        Path root = RepositorySitesTest.monorepo(this.directory);
        write(root.resolve(".gitignore"), "scratch/\n");
        write(root.resolve("scratch/pom.xml"), "");
        stray(root.resolve("scratch/checkout"));
        stray(root.resolve("nested"));
        FixtureGit.run(root.resolve("nested"), "init", "--quiet");
        try (ReportMavenFixture maven = new ReportMavenFixture(this.directory)) {
            assertEquals(
                MONOREPO_SITES,
                sorted(RepositorySites.read(maven.builder(), maven.request(), root)),
                "an ignored scratch checkout and a repository nested in the clone, such as a worktree, are not modules"
            );
        }
    }

    @Test
    @SneakyThrows
    void passesOverAnIgnoredDirectoryNobodyMayRead() {
        Path root = RepositorySitesTest.monorepo(this.directory);
        write(root.resolve(".gitignore"), "data/\n");
        Path data = root.resolve("data");
        write(data.resolve("pom.xml"), "");
        Set<PosixFilePermission> readable = Files.getPosixFilePermissions(data);
        Files.setPosixFilePermissions(data, Set.of());
        try (ReportMavenFixture maven = new ReportMavenFixture(this.directory)) {
            assertEquals(
                MONOREPO_SITES,
                sorted(RepositorySites.read(maven.builder(), maven.request(), root)),
                "a directory a container owns, which git ignores, is never opened"
            );
        } finally {
            Files.setPosixFilePermissions(data, readable);
        }
    }

    @Test
    void passesOverProjectFilesThatAreTemplatesOrResources() {
        Path root = RepositorySitesTest.monorepo(this.directory);
        write(
            root.resolve("shop/src/it/simple/pom.xml"),
            pom(
                "<groupId>@project.groupId@</groupId><artifactId>@project.artifactId@</artifactId>"
                    + "<version>@project.version@</version>", ""
            )
        );
        write(
            root.resolve("shop/src/main/resources/archetype-resources/pom.xml"),
            pom("<groupId>${groupId}</groupId><artifactId>${artifactId}</artifactId><version>${version}</version>", "")
        );
        stray(root.resolve("shop/src/test/resources/fixture"));
        stray(root.resolve("src/it/consumer"));
        try (ReportMavenFixture maven = new ReportMavenFixture(this.directory)) {
            assertEquals(
                MONOREPO_SITES,
                sorted(RepositorySites.read(maven.builder(), maven.request(), root)),
                "an invoker template, an archetype and a test fixture are data, never modules of this repository"
            );
        }
    }

    @Test
    void refusesARootGitCannotList() {
        Path root = this.directory.resolve("unversioned");
        write(
            root.resolve("pom.xml"), pom(
                "<groupId>com.example</groupId><artifactId>unversioned</artifactId><version>1</version>", ""
            )
        );
        try (ReportMavenFixture maven = new ReportMavenFixture(this.directory)) {
            assertThrows(
                IllegalStateException.class,
                () -> RepositorySites.read(maven.builder(), maven.request(), root),
                "outside a working tree there is no set of committable project files to read"
            );
        }
    }

    /**
     * A valid module that would be a site of its own if it were read: a node project with a package.json.
     */
    private static void stray(Path module) {
        write(
            module.resolve("pom.xml"), pom(
                "<groupId>com.example</groupId><artifactId>stray-" + module.getFileName() + "</artifactId>"
                    + "<version>1</version><packaging>pom</packaging>",
                nodeProjects(".")
            )
        );
        write(module.resolve(PACKAGE), PACKAGE_BODY);
    }
}

package eu.ciechanowiec.airness.maven.asset;

import static eu.ciechanowiec.airness.maven.FixtureProjects.project;
import static eu.ciechanowiec.airness.maven.FixtureProjects.write;
import static eu.ciechanowiec.airness.maven.asset.RepositorySitesTest.pom;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.maven.FixtureGit;
import eu.ciechanowiec.airness.maven.shipped.ReportMavenFixture;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;
import org.apache.maven.project.MavenProject;
import org.apache.maven.project.ProjectBuildingRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A goal that reads the repository reads it by the settings of the root project, whichever module the build started in.
 */
class RepositorySettingsTest {

    private static final String EXCLUDES = "airness.typography.excludes";
    private static final String MODULE = "shop";
    private static final String OWN = "module.txt";
    private static final String ROOT_COORDINATES = "<groupId>com.example</groupId><artifactId>platform</artifactId>"
        + "<version>1</version><packaging>pom</packaging>";
    private static final String GOVERNED = "<parent><groupId>eu.ciechanowiec</groupId>"
        + "<artifactId>airness-parent</artifactId><version>1</version>"
        + "<relativePath>parents/generic/pom.xml</relativePath></parent>" + ROOT_COORDINATES;
    private static final String DECLARED = "<properties><" + EXCLUDES + ">docs/quotes.txt, legacy</" + EXCLUDES
        + "></properties>";

    @TempDir
    private Path directory;

    @Test
    void readsTheRootsSettingInABuildOfOneModule() {
        this.root(GOVERNED, DECLARED);
        assertEquals(List.of("docs/quotes.txt", "legacy"), this.entries(MODULE, new Properties()));
    }

    @Test
    void passesOverAModulesOwnSettingWhereTheRootDeclaresNone() {
        this.root(GOVERNED, "");
        assertEquals(
            List.of(), this.entries(MODULE, new Properties()),
            "the full build reads no setting of a module, so a build of the module must not pass on one"
        );
    }

    @Test
    void letsTheInvocationWinOverTheRoot() {
        this.root(GOVERNED, DECLARED);
        Properties invocation = new Properties();
        invocation.setProperty(EXCLUDES, "given");
        assertEquals(List.of("given"), this.entries(MODULE, invocation));
    }

    @Test
    void keepsTheValueMavenResolvedInTheRootItself() {
        this.root(GOVERNED, DECLARED);
        assertEquals(List.of(OWN), this.entries("", new Properties()));
    }

    @Test
    void keepsAModulesOwnSettingUnderARootWithoutAnAirnessParent() {
        this.root(ROOT_COORDINATES, DECLARED);
        assertEquals(
            List.of(OWN), this.entries(MODULE, new Properties()),
            "no full build reads the settings of a plain aggregator"
        );
    }

    @Test
    void keepsAModulesOwnSettingInARepositoryWithoutARootProject() {
        assertEquals(List.of(OWN), this.entries(MODULE, new Properties()));
    }

    @Test
    void refusesARootProjectMavenCannotBuild() {
        write(this.directory.resolve("platform/pom.xml"), "");
        Properties invocation = new Properties();
        IllegalStateException refusal = assertThrows(
            IllegalStateException.class, () -> this.entries(MODULE, invocation)
        );
        assertTrue(refusal.toString().contains("cannot build the model of the root pom.xml"), refusal::toString);
    }

    @Test
    void readsARootThatImportsTheBillOfMaterialsOfItsOwnModule() {
        this.root(
            GOVERNED, DECLARED + "<dependencyManagement><dependencies><dependency><groupId>com.example</groupId>"
                + "<artifactId>bom</artifactId><version>1</version><type>pom</type><scope>import</scope></dependency>"
                + "</dependencies></dependencyManagement>"
        );
        write(
            this.directory.resolve("platform/bom/pom.xml"), pom(
                "<groupId>com.example</groupId><artifactId>bom</artifactId><version>1</version>"
                    + "<packaging>pom</packaging>", ""
            )
        );
        assertEquals(List.of("docs/quotes.txt", "legacy"), this.entries(MODULE, new Properties()));
    }

    private void root(String coordinates, String properties) {
        write(this.directory.resolve("platform/pom.xml"), pom(coordinates, properties));
        write(
            this.directory.resolve("platform/parents/generic/pom.xml"), pom(
                "<groupId>eu.ciechanowiec</groupId><artifactId>airness-parent</artifactId><version>1</version>"
                    + "<packaging>pom</packaging>", ""
            )
        );
    }

    private List<String> entries(String module, Properties invocation) {
        Path root = this.directory.resolve("platform");
        MavenProject current = project(root.resolve(module), MODULE, null);
        FixtureGit.run(root, "init", "--quiet");
        try (ReportMavenFixture maven = new ReportMavenFixture(this.directory)) {
            ProjectBuildingRequest request = maven.request().setUserProperties(invocation);
            return RepositorySettings.of(maven.builder(), request, current, root)
                .entries(EXCLUDES, OWN);
        }
    }
}

package eu.ciechanowiec.airness.governance.maven;

import static eu.ciechanowiec.airness.governance.maven.VersionReferenceFixtures.DEPENDENCY;
import static eu.ciechanowiec.airness.governance.maven.VersionReferenceFixtures.LITERAL;
import static eu.ciechanowiec.airness.governance.maven.VersionReferenceFixtures.VERSION;
import static eu.ciechanowiec.airness.governance.maven.VersionReferenceFixtures.antrun;
import static eu.ciechanowiec.airness.governance.maven.VersionReferenceFixtures.build;
import static eu.ciechanowiec.airness.governance.maven.VersionReferenceFixtures.dependencies;
import static eu.ciechanowiec.airness.governance.maven.VersionReferenceFixtures.problems;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

class VersionReferencesPositionsTest {

    @Test
    void readsAManagedDependency() {
        assertEquals(
            List.of(LITERAL),
            problems("<dependencyManagement>" + dependencies(VERSION) + "</dependencyManagement>")
        );
    }

    @Test
    void readsAProfileDependency() {
        assertEquals(
            List.of(LITERAL),
            problems("<profiles><profile><id>p</id>" + dependencies(VERSION) + "</profile></profiles>")
        );
    }

    @Test
    void readsAPluginDependency() {
        assertEquals(
            List.of(LITERAL),
            problems(
                "<build><plugins><plugin><artifactId>maven-antrun-plugin</artifactId>"
                    + "<version>${antrun.version}</version>" + dependencies(VERSION)
                    + "</plugin></plugins></build>",
                "antrun.version"
            )
        );
    }

    @Test
    void refusesALiteralPluginVersionNamingTheDefaultGroup() {
        assertEquals(
            List.of(
                "Replace <version>3.2.0</version> of org.apache.maven.plugins:maven-antrun-plugin with "
                    + "${maven-antrun-plugin.version} declared in this project's properties; every version that "
                    + "pins an artifact reads a property of the project's own"
            ),
            problems(build("<plugins>" + antrun() + "</plugins>"))
        );
    }

    @Test
    void readsAManagedPlugin() {
        String managed = "<pluginManagement><plugins>" + antrun() + "</plugins></pluginManagement>";
        assertEquals(1, problems(build(managed)).size());
    }

    @Test
    void readsAReportingPlugin() {
        assertEquals(1, problems("<reporting><plugins>" + antrun() + "</plugins></reporting>").size());
    }

    @Test
    void readsAProfilePlugin() {
        String profile = "<profile><id>p</id>" + build("<plugins>" + antrun() + "</plugins>") + "</profile>";
        assertEquals(1, problems("<profiles>" + profile + "</profiles>").size());
    }

    @Test
    void readsAnAnnotationProcessorPath() {
        String plugin = """
            <plugins><plugin>
                <artifactId>maven-antrun-plugin</artifactId>
                <version>${antrun.version}</version>
                <configuration><annotationProcessorPaths><path>%s</path></annotationProcessorPaths></configuration>
            </plugin></plugins>
            """.formatted(DEPENDENCY.formatted(VERSION));
        assertEquals(List.of(LITERAL), problems(build(plugin), "antrun.version"));
    }

    @Test
    void readsABuildExtension() {
        assertEquals(
            List.of(LITERAL),
            problems(build("<extensions><extension>" + DEPENDENCY.formatted(VERSION) + "</extension></extensions>"))
        );
    }

    @Test
    void readsAProfileBuildExtension() {
        String extension = build(
            "<extensions><extension>" + DEPENDENCY.formatted(VERSION) + "</extension></extensions>"
        );
        assertEquals(List.of(LITERAL), problems("<profiles><profile><id>p</id>" + extension + "</profile></profiles>"));
    }

    @Test
    void readsAnArtifactItemOfThePluginConfiguration() {
        assertEquals(List.of(LITERAL), problems(build(copy("<configuration>%s</configuration>"))));
    }

    @Test
    void readsAnArtifactItemOfAnExecutionConfiguration() {
        String execution = "<executions><execution><id>copy</id><configuration>%s</configuration>"
            + "</execution></executions>";
        assertEquals(List.of(LITERAL), problems(build(copy(execution))));
    }

    @Test
    void ignoresAVersionThatNamesNoArtifact() {
        String enforcer = """
            <plugins><plugin>
                <artifactId>maven-antrun-plugin</artifactId>
                <version>${antrun.version}</version>
                <configuration>
                    <rules><requireMavenVersion><version>[3.10.2,)</version></requireMavenVersion></rules>
                    <dependency><artifactId>lookalike</artifactId><version>1</version></dependency>
                    <artifactItem><artifactId>loose</artifactId><version>1</version></artifactItem>
                    <extensions><extension><artifactId>setting</artifactId><version>1</version></extension></extensions>
                </configuration>
            </plugin></plugins>
            """;
        assertEquals(List.of(), problems(build(enforcer), "antrun.version"));
    }

    private static String copy(String configuration) {
        String items = "<artifactItems><artifactItem>" + DEPENDENCY.formatted(VERSION)
            + "</artifactItem></artifactItems>";
        return "<plugins><plugin><artifactId>maven-dependency-plugin</artifactId>"
            + configuration.formatted(items) + "</plugin></plugins>";
    }
}

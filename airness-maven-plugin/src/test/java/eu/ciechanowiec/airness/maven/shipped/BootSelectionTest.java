package eu.ciechanowiec.airness.maven.shipped;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.StringReader;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import org.apache.maven.artifact.Artifact;
import org.apache.maven.model.Plugin;
import org.apache.maven.model.PluginExecution;
import org.apache.maven.project.MavenProject;
import org.codehaus.plexus.util.xml.Xpp3Dom;
import org.codehaus.plexus.util.xml.Xpp3DomBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The product of a Spring Boot application ships what the plugin nests in its archive, chosen as the plugin chooses it.
 */
class BootSelectionTest {

    private static final String LIBRARY = "org.library:library:1.0";
    private static final String DEVTOOLS = "org.springframework.boot:spring-boot-devtools:4.2.1";
    private static final String COMPOSE = "org.springframework.boot:spring-boot-docker-compose:4.2.1";

    @TempDir
    private Path directory;

    @Test
    void leavesOutWhatAnApplicationDoesNotRunWith() {
        Artifact optional = ShippedFixtures.artifact(LIBRARY, null);
        optional.setOptional(true);
        Artifact system = ShippedFixtures.artifact(LIBRARY, null);
        system.setScope(Artifact.SCOPE_SYSTEM);
        assertAll(
            () -> assertTrue(selection("").nests(ShippedFixtures.artifact(LIBRARY, null))),
            () -> assertFalse(selection("").nests(optional)),
            () -> assertTrue(selection("<includeOptional>true</includeOptional>").nests(optional)),
            () -> assertFalse(selection("").nests(system)),
            () -> assertTrue(selection("<includeSystemScope>true</includeSystemScope>").nests(system)),
            () -> assertFalse(selection("").nests(ShippedFixtures.artifact(DEVTOOLS, null))),
            () -> assertTrue(
                selection("<excludeDevtools>false</excludeDevtools>").nests(ShippedFixtures.artifact(DEVTOOLS, null))
            ),
            () -> assertFalse(selection("").nests(ShippedFixtures.artifact(COMPOSE, null))),
            () -> assertTrue(
                selection("<excludeDockerCompose>false</excludeDockerCompose>")
                    .nests(ShippedFixtures.artifact(COMPOSE, null))
            )
        );
    }

    @Test
    void leavesOutAnArchiveWhoseManifestSaysItIsAStarter() {
        Path starter = this.archive("starter.jar", "Spring-Boot-Jar-Type: dependencies-starter\n");
        Path plain = this.archive("plain.jar", "");
        assertFalse(selection("").nests(ShippedFixtures.artifact(LIBRARY, starter)));
        assertTrue(selection("").nests(ShippedFixtures.artifact(LIBRARY, plain)));
        assertTrue(
            selection("").nests(ShippedFixtures.artifact(LIBRARY, this.directory)),
            "a sibling the build compiled and did not package yet has no manifest"
        );
    }

    @Test
    void followsTheConfiguredPatterns() {
        Artifact library = ShippedFixtures.artifact(LIBRARY, null);
        String named = "<groupId>org.library</groupId><artifactId>library</artifactId>";
        assertAll(
            () -> assertFalse(selection("<excludeGroupIds>org.other, org.library</excludeGroupIds>").nests(library)),
            () -> assertFalse(selection("<excludes><exclude>" + named + "</exclude></excludes>").nests(library)),
            () -> assertTrue(
                selection(
                    "<excludes><exclude>" + named + "<classifier>native</classifier></exclude></excludes>"
                ).nests(library)
            ),
            () -> assertTrue(selection("<includes><include>" + named + "</include></includes>").nests(library)),
            () -> assertFalse(
                selection(
                    "<includes><include><groupId>org.library</groupId><artifactId>other</artifactId></include>"
                        + "</includes>"
                ).nests(library)
            )
        );
    }

    @Test
    void choosesWhatTheProductShipsTogetherWithTheShade() {
        Artifact library = ShippedFixtures.artifact(LIBRARY, null);
        Artifact devtools = ShippedFixtures.artifact(DEVTOOLS, null);
        MavenProject application = ShippedFixtures.project(this.directory, boot("<includeTools>true</includeTools>"));
        List<Artifact> resolved = List.of(library, devtools);
        assertEquals(List.of(library), ShadeArtifacts.shipped(application, resolved).toList());
        Plugin shade = new Plugin();
        shade.setGroupId("org.apache.maven.plugins");
        shade.setArtifactId("maven-shade-plugin");
        application.getBuild().addPlugin(shade);
        assertEquals(resolved, ShadeArtifacts.shipped(application, resolved).toList(), "the shade copies both");
    }

    @Test
    void leavesNothingOutBesideTheAssemblyPlugin() {
        Artifact optional = ShippedFixtures.artifact(LIBRARY, null);
        optional.setOptional(true);
        MavenProject application = ShippedFixtures.project(this.directory, boot(""));
        assertEquals(List.of(), ShadeArtifacts.shipped(application, List.of(optional)).toList());
        Plugin assembly = new Plugin();
        assembly.setGroupId("org.apache.maven.plugins");
        assembly.setArtifactId("maven-assembly-plugin");
        application.getBuild().addPlugin(assembly);
        assertEquals(
            List.of(optional), ShadeArtifacts.shipped(application, List.of(optional)).toList(),
            "an assembly packs an optional dependency too"
        );
    }

    @Test
    void addsAndChoosesNothingWhereTheRepackagingIsSkipped() {
        MavenProject skipped = ShippedFixtures.project(this.directory, boot("<skip>true</skip>"));
        List<Artifact> resolved = Stream.of(LIBRARY, DEVTOOLS)
            .map(coordinate -> ShippedFixtures.artifact(coordinate, null)).toList();
        assertEquals(List.of(), BootLauncher.artifacts(skipped));
        assertEquals(resolved, ShadeArtifacts.shipped(skipped, resolved).toList(), "the module is a library then");
    }

    private static Plugin boot(String configuration) {
        PluginExecution execution = new PluginExecution();
        execution.addGoal("repackage");
        execution.setConfiguration(dom(configuration));
        Plugin plugin = new Plugin();
        plugin.setGroupId("org.springframework.boot");
        plugin.setArtifactId("spring-boot-maven-plugin");
        plugin.setVersion("4.2.1");
        plugin.addExecution(execution);
        return plugin;
    }

    private static BootSelection selection(String configuration) {
        return new BootSelection(dom(configuration));
    }

    @SneakyThrows
    private static Xpp3Dom dom(String configuration) {
        return Xpp3DomBuilder.build(new StringReader("<configuration>" + configuration + "</configuration>"));
    }

    private Path archive(String name, String attributes) {
        return ShippedFixtures.archive(
            this.directory, name,
            Map.of("META-INF/MANIFEST.MF", ShippedFixtures.text("Manifest-Version: 1.0\n" + attributes))
        );
    }
}

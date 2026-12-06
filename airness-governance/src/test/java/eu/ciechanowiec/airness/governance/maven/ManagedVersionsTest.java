package eu.ciechanowiec.airness.governance.maven;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ManagedVersionsTest {

    private static final String CHILD_POM = """
        <project>
            <build>
                <plugins>
                    <plugin>
                        <artifactId>maven-shade-plugin</artifactId>
                        <version>1</version>
                    </plugin>
                    <plugin>
                        <artifactId>maven-enforcer-plugin</artifactId>
                    </plugin>
                    <plugin>
                        <artifactId>maven-source-plugin</artifactId>
                    </plugin>
                    <plugin>
                        <groupId>org.jacoco</groupId>
                        <artifactId>jacoco-maven-plugin</artifactId>
                    </plugin>
                    <plugin>
                        <groupId>org.codehaus.mojo</groupId>
                        <artifactId>versions-maven-plugin</artifactId>
                    </plugin>
                    <plugin>
                        <groupId>org.owasp</groupId>
                        <artifactId>dependency-check-maven</artifactId>
                    </plugin>
                    <plugin>
                        <groupId>org.cyclonedx</groupId>
                        <artifactId>cyclonedx-maven-plugin</artifactId>
                    </plugin>
                    <plugin>
                        <artifactId>unrelated-plugin</artifactId>
                        <version>1</version>
                    </plugin>
                </plugins>
            </build>
            <profiles>
                <profile>
                    <dependencyManagement>
                        <dependencies>
                            <dependency>
                                <groupId>org.projectlombok</groupId>
                                <artifactId>lombok</artifactId>
                            </dependency>
                        </dependencies>
                    </dependencyManagement>
                </profile>
            </profiles>
        </project>
        """;

    @TempDir
    private Path directory;

    @Test
    void rejectsVersionsOnChildExtensionPlugins() {
        List<String> problems = this.problems(CHILD_POM);
        assertTrue(problems.stream().anyMatch(problem -> problem.contains("maven-shade-plugin")));
    }

    @Test
    void rejectsDeclarationsOfHarnessSuppliedCoordinates() {
        List<String> problems = this.problems(CHILD_POM);
        assertTrue(problems.stream().anyMatch(problem -> problem.contains("jacoco-maven-plugin")));
        assertTrue(problems.stream().anyMatch(problem -> problem.contains("dependency-check-maven")));
        assertTrue(problems.stream().anyMatch(problem -> problem.contains("cyclonedx-maven-plugin")));
        assertTrue(problems.stream().anyMatch(problem -> problem.contains("lombok")));
    }

    @Test
    void rejectsChildConfigurationOfTheLicensePlugin() {
        String pom = """
            <project><build><plugins><plugin>
                <groupId>org.codehaus.mojo</groupId>
                <artifactId>license-maven-plugin</artifactId>
                <configuration>
                    <licenseMerges combine.children="append">
                        <licenseMerge>Apache-2.0|Apache License Version 2.0</licenseMerge>
                    </licenseMerges>
                </configuration>
            </plugin></plugins></build></project>
            """;
        assertEquals(
            List.of(
                "Remove child declaration of org.codehaus.mojo:license-maven-plugin; "
                    + "Airness supplies this plugin"
            ),
            this.problems(pom)
        );
    }

    @Test
    void acceptsADeclarationOfTheAirnessPluginThatOnlyBuildsAFrontend() {
        String pom = """
            <project><build><plugins><plugin>
                <groupId>eu.ciechanowiec</groupId>
                <artifactId>airness-maven-plugin</artifactId>
                <executions>
                    <execution>
                        <id>frontend-build</id>
                        <phase>generate-resources</phase>
                        <goals><goal>node-run</goal></goals>
                        <configuration>
                            <project>src/main/frontend</project>
                            <script>build</script>
                        </configuration>
                    </execution>
                </executions>
            </plugin></plugins></build></project>
            """;
        assertEquals(List.of(), this.problems(pom), "node-run is a build step only the project can bind");
    }

    @Test
    void rejectsADeclarationOfTheAirnessPluginThatDoesMoreThanBuildAFrontend() {
        String refusal = "Remove child declaration of eu.ciechanowiec:airness-maven-plugin; "
            + "Airness supplies this plugin";
        String gate = """
            <project><build><plugins><plugin>
                <groupId>eu.ciechanowiec</groupId>
                <artifactId>airness-maven-plugin</artifactId>
                <executions><execution>
                    <id>frontend-build</id>
                    <goals><goal>node-run</goal><goal>node-gate</goal></goals>
                </execution></executions>
            </plugin></plugins></build></project>
            """;
        String configured = """
            <project><build><plugins><plugin>
                <groupId>eu.ciechanowiec</groupId>
                <artifactId>airness-maven-plugin</artifactId>
                <executions><execution>
                    <goals><goal>node-run</goal></goals>
                    <configuration><skip>true</skip></configuration>
                </execution></executions>
            </plugin></plugins></build></project>
            """;
        String versioned = """
            <project><build><plugins><plugin>
                <groupId>eu.ciechanowiec</groupId>
                <artifactId>airness-maven-plugin</artifactId>
                <version>0.1</version>
                <executions><execution><goals><goal>node-run</goal></goals></execution></executions>
            </plugin></plugins></build></project>
            """;
        String bare = """
            <project><build><plugins><plugin>
                <groupId>eu.ciechanowiec</groupId>
                <artifactId>airness-maven-plugin</artifactId>
            </plugin></plugins></build></project>
            """;
        for (String pom : List.of(gate, configured, versioned, bare)) {
            assertEquals(List.of(refusal), this.problems(pom), pom);
        }
    }

    @Test
    @SneakyThrows
    void rejectsANodeRunExecutionThatWouldMergeIntoOrRunAfterWhatItInherits() {
        String refusal = "Remove child declaration of eu.ciechanowiec:airness-maven-plugin; "
            + "Airness supplies this plugin";
        Path own = this.directory.resolve("own.xml");
        Files.writeString(own, nodeRun("<id>frontend-build</id><phase>generate-resources</phase>", ""));
        assertEquals(List.of(), ManagedVersions.problems(own, Set.of("node-gate-eslint")));
        assertEquals(
            List.of(refusal), ManagedVersions.problems(own, Set.of("frontend-build")),
            "an inherited id would hand the inherited goals the phase this execution names"
        );
        for (
            String execution : List.of(
                "<id>frontend-build</id><phase>none</phase>",
                "<id>frontend-build</id><phase>prepare-package</phase>",
                "<id>frontend-build</id><phase>verify</phase>",
                "<phase>generate-resources</phase>",
                "<id>airness-governance</id><phase>generate-resources</phase>",
                "<id>default-cli</id><phase>generate-resources</phase>"
            )
        ) {
            assertEquals(List.of(refusal), this.problems(nodeRun(execution, "")), execution);
        }
        assertEquals(
            List.of(refusal),
            this.problems(nodeRun("<id>frontend-build</id>", " combine.self=\"override\"")),
            "a combine attribute changes how the declaration merges into what it inherits"
        );
    }

    private static String nodeRun(String execution, String attribute) {
        return """
            <project><build><plugins><plugin>
                <groupId>eu.ciechanowiec</groupId>
                <artifactId>airness-maven-plugin</artifactId>
                <executions><execution>%s
                    <goals><goal>node-run</goal></goals>
                    <configuration%s><project>.</project><script>build</script></configuration>
                </execution></executions>
            </plugin></plugins></build></project>
            """.formatted(execution, attribute);
    }

    @Test
    void acceptsUnversionedExtensionPluginsAndUnrelatedCoordinates() {
        List<String> problems = this.problems(CHILD_POM);
        assertFalse(problems.stream().anyMatch(problem -> problem.contains("maven-enforcer-plugin")));
        assertFalse(problems.stream().anyMatch(problem -> problem.contains("maven-source-plugin")));
        assertFalse(problems.stream().anyMatch(problem -> problem.contains("unrelated-plugin")));
    }

    // The parent pins this version without binding the plugin to anything, so the child is the only one
    // who can bind it. Forbidding the declaration left a pinned version nobody was allowed to use, while
    // the message told the child that the harness supplied a plugin the harness never ran.
    @Test
    void acceptsAnExtensionPluginTheParentOnlyPinsAVersionFor() {
        List<String> problems = this.problems(CHILD_POM);
        assertFalse(
            problems.stream().anyMatch(problem -> problem.contains("versions-maven-plugin")),
            "a plugin airness-parent does not declare is the child's to bind: " + problems
        );
    }

    @Test
    void acceptsTheAssertionLibraryWithoutAVersionWhereverAProjectDeclaresIt() {
        String declaration = """
            <dependency>
                <groupId>org.assertj</groupId>
                <artifactId>assertj-core</artifactId>
                <scope>test</scope>
            </dependency>
            """;
        assertAll(
            assertionLibraryPlacements(declaration).stream()
                .map(pom -> () -> assertEquals(List.of(), this.problems(pom), pom))
        );
    }

    @Test
    void rejectsAVersionOfTheAssertionLibraryWhereverAProjectDeclaresIt() {
        String declaration = """
            <dependency>
                <groupId>org.assertj</groupId>
                <artifactId>assertj-core</artifactId>
                <version>3.26.0</version>
            </dependency>
            """;
        String pluginClasspath = """
            <project><build><plugins><plugin>
                <artifactId>maven-surefire-plugin</artifactId>
                <dependencies>%s</dependencies>
            </plugin></plugins></build></project>
            """.formatted(declaration);
        String annotationPath = """
            <project><build><plugins><plugin>
                <artifactId>maven-compiler-plugin</artifactId>
                <configuration><annotationProcessorPaths><path>
                    <groupId>org.assertj</groupId>
                    <artifactId>assertj-core</artifactId>
                    <version>3.26.0</version>
                </path></annotationProcessorPaths></configuration>
            </plugin></plugins></build></project>
            """;
        List<String> rejected = List.of(
            "Remove child <version> from org.assertj:assertj-core; Airness owns this version"
        );
        assertAll(
            Stream.concat(assertionLibraryPlacements(declaration).stream(), Stream.of(pluginClasspath, annotationPath))
                .map(pom -> () -> assertEquals(rejected, this.problems(pom), pom))
        );
    }

    @Test
    void rejectsEveryProtectedProperty() {
        assertAll(
            ManagedVersions.protectedProperties().stream()
                .map(property -> () -> this.assertPropertyRejected(property))
        );
    }

    @Test
    void acceptsAnUnversionedDownloadPluginWithProjectConfiguration() {
        String pom = """
            <project><build><plugins><plugin>
                <groupId>io.github.download-maven-plugin</groupId>
                <artifactId>download-maven-plugin</artifactId>
                <executions><execution><goals><goal>wget</goal></goals></execution></executions>
                <configuration><url>http://localhost/model</url></configuration>
            </plugin></plugins></build></project>
            """;
        assertTrue(this.problems(pom).isEmpty());
    }

    @Test
    void rejectsAChildDownloadPluginVersion() {
        String pom = """
            <project><build><plugins><plugin>
                <groupId>io.github.download-maven-plugin</groupId>
                <artifactId>download-maven-plugin</artifactId>
                <version>2.0.0</version>
            </plugin></plugins></build></project>
            """;
        assertEquals(
            List.of(
                "Remove child <version> from io.github.download-maven-plugin:download-maven-plugin; "
                    + "Airness owns this version"
            ),
            this.problems(pom)
        );
    }

    @Test
    void rejectsTheLegacyDownloadPluginInAnInactiveProfile() {
        String pom = """
            <project><profiles><profile><id>inactive</id><build><plugins><plugin>
                <groupId>com.googlecode.maven-download-plugin</groupId>
                <artifactId>download-maven-plugin</artifactId>
            </plugin></plugins></build></profile></profiles></project>
            """;
        assertEquals(
            List.of(
                "Replace com.googlecode.maven-download-plugin:download-maven-plugin with "
                    + "io.github.download-maven-plugin:download-maven-plugin; remove the child version and "
                    + "download-maven-plugin.version property because Airness owns the patched plugin"
            ),
            this.problems(pom)
        );
    }

    @Test
    void ignoresLegacyCoordinatesInsidePluginConfiguration() {
        String pom = """
            <project><build><plugins><plugin>
                <groupId>com.googlecode.maven-download-plugin</groupId>
                <artifactId>unrelated-plugin</artifactId>
                <configuration><plugin>
                    <groupId>com.googlecode.maven-download-plugin</groupId>
                    <artifactId>download-maven-plugin</artifactId>
                </plugin></configuration>
            </plugin></plugins></build></project>
            """;
        assertTrue(this.problems(pom).isEmpty());
    }

    @Test
    void ignoresCoordinatesThatBelongToPluginConfiguration() {
        String pom = """
            <project>
                <build>
                    <plugins>
                        <plugin>
                            <groupId>sample</groupId>
                            <artifactId>generator</artifactId>
                            <configuration>
                                <dependency>
                                    <groupId>org.projectlombok</groupId>
                                    <artifactId>lombok</artifactId>
                                    <version>1</version>
                                </dependency>
                            </configuration>
                        </plugin>
                    </plugins>
                </build>
            </project>
            """;
        assertTrue(this.problems(pom).isEmpty(), "plugin-specific XML is not a Maven dependency declaration");
    }

    // Every block whose dependencies the project's dependency management versions: its own, a profile's,
    // and the management itself.
    private static List<String> assertionLibraryPlacements(String declaration) {
        return List.of(
            "<project><dependencies>%s</dependencies></project>".formatted(declaration),
            "<project><profiles><profile><id>tests</id><dependencies>%s</dependencies></profile></profiles></project>"
                .formatted(declaration),
            "<project><dependencyManagement><dependencies>%s</dependencies></dependencyManagement></project>"
                .formatted(declaration)
        );
    }

    private void assertPropertyRejected(String property) {
        String pom = "<project><properties><%s>1</%s></properties></project>".formatted(property, property);
        assertEquals(1, this.problems(pom).size(), property);
    }

    @SneakyThrows
    private List<String> problems(CharSequence pom) {
        Path path = Files.writeString(this.directory.resolve("pom.xml"), pom);
        return ManagedVersions.problems(path);
    }
}

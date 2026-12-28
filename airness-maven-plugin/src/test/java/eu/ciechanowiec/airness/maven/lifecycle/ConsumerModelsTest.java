package eu.ciechanowiec.airness.maven.lifecycle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.maven.LocalRepository;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import org.apache.maven.model.Build;
import org.apache.maven.model.Plugin;
import org.apache.maven.model.PluginExecution;
import org.apache.maven.model.PluginManagement;
import org.apache.maven.project.MavenProject;
import org.eclipse.aether.DefaultSessionData;
import org.eclipse.aether.SessionData;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ConsumerModelsTest {

    private static final String CHILD = "child";

    @TempDir
    private Path directory;

    @Test
    void checksTheParentOncePerSessionAndNamesItsFile() {
        MavenProject parent = this.project("company", "<properties><skipTests>true</skipTests></properties>");
        MavenProject child = this.project(CHILD, "");
        child.setParent(parent);
        SessionData data = new DefaultSessionData();
        assertEquals(
            List.of(parent.getFile().toPath() + ": Remove child property skipTests; it can bypass the Airness verdict"),
            ConsumerModels.problems(child, data, this.repository())
        );
        assertTrue(ConsumerModels.problems(parent, data, this.repository()).isEmpty());
        assertEquals(1, ConsumerModels.problems(child, new DefaultSessionData(), this.repository()).size());
    }

    @Test
    void stopsAtTheTrustedHarnessParent() {
        MavenProject airness = this.project("airness-parent", "<properties><skipTests>false</skipTests></properties>");
        airness.setGroupId("eu.ciechanowiec");
        MavenProject child = this.project(CHILD, "");
        child.setParent(airness);
        assertTrue(ConsumerModels.problems(child, new DefaultSessionData(), this.repository()).isEmpty());
    }

    @Test
    void stopsAtTheTrustedJavaParentBeforeTheGenericOne() {
        MavenProject java = this.project(
            "airness-parent-java", "<properties><airness.coverage.skip>false</airness.coverage.skip></properties>"
        );
        java.setGroupId("eu.ciechanowiec");
        MavenProject child = this.project(CHILD, "");
        child.setParent(java);
        assertTrue(ConsumerModels.problems(child, new DefaultSessionData(), this.repository()).isEmpty());
    }

    @Test
    void checksManagedVersionsInTheParent() {
        MavenProject parent = this.project("company", "<properties><airness.version>1</airness.version></properties>");
        MavenProject child = this.project(CHILD, "");
        child.setParent(parent);
        assertTrue(
            ConsumerModels.problems(child, new DefaultSessionData(), this.repository()).stream()
                .anyMatch(problem -> problem.contains("company.xml") && problem.contains("airness.version"))
        );
    }

    @Test
    void acceptsAVersionPropertyTheProjectsOwnParentDeclares() {
        MavenProject parent = this.project(
            "company", """
                <properties><commons-text.version>1.14.0</commons-text.version></properties>
                <dependencyManagement><dependencies><dependency>
                    <groupId>org.apache.commons</groupId>
                    <artifactId>commons-text</artifactId>
                    <version>${commons-text.version}</version>
                </dependency></dependencies></dependencyManagement>
                """
        );
        MavenProject child = this.project(CHILD, dependency("${commons-text.version}"));
        child.setParent(parent);
        assertEquals(List.of(), ConsumerModels.problems(child, new DefaultSessionData(), this.repository()));
    }

    @Test
    void refusesAVersionPropertyOnlyTheHarnessParentDeclares() {
        MavenProject airness = this.project(
            "airness-parent", "<properties><commons-text.version>1.14.0</commons-text.version></properties>"
        );
        airness.setGroupId("eu.ciechanowiec");
        MavenProject child = this.project(CHILD, dependency("${commons-text.version}"));
        child.setParent(airness);
        assertEquals(
            List.of(
                child.getFile().toPath() + ": Declare commons-text.version in this project's properties for "
                    + "org.apache.commons:commons-text; ${commons-text.version} is declared by no pom of the "
                    + "project, so it resolves to no version the project chose"
            ),
            ConsumerModels.problems(child, new DefaultSessionData(), this.repository())
        );
    }

    @Test
    void refusesALiteralVersion() {
        MavenProject child = this.project(CHILD, dependency("1.14.0"));
        assertEquals(
            List.of(
                child.getFile().toPath() + ": Replace <version>1.14.0</version> of org.apache.commons:commons-text "
                    + "with ${commons-text.version} declared in this project's properties; every version that "
                    + "pins an artifact reads a property of the project's own"
            ),
            ConsumerModels.problems(child, new DefaultSessionData(), this.repository())
        );
    }

    @Test
    @SneakyThrows
    void readsAnInstalledParentWithoutAProjectFile() {
        Path pom = this.directory.resolve("example/company/1/company-1.pom");
        Files.createDirectories(pom.getParent());
        Files.writeString(pom, "<project><properties><skipTests>true</skipTests></properties></project>");
        MavenProject parent = new MavenProject();
        parent.setGroupId("example");
        parent.setArtifactId("company");
        parent.setVersion("1");
        MavenProject child = this.project(CHILD, "");
        child.setParent(parent);
        assertEquals(
            List.of(pom + ": Remove child property skipTests; it can bypass the Airness verdict"),
            ConsumerModels.problems(child, new DefaultSessionData(), this.repository())
        );
    }

    @Test
    void refusesANodeRunExecutionReusingAnIdItsParentBindsOrManages() {
        Build build = new Build();
        build.addPlugin(airness("node-gate-eslint"));
        build.addPlugin(plugin("eu.ciechanowiec", "airness-other-plugin", "sibling"));
        build.addPlugin(plugin("org.example", "airness-maven-plugin", "lookalike"));
        PluginManagement management = new PluginManagement();
        management.addPlugin(airness("node-gate-knip"));
        build.setPluginManagement(management);
        MavenProject parent = this.project("company", "");
        parent.getModel().setBuild(build);
        assertEquals(Set.of("node-gate-eslint", "node-gate-knip"), ConsumerModels.inherited(this.child(parent, "x")));
        SessionData data = new DefaultSessionData();
        List<String> problems = Stream.of("node-gate-eslint", "node-gate-knip")
            .flatMap(id -> ConsumerModels.problems(this.child(parent, id), data, this.repository()).stream())
            .filter(problem -> problem.contains("airness-maven-plugin"))
            .toList();
        assertEquals(2, problems.size(), "both reused ids are refused: " + problems);
        assertEquals(
            List.of(), ConsumerModels.problems(
                this.child(parent, "frontend-build"), new DefaultSessionData(), this.repository()
            )
        );
    }

    // The pinned version is the Airness parent's, since the project's own model already holds the one it chose.
    @Test
    void holdsTheDocumentLintToTheVersionTheHarnessPins() {
        MavenProject airness = this.project("airness-parent", "");
        airness.setGroupId("eu.ciechanowiec");
        airness.getModel().addProperty("adocent-maven-plugin.version", "1.2.0");
        MavenProject raised = this.project("raised", documentLint("1.3.0"));
        raised.setParent(airness);
        MavenProject lowered = this.project("lowered", documentLint("1.1.0"));
        lowered.setParent(airness);
        assertEquals(List.of(), ConsumerModels.problems(raised, new DefaultSessionData(), this.repository()));
        assertEquals(
            List.of(
                lowered.getFile().toPath() + ": Set adocent-maven-plugin.version to an exact version of at least "
                    + "1.2.0 instead of 1.1.0"
            ),
            ConsumerModels.problems(lowered, new DefaultSessionData(), this.repository())
        );
    }

    private static String documentLint(String version) {
        return "<properties><adocent-maven-plugin.version>" + version
            + "</adocent-maven-plugin.version></properties>";
    }

    private LocalRepository repository() {
        return LocalRepository.at(this.directory);
    }

    private MavenProject child(MavenProject parent, String id) {
        MavenProject child = this.project(
            "child-" + id, """
                <build><plugins><plugin>
                    <groupId>eu.ciechanowiec</groupId>
                    <artifactId>airness-maven-plugin</artifactId>
                    <executions><execution>
                        <id>%s</id>
                        <phase>generate-resources</phase>
                        <goals><goal>node-run</goal></goals>
                    </execution></executions>
                </plugin></plugins></build>
                """.formatted(id)
        );
        child.setParent(parent);
        return child;
    }

    private static String dependency(String version) {
        return """
            <dependencies><dependency>
                <groupId>org.apache.commons</groupId>
                <artifactId>commons-text</artifactId>
                <version>%s</version>
            </dependency></dependencies>
            """.formatted(version);
    }

    private static Plugin airness(String id) {
        return plugin("eu.ciechanowiec", "airness-maven-plugin", id);
    }

    private static Plugin plugin(String group, String artifact, String id) {
        Plugin plugin = new Plugin();
        plugin.setGroupId(group);
        plugin.setArtifactId(artifact);
        PluginExecution execution = new PluginExecution();
        execution.setId(id);
        plugin.addExecution(execution);
        return plugin;
    }

    @SneakyThrows
    private MavenProject project(String name, String body) {
        MavenProject project = new MavenProject();
        project.setGroupId("example");
        project.setArtifactId(name);
        project.setFile(
            Files.writeString(this.directory.resolve(name + ".xml"), "<project>" + body + "</project>")
                .toFile()
        );
        return project;
    }
}

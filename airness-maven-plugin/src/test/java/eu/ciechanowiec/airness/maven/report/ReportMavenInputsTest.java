package eu.ciechanowiec.airness.maven.report;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.report.LicenseClass;
import eu.ciechanowiec.airness.governance.report.ReportAdvisory;
import eu.ciechanowiec.airness.governance.report.ReportLicensePolicy;
import eu.ciechanowiec.airness.governance.report.ReportPackage;
import eu.ciechanowiec.airness.maven.InputProjects;
import eu.ciechanowiec.airness.maven.report.evidence.MavenReportPolicy;
import eu.ciechanowiec.airness.maven.report.evidence.ModuleArtifacts;
import eu.ciechanowiec.airness.maven.report.evidence.OsvStub;
import eu.ciechanowiec.airness.maven.report.evidence.ReportJson;
import eu.ciechanowiec.airness.maven.report.evidence.ReportModule;
import eu.ciechanowiec.airness.maven.scanner.ScannerTools;
import eu.ciechanowiec.airness.maven.shipped.MavenReportArtifacts;
import eu.ciechanowiec.airness.maven.shipped.ReportMavenFixture;
import eu.ciechanowiec.airness.maven.toolchain.manifest.ToolchainManifest;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.SneakyThrows;
import org.apache.maven.artifact.Artifact;
import org.apache.maven.artifact.DefaultArtifact;
import org.apache.maven.artifact.handler.DefaultArtifactHandler;
import org.apache.maven.model.Dependency;
import org.apache.maven.model.Plugin;
import org.apache.maven.model.PluginExecution;
import org.apache.maven.project.MavenProject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ReportMavenInputsTest {

    private static final String ARCHIVE_TYPE = "jar";
    private static final Instant STARTED = Instant.parse("2026-10-13T12:00:00Z");

    @TempDir
    private Path directory;

    @Test
    @SneakyThrows
    void keepsArtifactsTransitiveWhenOnlyOtherCoordinatesAreDeclared() {
        MavenProject project = this.project();
        Artifact artifact = artifact();
        artifact.setScope("compile");
        artifact.setFile(Files.writeString(this.directory.resolve("dependency.pom"), "<project/>").toFile());
        project.setResolvedArtifacts(Set.of(artifact));
        for (String coordinate : List.of("other:library:1.0", "example:other:1.0", "example:library:2.0")) {
            Dependency declaration = declaration(coordinate);
            project.getModel().setDependencies(List.of(declaration));
            ReportPackage entry = MavenReportArtifacts.dependencies(
                project, Map.of("example:library:1.0", List.of("MIT"))
            ).getFirst();
            assertEquals("Transitive", entry.uses().getFirst().relation());
            assertTrue(entry.production());
        }
    }

    @Test
    @SneakyThrows
    void retainsFinishedModulesDependenciesWithoutChangingMavensFilter() {
        MavenProject project = this.project();
        Artifact artifact = artifact();
        artifact.setScope("compile");
        artifact.setFile(Files.writeString(this.directory.resolve("dependency.pom"), "<project/>").toFile());
        project.setResolvedArtifacts(Set.of(artifact));
        assertTrue(project.getArtifacts().isEmpty());
        Map<String, List<String>> licenses = Map.of("example:library:1.0", List.of("MIT"));
        assertTrue(MavenReportArtifacts.dependencies(project, licenses).getFirst().production());
        assertTrue(project.getArtifacts().isEmpty());
        project.setResolvedArtifacts(Set.of());
        assertThrows(IllegalStateException.class, () -> MavenReportArtifacts.dependencies(project, licenses));
    }

    @Test
    @SneakyThrows
    void leavesTheProjectsOwnArtifactsOutAsTheLicenseCheckDoes() {
        MavenProject project = this.project();
        Artifact sibling = new DefaultArtifact(
            "org.sample", "api", "1.0", "compile", ARCHIVE_TYPE, "", new DefaultArtifactHandler(ARCHIVE_TYPE)
        );
        Artifact library = artifact();
        library.setScope("compile");
        library.setFile(Files.writeString(this.directory.resolve("dependency.pom"), "<project/>").toFile());
        project.setResolvedArtifacts(Set.of(sibling, library));
        assertEquals(
            List.of("example:library:jar:1.0"),
            MavenReportArtifacts.dependencies(project, Map.of("example:library:1.0", List.of("MIT"))).stream()
                .map(ReportPackage::coordinate)
                .toList()
        );
    }

    @Test
    void readsTheActualInheritedAllowlistAndMerges() {
        MavenProject project = this.project();
        ReportLicensePolicy policy = MavenReportPolicy.from(project);
        assertEquals("MIT", policy.normalized("MIT License"));
        assertEquals(LicenseClass.OUTSIDE_POLICY, policy.classification(List.of("GPL-3.0")));
        assertThrows(IllegalStateException.class, () -> MavenReportPolicy.from(InputProjects.project(this.directory)));
    }

    @Test
    @SneakyThrows
    void usesMavensResolvedVersionsAndPreservesTheNativeScopes() {
        MavenProject project = this.project();
        Artifact artifact = artifact();
        artifact.setFile(Files.writeString(this.directory.resolve("dependency.pom"), "<project/>").toFile());
        project.setResolvedArtifacts(Set.of(artifact));
        Dependency declared = new Dependency();
        declared.setGroupId("example");
        declared.setArtifactId("library");
        declared.setVersion("1.0");
        project.getModel().addDependency(declared);
        List<ReportPackage> packages = MavenReportArtifacts.dependencies(
            project, Map.of("example:library:1.0", List.of("MIT"))
        );
        assertEquals("example:library:jar:1.0", packages.getFirst().coordinate());
        assertEquals("test", packages.getFirst().uses().getFirst().scope());
        assertEquals("Direct", packages.getFirst().uses().getFirst().relation());
        assertThrows(IllegalStateException.class, () -> MavenReportArtifacts.dependencies(project, Map.of()));
        Artifact classified = new DefaultArtifact(
            "example", "library", "1.0", "test", ARCHIVE_TYPE, "tests",
            new DefaultArtifactHandler(ARCHIVE_TYPE)
        );
        assertEquals("example:library:jar:tests:1.0", ModuleArtifacts.identity(classified));
    }

    @Test
    @SneakyThrows
    void buildsToolLicenseEvidenceThroughTheRealOfflineMavenModelBuilder() {
        Path local = this.directory.resolve("repository/example/library/1.0");
        Files.createDirectories(local);
        Files.writeString(
            local.resolve("library-1.0.pom"), """
                <project><modelVersion>4.0.0</modelVersion><groupId>example</groupId><artifactId>library</artifactId>
                <version>1.0</version><licenses><license><name>MIT License</name></license></licenses>
                <build><plugins><plugin><artifactId>maven-jar-plugin</artifactId></plugin>
                <plugin><artifactId>maven-jar-plugin</artifactId></plugin></plugins></build></project>
                """
        );
        try (ReportMavenFixture fixture = new ReportMavenFixture(this.directory)) {
            MavenReportArtifacts reader = new MavenReportArtifacts(
                fixture.builder(), fixture.request()
            );
            ReportPackage entry = reader.tool(artifact(), "module");
            assertEquals(List.of("MIT License"), entry.licenses());
            PluginResolution resolution = PluginGraphs.resolution(
                "module", "example:library:1.0"
            );
            PluginResolution transitive = PluginGraphs.resolution(
                "other-module", "example:tool:1.0"
            );
            PluginReportInputs.write(this.directory.resolve("tools"), List.of(resolution, transitive), reader);
            assertEquals(
                "Direct", ReportJson.read(this.directory.resolve("tools/report-inventory.json"))
                    .path("packages").path(0).path("uses").path(0).path("relation").asText()
            );
            assertEquals(
                "Transitive", ReportJson.read(this.directory.resolve("tools/report-inventory.json"))
                    .path("packages").path(0).path("uses").path(1).path("relation").asText()
            );
        }
    }

    @Test
    @SneakyThrows
    void requiresCurrentToolEvidenceWhenTheModuleBindsTheToolScanner() {
        MavenProject project = this.project();
        evidence(project);
        ReportModule module = read(project);
        assertEquals(2, module.packages().size(), "the JDK and Maven of the toolchain alone");
        Plugin tools = InputProjects.plugin(project, "airness-maven-plugin", "<configuration/>");
        PluginExecution execution = new PluginExecution();
        execution.addGoal("plugin-inputs");
        tools.addExecution(execution);
        assertThrows(IllegalStateException.class, () -> read(project));
        Path build = Path.of(project.getBuild().getDirectory());
        ReportJson.write(
            build.resolve("airness/plugin-inputs/report-inventory.json"), Map.of(
                "generatedAt", STARTED.toString(),
                "packages", List.of(), "dependencies", Map.of()
            )
        );
        assertEquals(module.packages(), read(project).packages());
        Files.setLastModifiedTime(build.resolve("bom.json"), FileTime.from(STARTED.minusSeconds(1)));
        assertThrows(IllegalStateException.class, () -> read(project));
    }

    @Test
    void refusesAModuleWhoseBillOfMaterialsIsNoCycloneDxDocument() {
        MavenProject project = this.evidenced("spdx");
        ReportJson.write(Path.of(project.getBuild().getDirectory()).resolve("bom.json"), Map.of("bomFormat", "SPDX"));
        IllegalStateException refusal = assertThrows(IllegalStateException.class, () -> this.read(project));
        assertTrue(String.valueOf(refusal.getMessage()).startsWith("Invalid CycloneDX evidence for org.sample:spdx"));
    }

    @Test
    void listsAndLooksUpTheToolsOfTheBuildOnceUnderItsFirstModule() {
        String jdk = ToolchainManifest.shipped().version("jdk");
        String query = "Ubuntu:26.04:LTS openjdk-" + jdk.split("[.+]", 2)[0] + ' ' + jdk + "-99";
        String shellcheck = ScannerTools.image("shellcheck");
        MavenProject root = this.evidenced("root");
        MavenProject child = this.evidenced("child");
        try (
            OsvStub osv = new OsvStub().lists(
                query, "UBUNTU-CVE-2026-1", "{\"id\": \"UBUNTU-CVE-2026-1\", \"summary\": \"Overflow\"}"
            );
            ReportMavenFixture maven = new ReportMavenFixture(this.directory)
        ) {
            List<ReportModule> modules = new ReportInputs(STARTED, osv.scan(), maven.builder(), maven.request())
                .readAll(List.of(root, child), BuildTools.of(RecordedTools.of(shellcheck), List.of(root, child)));
            List<String> listed = modules.getFirst().packages().stream().map(ReportPackage::coordinate).toList();
            assertEquals(3, listed.size(), listed::toString);
            assertTrue(listed.getFirst().startsWith("pkg:generic/toolchain/openjdk@"), listed::toString);
            assertTrue(listed.get(1).startsWith("pkg:generic/toolchain/maven@"), listed::toString);
            assertTrue(listed.getLast().startsWith("pkg:docker/koalaman/shellcheck-alpine@"), listed::toString);
            assertEquals(
                List.of("UBUNTU-CVE-2026-1"),
                modules.getFirst().advisories().stream().map(ReportAdvisory::identity).toList()
            );
            assertEquals(List.of(), modules.getLast().packages());
            assertEquals(List.of(), modules.getLast().advisories());
            assertEquals(
                List.of(query, "Maven org.apache.maven:maven-core " + ToolchainManifest.shipped().version("maven")),
                osv.asked(), "the JDK and Maven are looked up, and once"
            );
        }
    }

    @Test
    @SneakyThrows
    void excusesTheJdkByTheDocumentOfTheAnsweringModuleWhenTheBuildLeavesItOut() {
        String jdk = ToolchainManifest.shipped().version("jdk");
        String query = "Ubuntu:26.04:LTS openjdk-" + jdk.split("[.+]", 2)[0] + ' ' + jdk + "-99";
        MavenProject root = this.evidenced("answering");
        MavenProject child = this.evidenced("selected");
        String document = """
            <suppressions xmlns="https://jeremylong.github.io/DependencyCheck/dependency-suppression.1.3.xsd">
            <suppress><notes>Added 2026-12-30. No font is opened. Mitigation: The next release.</notes>
            <packageUrl>pkg:generic/toolchain/openjdk@%1$s</packageUrl><cve>UBUNTU-CVE-2026-1</cve></suppress>
            <suppress><notes>Added 2026-12-30. No font is opened. Mitigation: The next release.</notes>
            <packageUrl>pkg:generic/toolchain/openjdk@1</packageUrl><cve>CVE-2026-2</cve></suppress></suppressions>
            """.formatted(jdk.replace("+", "%2B"));
        Files.writeString(root.getBasedir().toPath().resolve("exceptions.xml"), document);
        root.getProperties().setProperty("airness.dependency-check.suppression.file", "exceptions.xml");
        try (
            OsvStub osv = new OsvStub().lists(
                query, "UBUNTU-CVE-2026-1", "{\"id\": \"UBUNTU-CVE-2026-1\", \"summary\": \"Overflow\"}"
            );
            ReportMavenFixture maven = new ReportMavenFixture(this.directory)
        ) {
            ReportInputs inputs = new ReportInputs(STARTED, osv.scan(), maven.builder(), maven.request());
            BuildTools tools = BuildTools.of(RecordedTools.of(), List.of(root, child));
            ReportModule selected = inputs.readAll(List.of(child), tools).getFirst();
            assertFalse(selected.advisories().getFirst().open(), "the exception of the module left out applies");
            assertThrows(
                IllegalStateException.class, () -> inputs.readAll(List.of(root, child), tools),
                "the complete build still refuses the entry that excuses nothing"
            );
        }
    }

    @SneakyThrows
    private MavenProject evidenced(String name) {
        MavenProject project = InputProjects.project(Files.createDirectories(this.directory.resolve(name)));
        project.setGroupId("org.sample");
        project.setArtifactId(name);
        project.setVersion("1.0");
        evidence(project);
        return project;
    }

    // The evidence a module without dependencies leaves in its build directory.
    private static void evidence(MavenProject project) {
        project.setResolvedArtifacts(Set.of());
        Path build = Path.of(project.getBuild().getDirectory());
        ReportJson.write(
            build.resolve("airness/compliance/licenses.json"),
            Map.of("generatedAt", STARTED.toString(), "packages", List.of())
        );
        ReportJson.write(
            build.resolve("dependency-check-report.json"), Map.of(
                "projectInfo", Map.of("reportDate", STARTED.toString()), "dependencies", List.of(), "scanInfo", Map.of(
                    "dataSource", List.of(Map.of("name", "NVD API Last Modified", "timestamp", "2026-10-12T21:18:32Z"))
                )
            )
        );
        ReportJson.write(build.resolve("bom.json"), Map.of("bomFormat", "CycloneDX", "components", List.of()));
    }

    private ReportModule read(MavenProject project) {
        try (OsvStub osv = new OsvStub(); ReportMavenFixture maven = new ReportMavenFixture(this.directory)) {
            return new ReportInputs(STARTED, osv.scan(), maven.builder(), maven.request())
                .readAll(List.of(project), BuildTools.of(RecordedTools.of(), List.of(project))).getFirst();
        }
    }

    private MavenProject project() {
        MavenProject project = InputProjects.project(this.directory);
        project.setGroupId("org.sample");
        project.setVersion("1.0");
        Plugin plugin = InputProjects.plugin(
            project, "license-maven-plugin", """
                <configuration><includedLicenses><includedLicense>MIT</includedLicense></includedLicenses>
                <licenseMerges><licenseMerge>MIT|MIT License</licenseMerge></licenseMerges></configuration>
                """
        );
        plugin.setGroupId("org.codehaus.mojo");
        return project;
    }

    private static Artifact artifact() {
        return new DefaultArtifact(
            "example", "library", "1.0", "test", ARCHIVE_TYPE, "", new DefaultArtifactHandler(ARCHIVE_TYPE)
        );
    }

    private static Dependency declaration(String coordinate) {
        String[] parts = coordinate.split(":", -1);
        Dependency dependency = new Dependency();
        dependency.setGroupId(parts[0]);
        dependency.setArtifactId(parts[1]);
        dependency.setVersion(parts[2]);
        return dependency;
    }
}

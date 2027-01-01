package eu.ciechanowiec.airness.maven.report;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import eu.ciechanowiec.airness.governance.report.ReportPackage;
import eu.ciechanowiec.airness.governance.report.ReportUse;
import eu.ciechanowiec.airness.maven.InputProjects;
import eu.ciechanowiec.airness.maven.report.evidence.OsvStub;
import eu.ciechanowiec.airness.maven.report.evidence.ReportJson;
import eu.ciechanowiec.airness.maven.report.evidence.ReportModule;
import eu.ciechanowiec.airness.maven.shipped.MavenReportArtifacts;
import eu.ciechanowiec.airness.maven.shipped.NoticedPackages;
import eu.ciechanowiec.airness.maven.shipped.ReportMavenFixture;
import eu.ciechanowiec.airness.maven.shipped.ShippedFixtures;
import eu.ciechanowiec.airness.maven.shipped.ShippedScenario;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import org.apache.maven.artifact.Artifact;
import org.apache.maven.project.MavenProject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The report's inventory of a module that repackages agrees with its shipped SBOM: a dependency the archive leaves out
 * is no production one, and what the shipped dependencies carry inside the archive is listed, each depending from its
 * carrier.
 */
class ShippedReportInputsTest {

    private static final Instant STARTED = Instant.parse("2026-10-13T12:00:00Z");
    private static final String MODULE = "com.example:product:jar:1.0.0";
    private static final String STDLIB = "org.jruby:jruby-stdlib:jar:9.4.14.0";
    private static final String PDF = "org.asciidoctor:asciidoctorj-pdf:jar:2.3.23";
    private static final String JFFI = "com.github.jnr:jffi:jar:1.3.13";
    private static final String JFFI_NATIVE = "com.github.jnr:jffi:jar:native:1.3.13";
    private static final String HUNSPELL = "dk.dren:hunspell:jar:2.2.0";
    private static final String BCPROV = "org.bouncycastle:bcprov-jdk18on:jar:1.79";
    private static final String AFM = "pkg:gem/afm@0.2.2";
    private static final String JSON_GEM = "pkg:gem/json@2.7.1?platform=java";
    private static final String PRAWN = "pkg:gem/prawn@2.4.0";
    private static final String RAKE = "pkg:gem/rake@13.0.6";
    private static final String RUBY = "Ruby";
    private static final String MIT = "MIT";
    private static final String RUNTIME = "runtime";

    @TempDir
    private Path directory;

    @Test
    void marksWhatTheArchiveLeavesOutAndListsWhatItsDependenciesCarry() {
        ShippedScenario scenario = this.scenario();
        Map<String, ReportPackage> packages = this.read(scenario.module());
        assertEquals(
            Set.of(
                STDLIB, PDF, JFFI, JFFI_NATIVE, HUNSPELL, BCPROV, AFM, JSON_GEM, PRAWN, RAKE, ShippedFixtures.SNAKEYAML
            ), packages.keySet(), "a carried archive the module resolves is listed once, as the dependency"
        );
        Map<String, String> scopes = packages.values().stream().collect(
            Collectors.toMap(ReportPackage::coordinate, entry -> entry.uses().getFirst().scope())
        );
        assertEquals(ReportUse.EXCLUDED, scopes.get(HUNSPELL));
        assertEquals(ReportUse.EXCLUDED, scopes.get(JFFI_NATIVE), "the classifier the shade leaves out decides");
        assertEquals(RUNTIME, scopes.get(JFFI));
        assertEquals(RUNTIME, scopes.get(BCPROV));
        assertFalse(entry(packages, HUNSPELL).production());
        assertTrue(entry(packages, STDLIB).production());
        ReportPackage prawn = entry(packages, PRAWN);
        assertEquals(List.of(new ReportUse(MODULE, ReportUse.PRODUCTION, ReportUse.BUNDLED)), prawn.uses());
        assertEquals(List.of(RUBY, "GPL-2.0-only"), prawn.licenses(), "a declared expression offers alternatives");
        assertEquals(Map.of(), prawn.notices());
        assertEquals(List.of(RUBY), entry(packages, JSON_GEM).licenses());
        assertEquals(List.of(MIT), entry(packages, RAKE).licenses());
        assertEquals(
            Map.of(ShippedFixtures.HOME + "gems/shared/gems/rake-13.0.6/MIT-LICENSE", MIT),
            entry(packages, RAKE).notices(), "a gem carries the legal files of its own directory"
        );
        assertEquals(List.of(), entry(packages, AFM).licenses(), "a gemspec that declares nothing declares nothing");
        assertEquals(
            List.of("Apache License, Version 2.0"), entry(packages, ShippedFixtures.SNAKEYAML).licenses(),
            "a nested archive takes the licenses its published POM declares"
        );
    }

    @Test
    void listsWhatOnlyTheNoticesName() {
        MavenProject module = this.scenario().module();
        Path build = Path.of(module.getBuild().getDirectory());
        String loader = "org.springframework.boot:spring-boot-loader:jar:4.2.1";
        ReportJson.write(
            build.resolve("airness/notices/components.json"), Map.of(
                "components", List.of(
                    Map.of("kind", "file", "name", "src/main/resources/fonts/Serif.ttf", "declared", "OFL-1.1 OR MIT"),
                    Map.of("kind", "file", "name", "rake-13.0.6.gem", "declared", MIT),
                    Map.of("kind", "maven", "name", STDLIB, "declared", MIT),
                    Map.of(
                        "kind", "maven", "name", loader, "declared", MIT, "archive", this.directory.resolve("jffi.jar")
                            .toString()
                    ), Map.of("kind", "npm", "name", "pkg:npm/kit@1.0.0", "declared", MIT)
                )
            )
        );
        List<ReportPackage> noticed = NoticedPackages.read(
            MODULE, build, this.module(module).packages().stream().filter(
                entry -> !entry.coordinate().equals(loader) && !entry.coordinate().startsWith("file:")
            ).toList()
        );
        assertEquals(
            List.of("file:src/main/resources/fonts/Serif.ttf", loader),
            noticed.stream().map(ReportPackage::coordinate).toList(), "a gem and a dependency are listed already"
        );
        assertEquals(List.of("OFL-1.1", MIT), noticed.getFirst().licenses());
        assertEquals(
            List.of(new ReportUse(MODULE, ReportUse.PRODUCTION, ReportUse.BUNDLED)), noticed.getFirst().uses()
        );
        assertTrue(this.read(module).keySet().containsAll(Set.of(loader, "file:src/main/resources/fonts/Serif.ttf")));
    }

    @Test
    void linksEachCarrierToWhatItCarriesInTheModulesGraph() {
        JsonNode graph = this.graph(this.scenario().module());
        assertEquals(
            List.of(BCPROV, JSON_GEM, RAKE, ShippedFixtures.SNAKEYAML),
            graph.path(STDLIB).valueStream().map(JsonNode::asText).toList()
        );
        assertEquals(List.of(AFM, PRAWN), graph.path(PDF).valueStream().map(JsonNode::asText).toList());
        assertTrue(graph.path(JFFI).isMissingNode(), "a dependency that carries nothing has no edge");
    }

    @Test
    @SneakyThrows
    void readsTheArchiveTheBuildDirectoryHoldsWhenMavenHoldsNone() {
        ShippedScenario scenario = this.scenario();
        MavenProject module = scenario.module();
        module.setArtifact(null);
        module.getBuild().setFinalName("product");
        Files.copy(scenario.finished(), Path.of(module.getBuild().getDirectory(), "product.jar"));
        assertTrue(this.read(module).containsKey(PRAWN));
        Files.delete(Path.of(module.getBuild().getDirectory(), "product.jar"));
        assertThrows(IllegalStateException.class, () -> this.read(module), "a missing archive is refused");
    }

    @Test
    void leavesTheInventoryOfAModuleThatDoesNotRepackageIntoAJarAlone() {
        MavenProject module = this.scenario().module();
        module.setPackaging("war");
        Map<String, ReportPackage> packages = this.read(module);
        assertEquals(Set.of(STDLIB, PDF, JFFI, JFFI_NATIVE, HUNSPELL, BCPROV), packages.keySet());
        assertTrue(packages.values().stream().allMatch(ReportPackage::production));
        assertFalse(MavenReportArtifacts.repackaged(module));
        MavenProject plain = InputProjects.project(this.directory.resolve("plain"));
        assertFalse(MavenReportArtifacts.repackaged(plain), "a JAR nothing repackages ships its dependencies whole");
    }

    @Test
    @SneakyThrows
    void stillRequiresTheSbomToListWhatTheArchiveLeavesOut() {
        MavenProject module = this.scenario().module();
        Path bom = Path.of(module.getBuild().getDirectory(), "bom.json");
        Files.writeString(bom, ShippedFixtures.BOM.replace("\"dk.dren\"", "\"dk.other\""));
        IllegalStateException refusal = assertThrows(IllegalStateException.class, () -> this.read(module));
        String message = String.valueOf(refusal.getMessage());
        assertTrue(message.contains("dk.dren:hunspell:2.2.0"), message);
    }

    @SneakyThrows
    private ShippedScenario scenario() {
        ShippedScenario scenario = ShippedFixtures.scenario(this.directory);
        MavenProject module = scenario.module();
        Path build = Files.createDirectories(this.directory.resolve("target"));
        module.getBuild().setDirectory(build.toString());
        Files.writeString(
            module.getBasedir().toPath().resolve("src/main/embedded/prawn-2.4.0.gem.license"),
            "SPDX-FileCopyrightText: 2008 Gregory Brown\nSPDX-License-Identifier: Ruby OR GPL-2.0-only\n"
        );
        ShippedFixtures.publishSnakeyaml(this.directory, "Apache License, Version 2.0");
        Artifact product = ShippedFixtures.artifact("com.example:product:1.0.0", scenario.finished());
        module.setArtifact(product);
        Artifact bouncy = ShippedFixtures.artifact(
            "org.bouncycastle:bcprov-jdk18on:1.79", this.directory.resolve("jffi.jar")
        );
        Set<Artifact> resolved = Set.copyOf(module.getArtifacts());
        module.setResolvedArtifacts(
            Stream.concat(resolved.stream(), Stream.of(bouncy))
                .collect(Collectors.toUnmodifiableSet())
        );
        ReportJson.write(
            build.resolve("airness/compliance/licenses.json"), Map.of(
                "generatedAt", STARTED.toString(), "packages", List.of(
                    license("org.jruby:jruby-stdlib:9.4.14.0"), license("org.asciidoctor:asciidoctorj-pdf:2.3.23"),
                    license("com.github.jnr:jffi:1.3.13"), license("dk.dren:hunspell:2.2.0"),
                    license("org.bouncycastle:bcprov-jdk18on:1.79")
                )
            )
        );
        ReportJson.write(
            build.resolve("dependency-check-report.json"), Map.of(
                "projectInfo", Map.of("reportDate", STARTED.toString()), "dependencies", List.of(),
                "scanInfo", Map.of(
                    "dataSource",
                    List.of(Map.of("name", "NVD API Last Modified", "timestamp", "2026-10-12T21:18:32Z"))
                )
            )
        );
        Files.copy(scenario.bom(), build.resolve("bom.json"));
        return scenario;
    }

    private static Map<String, Object> license(String coordinate) {
        String[] parts = coordinate.split(":", -1);
        return Map.of("group", parts[0], "artifact", parts[1], "version", parts[2], "declared", List.of(MIT));
    }

    private Map<String, ReportPackage> read(MavenProject module) {
        return this.module(module).packages().stream()
            .filter(entry -> !ReportUse.BUILD.equals(entry.uses().getFirst().scope()))
            .collect(Collectors.toMap(ReportPackage::coordinate, entry -> entry));
    }

    private static ReportPackage entry(Map<String, ReportPackage> packages, String coordinate) {
        return Optional.ofNullable(packages.get(coordinate)).orElseThrow();
    }

    @SneakyThrows
    private JsonNode graph(MavenProject module) {
        return new ObjectMapper().readTree(this.module(module).evidence().get("Graph"));
    }

    private ReportModule module(MavenProject module) {
        try (OsvStub osv = new OsvStub(); ReportMavenFixture maven = new ReportMavenFixture(this.directory)) {
            return new ReportInputs(STARTED, osv.scan(), maven.builder(), maven.request())
                .readAll(List.of(module), BuildTools.of(RecordedTools.of(), List.of(module))).getFirst();
        }
    }
}

package eu.ciechanowiec.airness.maven.shipped;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import lombok.SneakyThrows;
import org.apache.maven.artifact.Artifact;
import org.apache.maven.model.Plugin;
import org.apache.maven.project.MavenProject;
import org.cyclonedx.Version;
import org.cyclonedx.parsers.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The SBOM of a module that repackages marks what its archive leaves out as excluded and lists the gems and nested
 * Maven archives its shipped dependencies carry inside it, each depending from its carrier.
 */
class ShippedSbomTest {

    private static final String PRAWN = "pkg:gem/prawn@2.4.0";
    private static final String RAKE = "pkg:gem/rake@13.0.6";
    private static final String JSON_GEM = "pkg:gem/json@2.7.1?platform=java";
    private static final String AFM = "pkg:gem/afm@0.2.2";
    private static final String ROUGE = "pkg:gem/rouge@3.30.0";
    private static final String APACHE = "Apache License, Version 2.0";
    private static final String SYSTEM = "com.example:system:1.0.0";
    private static final String COMPONENTS = "components";
    private static final String REFERENCE = "bom-ref";
    private static final String REQUIRED = "required";
    private static final String EXCLUDED = "excluded";
    private static final int EXISTING = 6;
    private static final ObjectMapper JSON = new ObjectMapper();

    @TempDir
    private Path directory;

    @Test
    @SneakyThrows
    void reportsWhatItChangedOnceAndValidates() {
        ShippedScenario scenario = ShippedFixtures.scenario(this.directory);
        assertEquals(
            Optional.of(
                "The SBOM marks 2 component(s) the archive leaves out as excluded, lists 5 component(s) its"
                    + " dependencies carry inside it and 0 more the notices name"
            ),
            this.rewrite(scenario)
        );
        String rewritten = Files.readString(scenario.bom());
        assertEquals(
            List.of(), new JsonParser().validate(rewritten.getBytes(StandardCharsets.UTF_8), Version.VERSION_16)
        );
        String again = this.rewrite(scenario).orElseThrow();
        assertTrue(again.contains("lists 0 component(s)"), again);
        assertEquals(rewritten, Files.readString(scenario.bom()), "a second run changes nothing");
    }

    @Test
    void excludesWhatTheArchiveLeavesOutByItsClassifierToo() {
        Map<String, String> scopes = this.rewritten().path(COMPONENTS).valueStream().limit(EXISTING).collect(
            Collectors.toMap(
                component -> component.path(REFERENCE).asText(), component -> component.path("scope").asText(REQUIRED)
            )
        );
        assertEquals(
            Map.of(
                ShippedFixtures.STDLIB, REQUIRED, ShippedFixtures.PDF, REQUIRED, ShippedFixtures.JFFI, REQUIRED,
                ShippedFixtures.JFFI_NATIVE, EXCLUDED, ShippedFixtures.HUNSPELL, EXCLUDED, ShippedFixtures.BCPROV,
                REQUIRED
            ),
            scopes, "a component the document lists already and a dependency carries inside it ships"
        );
    }

    @Test
    void appendsEachCarriedComponentOnceInTheOrderOfReferences() {
        assertEquals(
            List.of(AFM, JSON_GEM, PRAWN, RAKE, ShippedFixtures.SNAKEYAML),
            this.rewritten().path(COMPONENTS).valueStream().skip(EXISTING)
                .map(component -> component.path(REFERENCE).asText()).toList(),
            "the filtered gem, the unversioned one, the unproven layout and the existing component are not added"
        );
    }

    @Test
    @SneakyThrows
    void describesAGemByItsDeclarationOrItsGemspecAndANestedArchiveByItsLayout() {
        JsonNode document = this.rewritten();
        assertEquals(
            JSON.readTree(
                """
                    {"type":"library","bom-ref":"%1$s","name":"prawn","version":"2.4.0",
                    "licenses":[{"license":{"id":"Ruby"}}],"purl":"%1$s"}""".formatted(PRAWN)
            ),
            component(document, PRAWN), "the module's declaration overrides the gemspec's licenses"
        );
        assertEquals(
            JSON.readTree(
                """
                    {"type":"library","bom-ref":"%1$s","group":"org.snakeyaml","name":"snakeyaml-engine",
                    "version":"2.9","licenses":[{"license":{"name":"%2$s"}}],"purl":"%1$s"}"""
                    .formatted(ShippedFixtures.SNAKEYAML, APACHE)
            ),
            component(document, ShippedFixtures.SNAKEYAML), "a nested archive takes the licenses its POM declares"
        );
        assertEquals("MIT", component(document, RAKE).path("licenses").path(0).path("license").path("id").asText());
    }

    @Test
    void makesEachCarrierDependOnWhatItCarries() {
        Map<String, List<String>> edges = edges(this.rewritten());
        assertEquals(
            List.of(JSON_GEM, RAKE, ShippedFixtures.BCPROV, ShippedFixtures.SNAKEYAML), edges.get(
                ShippedFixtures.STDLIB
            ),
            "the nested archive's own Maven metadata proves the prefix that names the Bouncy Castle group"
        );
        assertEquals(List.of(AFM, PRAWN), edges.get(ShippedFixtures.PDF));
        assertEquals(
            List.of(), edges.get(ShippedFixtures.SNAKEYAML), "every component is listed among the dependencies"
        );
        assertEquals(
            List.of(
                ShippedFixtures.PRODUCT, ShippedFixtures.STDLIB, ShippedFixtures.JFFI, ShippedFixtures.JFFI_NATIVE,
                ShippedFixtures.HUNSPELL, ShippedFixtures.BCPROV, AFM, JSON_GEM, PRAWN, RAKE, ShippedFixtures.PDF,
                ShippedFixtures.SNAKEYAML
            ),
            List.copyOf(edges.keySet()), "the missing entries follow the existing ones in the order of references"
        );
    }

    @Test
    @SneakyThrows
    void leavesTheSbomOfAModuleThatDoesNotRepackageAlone() {
        Path bom = Files.writeString(this.directory.resolve("bom.json"), ShippedFixtures.BOM);
        MavenProject library = ShippedFixtures.project(ShippedFixtures.module(this.directory), new Plugin());
        assertEquals(
            Optional.empty(), this.rewrite(
                new ShippedScenario(() -> library, this.directory.resolve("missing.jar"), bom)
            )
        );
        assertEquals(ShippedFixtures.BOM, Files.readString(bom));
    }

    @Test
    void keepsTheLayoutTheCycloneDxPluginWrites() {
        List<Artifact> everything = List.of(
            ShippedFixtures.artifact("org.jruby:jruby-stdlib:9.4.14.0", null), ShippedFixtures.artifact(
                "org.asciidoctor:asciidoctorj-pdf:2.3.23", null
            ),
            ShippedFixtures.artifact("com.github.jnr:jffi:1.3.13", null), ShippedFixtures.artifact(
                "com.github.jnr:jffi:1.3.13:native", null
            ),
            ShippedFixtures.artifact("dk.dren:hunspell:2.2.0", null), ShippedFixtures.artifact(
                "org.bouncycastle:bcprov-jdk18on:1.79", null
            )
        );
        ShippedSbom.Rewritten unchanged = ShippedSbom.rewrite(
            ShippedFixtures.BOM, Optional.of(new ShippedSbom.Shipped(everything, Map.of())), List.of()
        );
        assertEquals(
            ShippedFixtures.BOM, unchanged.json(), "nothing to change leaves every byte as the plugin wrote it"
        );
        assertEquals(0, unchanged.excluded());
        assertEquals(0, unchanged.embedded());
    }

    @Test
    @SneakyThrows
    void attachesWhatADependencyOutsideTheDocumentCarriesToTheModule() {
        ShippedSbom.Rewritten rewritten = ShippedSbom.rewrite(
            ShippedFixtures.BOM, Optional.of(
                new ShippedSbom.Shipped(
                    List.of(ShippedFixtures.artifact(SYSTEM, null)), Map.of(
                        "com.example:system:jar:1.0.0",
                        List.of(
                            new EmbeddedComponents.Embedded(ROUGE, "", "rouge", "3.30.0", List.of("MIT"), Map.of())
                        )
                    )
                )
            ), List.of()
        );
        assertEquals(EXISTING, rewritten.excluded(), "nothing the document lists ships");
        assertEquals(
            List.of(
                ShippedFixtures.STDLIB, ShippedFixtures.PDF, ShippedFixtures.JFFI, ShippedFixtures.JFFI_NATIVE,
                ShippedFixtures.HUNSPELL, ShippedFixtures.BCPROV, ROUGE
            ),
            edges(JSON.readTree(rewritten.json())).get(ShippedFixtures.PRODUCT)
        );
    }

    @Test
    void refusesADocumentThatIsNoValidCycloneDx() {
        String other = ShippedFixtures.BOM.replace("\"CycloneDX\"", "\"Other\"");
        Map<String, List<EmbeddedComponents.Embedded>> carried = Map.of(
            "com.example:system:jar:1.0.0",
            List.of(new EmbeddedComponents.Embedded(ROUGE, "", "rouge", "3.30.0", List.of(), Map.of()))
        );
        IllegalStateException refused = assertThrows(
            IllegalStateException.class, () -> ShippedSbom.rewrite(
                other,
                Optional.of(
                    new ShippedSbom.Shipped(List.of(ShippedFixtures.artifact(SYSTEM, null)), carried)
                ), List.of()
            )
        );
        assertTrue(
            String.valueOf(refused.getMessage()).startsWith("Invalid rewritten SBOM: "), refused::getMessage
        );
    }

    @Test
    void namesADependencyByGroupNameVersionAndClassifier() {
        JsonNode jffi = JSON.valueToTree(
            Map.of("group", "com.github.jnr", "name", "jffi", "version", "1.3.13", "purl", ShippedFixtures.JFFI_NATIVE)
        );
        assertTrue(Coordinate.of(ShippedFixtures.artifact("com.github.jnr:jffi:1.3.13:native", null)).names(jffi));
        assertFalse(Coordinate.of(ShippedFixtures.artifact("com.github.jnr:jffi:1.3.13", null)).names(jffi));
        assertFalse(Coordinate.of(ShippedFixtures.artifact("com.github.jnr:jffi:1.3.12:native", null)).names(jffi));
        assertFalse(Coordinate.of(ShippedFixtures.artifact("com.github.jnr:jffi-x:1.3.13:native", null)).names(jffi));
        assertFalse(Coordinate.of(ShippedFixtures.artifact("org.github.jnr:jffi:1.3.13:native", null)).names(jffi));
        Artifact snapshot = ShippedFixtures.artifact("com.example:lib:1.0-20240101.120000-1", null);
        snapshot.setBaseVersion("1.0-SNAPSHOT");
        JsonNode named = JSON.valueToTree(Map.of("group", "com.example", "name", "lib", "version", "1.0-SNAPSHOT"));
        assertTrue(Coordinate.of(snapshot).names(named), "a snapshot is named by its base version too");
    }

    // The scenario with the published POM of snakeyaml-engine, and none of the Bouncy Castle archive.
    @SneakyThrows
    private JsonNode rewritten() {
        ShippedScenario scenario = ShippedFixtures.scenario(this.directory);
        ShippedFixtures.publishSnakeyaml(this.directory, APACHE);
        this.rewrite(scenario);
        return JSON.readTree(Files.readString(scenario.bom()));
    }

    private Optional<String> rewrite(ShippedScenario scenario) {
        try (ReportMavenFixture maven = new ReportMavenFixture(this.directory)) {
            return ShippedSbomFile.rewrite(
                scenario.module(), Optional.of(scenario.finished()), maven.builder(), maven.request()
            );
        }
    }

    private static JsonNode component(JsonNode document, String reference) {
        return document.path(COMPONENTS).valueStream()
            .filter(component -> reference.equals(component.path(REFERENCE).asText())).findFirst().orElseThrow();
    }

    private static Map<String, List<String>> edges(JsonNode document) {
        Map<String, List<String>> edges = new LinkedHashMap<>();
        document.path("dependencies").valueStream().forEach(
            entry -> edges.put(
                entry.path("ref").asText(), entry.path("dependsOn").valueStream().map(JsonNode::asText).toList()
            )
        );
        return edges;
    }
}

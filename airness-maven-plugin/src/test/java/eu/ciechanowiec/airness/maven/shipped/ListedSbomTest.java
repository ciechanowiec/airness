package eu.ciechanowiec.airness.maven.shipped;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import eu.ciechanowiec.airness.maven.npm.CarriedPlace;
import eu.ciechanowiec.airness.maven.npm.ShippedPackage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.SneakyThrows;
import org.apache.maven.model.Plugin;
import org.apache.maven.project.MavenProject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The SBOM lists every component the notices name, each beneath whatever brings it, and refuses to leave one out.
 */
class ListedSbomTest {

    private static final String KIT = "pkg:npm/%40scope/kit@2.0.0";
    private static final String PAD = "pkg:npm/left-pad@1.3.0";
    private static final String FONT = "library/src/main/resources/sample.ttf";
    private static final String FONT_REFERENCE = "file:" + FONT;
    private static final String LOADER = "pkg:maven/org.springframework.boot/spring-boot-loader@4.2.1?type=jar";
    private static final String DIGEST = "ab".repeat(32);
    private static final String EXCLUDED = "\"excluded\"";
    private static final ObjectMapper JSON = new ObjectMapper();

    @TempDir
    private Path directory;

    @Test
    void listsAnNpmPackageWithItsScopeItsLicenseAndWhatItRequires() {
        JsonNode document = rewritten(
            List.of(npm(PAD, true, List.of(KIT, "pkg:npm/elsewhere@1.0.0")), npm(KIT, false, List.of()))
        );
        assertAll(
            () -> assertEquals(
                read(
                    """
                        {"type":"library","bom-ref":"%1$s","group":"@scope","name":"kit","version":"2.0.0",
                        "licenses":[{"expression":"MIT OR Apache-2.0"}],"purl":"%1$s"}""".formatted(KIT)
                ), component(document, KIT)
            ),
            () -> assertEquals(List.of(KIT), edges(document, PAD), "a package this product does not ship has no edge"),
            () -> assertEquals(PAD, edges(document, ShippedFixtures.PRODUCT).getLast()),
            () -> assertFalse(edges(document, ShippedFixtures.PRODUCT).contains(KIT), "only a member's own edge")
        );
    }

    @Test
    void listsACarriedPackageBeneathItsCarrierWithTheLicenseItsFileWasReadAs() {
        String busboy = "pkg:npm/busboy?carried_by=left-pad%401.3.0&path=dist/busboy";
        ObjectNode entry = GeneratedNotices.location(GeneratedNotices.NPM).put(GeneratedNotices.NAME, busboy)
            .put(GeneratedNotices.DECLARED, "MIT");
        ListedComponent.edges(
            entry, new ShippedPackage.Edges(
                false, List.of(), List.of(PAD),
                Optional.of(new CarriedPlace(busboy, "left-pad@1.3.0", "dist/busboy", true))
            ), Optional.empty()
        );
        JsonNode document = rewritten(List.of(npm(PAD, true, List.of(busboy)), ListedComponent.of(entry)));
        assertAll(
            () -> assertEquals(
                read(
                    """
                        {"type":"library","bom-ref":"%1$s","name":"busboy",
                        "licenses":[{"license":{"id":"MIT","acknowledgement":"concluded"}}],"purl":"%1$s",
                        "properties":[{"name":"airness:carried","value":"left-pad@1.3.0/dist/busboy"}]}"""
                        .formatted(busboy)
                ), component(document, busboy)
            ),
            () -> assertEquals(List.of(busboy), edges(document, PAD)),
            () -> assertFalse(edges(document, ShippedFixtures.PRODUCT).contains(busboy))
        );
        JsonNode choice = rewritten(
            List.of(ListedComponent.of(entry.put(GeneratedNotices.DECLARED, "MIT AND ISC")))
        );
        assertEquals(
            read("{\"expression\":\"MIT AND ISC\",\"acknowledgement\":\"concluded\"}"),
            component(choice, busboy).path("licenses").path(0)
        );
    }

    @Test
    void listsADeclaredFileWithItsDigestBeneathTheSiblingThatBringsIt() {
        ObjectNode entry = GeneratedNotices.location(GeneratedNotices.FILE).put(GeneratedNotices.NAME, FONT)
            .put(GeneratedNotices.DECLARED, "OFL-1.1").put(GeneratedNotices.DIGEST, DIGEST);
        ListedComponent.carrier(entry, Optional.of(ShippedFixtures.artifact("com.github.jnr:jffi:1.3.13", null)));
        JsonNode document = rewritten(List.of(ListedComponent.of(entry)));
        assertEquals(
            read(
                """
                    {"type":"file","bom-ref":"%s","name":"%s","hashes":[{"alg":"SHA-256","content":"%s"}],
                    "licenses":[{"license":{"id":"OFL-1.1"}}]}""".formatted(FONT_REFERENCE, FONT, DIGEST)
            ), component(document, FONT_REFERENCE)
        );
        assertEquals(List.of(FONT_REFERENCE), edges(document, ShippedFixtures.JFFI));
    }

    @Test
    void listsAMavenArtifactTheGraphDoesNotKnowAndNoneItDoes() {
        JsonNode document = rewritten(
            List.of(
                maven("org.springframework.boot:spring-boot-loader:4.2.1"),
                maven("com.github.jnr:jffi:1.3.13:native")
            )
        );
        assertEquals("spring-boot-loader", component(document, LOADER).path("name").asText());
        assertEquals(LOADER, component(document, LOADER).path("purl").asText());
        assertEquals(LOADER, edges(document, ShippedFixtures.PRODUCT).getLast());
        assertEquals(
            1, document.path("components").valueStream()
                .filter(each -> ShippedFixtures.JFFI_NATIVE.equals(each.path("bom-ref").asText())).count()
        );
    }

    @Test
    void takesADeclaredGemForTheGemTheArchiveCarries() {
        ListedComponent prawn = file("prawn-2.4.0.gem");
        ListedComponent json = file("json-2.7.1-java.gem");
        assertTrue(prawn.named(read("{\"name\":\"prawn\",\"version\":\"2.4.0\",\"purl\":\"pkg:gem/prawn@2.4.0\"}")));
        assertTrue(
            json.named(
                read("{\"name\":\"json\",\"version\":\"2.7.1\",\"purl\":\"pkg:gem/json@2.7.1?platform=java\"}")
            )
        );
        assertFalse(json.named(read("{\"name\":\"json\",\"version\":\"2.7.1\",\"purl\":\"pkg:gem/json@2.7.1\"}")));
        assertFalse(prawn.named(read("{\"name\":\"prawn\",\"version\":\"2.4.0\",\"purl\":\"pkg:npm/prawn@2.4.0\"}")));
    }

    @Test
    void keepsWhatItAddedWhenTheArchiveIsReadAgain() {
        List<ListedComponent> listed = List.of(npm(PAD, true, List.of(KIT)), npm(KIT, false, List.of()));
        Optional<ShippedSbom.Shipped> archive = Optional.of(new ShippedSbom.Shipped(List.of(), Map.of()));
        ShippedSbom.Rewritten first = ShippedSbom.rewrite(ShippedFixtures.BOM, archive, listed);
        ShippedSbom.Rewritten again = ShippedSbom.rewrite(first.json(), archive, listed);
        assertAll(
            () -> assertEquals(2, first.listed()), () -> assertEquals(0, again.listed()),
            () -> assertEquals(first.json(), again.json())
        );
    }

    @Test
    void refusesToMarkAComponentTheNoticesNameAsLeftOut() {
        String excluded = ShippedFixtures.BOM.replace(
            "\"name\" : \"hunspell\",", "\"name\" : \"hunspell\", \"scope\" : " + EXCLUDED + ","
        );
        IllegalStateException refused = assertThrows(
            IllegalStateException.class,
            () -> ShippedSbom.rewrite(excluded, Optional.empty(), List.of(maven("dk.dren:hunspell:2.2.0")))
        );
        assertEquals(
            "The SBOM leaves out component(s) the third-party notices name: dk.dren:hunspell:2.2.0",
            refused.getMessage()
        );
        assertEquals(List.of("hunspell-2.2.0.jar"), ShippedSbom.excluded(excluded));
        assertEquals(
            List.of("jffi-1.3.13-native.jar"),
            ShippedSbom.excluded(
                "{\"components\":[{\"name\":\"jffi\",\"version\":\"1.3.13\",\"scope\":\"excluded\",\"purl\":\""
                    + ShippedFixtures.JFFI_NATIVE + "\"}]}"
            )
        );
    }

    @Test
    @SneakyThrows
    void rewritesTheSbomOfAModuleThatBuildsNoArchive() {
        MavenProject module = ShippedFixtures.project(ShippedFixtures.module(this.directory), new Plugin());
        module.getBuild().setDirectory(this.directory.toString());
        Files.writeString(this.directory.resolve("bom.json"), ShippedFixtures.BOM);
        assertEquals(List.of(), ShippedSbomFile.excluded(this.directory));
        assertEquals(List.of(), ShippedSbomFile.excluded(this.directory.resolve("absent")));
        ObjectNode entry = location(PAD, true, List.of()).put(GeneratedNotices.NAME, PAD);
        new GeneratedNotices(this.directory).write("notices", "license", List.of(entry), List.of());
        try (ReportMavenFixture maven = new ReportMavenFixture(this.directory)) {
            String report = ShippedSbomFile.rewrite(module, Optional.empty(), maven.builder(), maven.request())
                .orElseThrow();
            assertTrue(report.endsWith("and 1 more the notices name"), report);
        }
        assertEquals(
            "left-pad", component(JSON.readTree(this.directory.resolve("bom.json").toFile()), PAD).path("name").asText()
        );
    }

    private static JsonNode rewritten(List<ListedComponent> listed) {
        return read(ShippedSbom.rewrite(ShippedFixtures.BOM, Optional.empty(), listed).json());
    }

    private static ListedComponent npm(String purl, boolean direct, List<String> requires) {
        return ListedComponent.of(location(purl, direct, requires));
    }

    private static ObjectNode location(String purl, boolean direct, List<String> requires) {
        ObjectNode entry = GeneratedNotices.location(GeneratedNotices.NPM).put(GeneratedNotices.NAME, purl)
            .put(GeneratedNotices.DECLARED, "MIT OR Apache-2.0");
        ListedComponent.edges(entry, new ShippedPackage.Edges(direct, requires), Optional.empty());
        return entry;
    }

    private static ListedComponent maven(String coordinate) {
        return ListedComponent.of(
            ListedComponent.coordinate(
                GeneratedNotices.location(GeneratedNotices.MAVEN).put(GeneratedNotices.NAME, coordinate)
                    .put(GeneratedNotices.DECLARED, "Apache-2.0"),
                ShippedFixtures.artifact(coordinate, null)
            )
        );
    }

    private static ListedComponent file(String name) {
        return ListedComponent.of(
            GeneratedNotices.location(GeneratedNotices.FILE).put(GeneratedNotices.NAME, name)
        );
    }

    private static JsonNode component(JsonNode document, String reference) {
        return document.path("components").valueStream()
            .filter(component -> reference.equals(component.path("bom-ref").asText())).findFirst().orElseThrow();
    }

    private static List<String> edges(JsonNode document, String reference) {
        return document.path("dependencies").valueStream()
            .filter(entry -> reference.equals(entry.path("ref").asText()))
            .flatMap(entry -> entry.path("dependsOn").valueStream()).map(JsonNode::asText).toList();
    }

    @SneakyThrows
    private static JsonNode read(String json) {
        return JSON.readTree(json);
    }
}

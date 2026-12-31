package eu.ciechanowiec.airness.it.maven;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import eu.ciechanowiec.airness.it.Sbom;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The SBOM one build of the SBOM consumer wrote, read before a later build replaces it.
 *
 * @param text its text, or nothing when the build wrote none
 */
record SbomInventory(Optional<String> text) {

    private static final String TEXT = "commons-text";
    private static final String LANG = "commons-lang3";
    private static final String CODEC = "commons-codec";

    /**
     * Holds the SBOM to what a consumer relies on: the format, the product, each dependency with its scope and its
     * place in the graph, no test dependency, and no value that changes from build to build or names this machine.
     *
     * @param product   the artifact the SBOM is of
     * @param directory the directory the build ran in
     */
    void assertDescribes(String product, Path directory) {
        String written = this.text.orElseThrow(() -> new AssertionError("the build wrote no SBOM"));
        Sbom sbom = Sbom.of(written);
        JsonNode bom = sbom.document();
        assertDependencies(sbom, product(bom));
        assertAll(
            () -> assertEquals("CycloneDX", bom.path("bomFormat").asText()),
            () -> assertEquals("1.6", bom.path("specVersion").asText()),
            () -> assertEquals(product, product(bom).path("name").asText()),
            () -> assertEquals("9.4.2", product(bom).path("version").asText()),
            () -> assertFalse(bom.has("serialNumber"), "a serial number changes with every build"),
            () -> assertFalse(bom.path("metadata").has("timestamp"), "a timestamp changes with every build"),
            () -> assertFalse(written.contains(directory.toString()), "the project's directory"),
            () -> assertFalse(written.contains(System.getProperty("user.home")), "the home directory")
        );
    }

    private static void assertDependencies(Sbom sbom, JsonNode product) {
        Map<String, JsonNode> components = sbom.components().stream()
            .collect(Collectors.toUnmodifiableMap(component -> component.path("name").asText(), Function.identity()));
        Set<String> names = sbom.names();
        assertTrue(names.containsAll(Set.of(TEXT, LANG, CODEC, "jspecify")), names::toString);
        assertTrue(names.stream().noneMatch(name -> name.startsWith("junit")), names::toString);
        JsonNode text = component(components, TEXT);
        List<String> direct = sbom.dependencies(reference(product)::equals);
        List<String> transitive = sbom.dependencies(reference(text)::equals);
        assertAll(
            () -> assertEquals("optional", text.path("scope").asText()),
            () -> assertTrue(direct.contains(reference(text)), direct::toString),
            () -> assertTrue(direct.contains(reference(component(components, CODEC))), direct::toString),
            () -> assertTrue(transitive.contains(reference(component(components, LANG))), transitive::toString)
        );
    }

    private static JsonNode product(JsonNode bom) {
        return bom.path("metadata").path("component");
    }

    private static JsonNode component(Map<String, JsonNode> components, String name) {
        return Optional.ofNullable(components.get(name)).orElseThrow(() -> new AssertionError("no component " + name));
    }

    private static String reference(JsonNode component) {
        return component.path("bom-ref").asText();
    }
}

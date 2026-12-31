package eu.ciechanowiec.airness.it;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * A CycloneDX SBOM a consumer build wrote.
 *
 * @param document its root
 */
public record Sbom(JsonNode document) {

    /**
     * Reads an SBOM.
     *
     * @param text its text
     * @return the SBOM
     */
    public static Sbom of(String text) {
        return new Sbom(JsonText.read(text));
    }

    /**
     * The components it lists.
     *
     * @return the components
     */
    public List<JsonNode> components() {
        return this.document.path("components").valueStream().toList();
    }

    /**
     * The names of the components it lists.
     *
     * @return the names
     */
    public Set<String> names() {
        return this.components().stream().map(component -> component.path("name").asText())
            .collect(Collectors.toUnmodifiableSet());
    }

    /**
     * What a component of its dependency graph depends on.
     *
     * @param dependent tells the component by its reference
     * @return the references of what the first such component depends on, none when the graph holds no such component
     */
    public List<String> dependencies(Predicate<String> dependent) {
        return this.document.path("dependencies").valueStream()
            .filter(entry -> dependent.test(entry.path("ref").asText())).findFirst().stream()
            .flatMap(entry -> JsonText.texts(entry.path("dependsOn")).stream()).toList();
    }
}

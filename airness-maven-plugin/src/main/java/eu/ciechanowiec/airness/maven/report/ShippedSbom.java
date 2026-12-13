package eu.ciechanowiec.airness.maven.report;

import com.fasterxml.jackson.core.util.DefaultIndenter;
import com.fasterxml.jackson.core.util.DefaultPrettyPrinter;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import eu.ciechanowiec.airness.maven.report.evidence.ModuleArtifacts;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import lombok.SneakyThrows;
import lombok.experimental.UtilityClass;
import org.apache.maven.artifact.Artifact;

/**
 * The SBOM of a module that repackages, told what its finished archive ships rather than what Maven resolved.
 *
 * <p>The CycloneDX Maven plugin writes {@code bom.json} from the dependency graph, which a repackaging module's archive
 * departs from two ways, and {@link ShippedSbomFile} rewrites the file with this. A dependency the shade's artifact set
 * leaves out, or one of provided scope, does not ship, so its component is marked {@code excluded}. A dependency
 * archive can carry components no Maven metadata names, Ruby gems and archives nested in a Maven repository's layout,
 * which {@link EmbeddedComponents} reads from what the archive contributes to the finished one. Each is added once, by
 * its package URL, as a component the dependency that carries it depends on. Everything else of the document, its
 * order and its layout, stays as the plugin wrote it, the new components and dependency entries following the existing
 * ones in the order of their references.
 */
@UtilityClass
public final class ShippedSbom {

    private static final String COMPONENTS = "components";
    private static final String DEPENDENCIES = "dependencies";
    private static final String DEPENDS_ON = "dependsOn";
    private static final String REFERENCE = "ref";
    private static final String SCOPE = "scope";
    private static final String EXCLUDED = "excluded";
    private static final Pattern CLASSIFIER = Pattern.compile("[?&]classifier=([^&#]*)");
    private static final ObjectMapper JSON = new ObjectMapper();

    /**
     * Rewrites an SBOM's text.
     *
     * @param bom     the SBOM as the CycloneDX Maven plugin wrote it
     * @param shipped the dependencies the finished archive ships
     * @param carried the components each shipped dependency carries into the finished archive, by its identity
     * @return the rewritten SBOM, which the schema of its CycloneDX version accepts
     */
    @SneakyThrows
    static Rewritten rewrite(
        String bom, Collection<Artifact> shipped, Map<String, List<EmbeddedComponents.Embedded>> carried
    ) {
        ObjectNode document = (ObjectNode) JSON.readTree(bom);
        ArrayNode components = document.withArrayProperty(COMPONENTS);
        Set<String> embedded = carried.values().stream().flatMap(List::stream)
            .map(EmbeddedComponents.Embedded::reference).collect(Collectors.toUnmodifiableSet());
        List<ObjectNode> excluded = components.valueStream().filter(ObjectNode.class::isInstance)
            .map(ObjectNode.class::cast)
            .filter(component -> !embedded.contains(reference(component)))
            .filter(component -> shipped.stream().noneMatch(artifact -> names(component, artifact)))
            .toList();
        excluded.forEach(component -> component.put(SCOPE, EXCLUDED));
        Set<String> existing = components.valueStream().map(ShippedSbom::reference)
            .collect(Collectors.toUnmodifiableSet());
        Map<String, EmbeddedComponents.Embedded> added = new TreeMap<>();
        Map<String, Set<String>> edges = new TreeMap<>();
        carried.forEach(
            (identity, inside) -> {
                String carrier = carrier(document, shipped, identity);
                inside.forEach(
                    component -> {
                        if (!existing.contains(component.reference())) {
                            added.putIfAbsent(component.reference(), component);
                        }
                        edges.computeIfAbsent(carrier, _ -> new TreeSet<>()).add(component.reference());
                    }
                );
            }
        );
        added.values().forEach(component -> components.add(JSON.valueToTree(component.component())));
        link(document.withArrayProperty(DEPENDENCIES), added.keySet(), edges);
        String json = JSON.writer(
            new DefaultPrettyPrinter().withArrayIndenter(DefaultIndenter.SYSTEM_LINEFEED_INSTANCE)
        ).writeValueAsString(document);
        ReportSbom.validate(json, "rewritten SBOM");
        return new Rewritten(json, excluded.size(), added.size());
    }

    // Every new component is listed with what it depends on, which is nothing, and each carrier depends on what it
    // carries. A dependency entry the document lacks is added after the existing ones, in the order of references.
    private static void link(ArrayNode dependencies, Collection<String> added, Map<String, Set<String>> edges) {
        Map<String, ObjectNode> entries = dependencies.valueStream().filter(ObjectNode.class::isInstance)
            .map(ObjectNode.class::cast)
            .collect(
                Collectors.toMap(
                    entry -> entry.path(REFERENCE).asText(), entry -> entry, (first, _) -> first, LinkedHashMap::new
                )
            );
        Set<String> missing = new TreeSet<>(added);
        missing.addAll(edges.keySet());
        missing.removeAll(entries.keySet());
        missing.forEach(
            reference -> {
                ObjectNode entry = dependencies.addObject().put(REFERENCE, reference);
                entry.putArray(DEPENDS_ON);
                entries.put(reference, entry);
            }
        );
        edges.forEach(
            (carrier, inside) -> {
                ArrayNode dependsOn = Objects.requireNonNull(entries.get(carrier)).withArrayProperty(DEPENDS_ON);
                Set<String> present = dependsOn.valueStream().map(JsonNode::asText)
                    .collect(Collectors.toUnmodifiableSet());
                inside.stream().filter(reference -> !present.contains(reference)).forEach(dependsOn::add);
            }
        );
    }

    // The component of the dependency that carries something, or the module's own when the document lists none.
    private static String carrier(ObjectNode document, Collection<Artifact> shipped, String identity) {
        return shipped.stream().filter(artifact -> ModuleArtifacts.identity(artifact).equals(identity)).flatMap(
            artifact -> document.path(COMPONENTS).valueStream().filter(component -> names(component, artifact))
        ).findFirst().map(ShippedSbom::reference)
            .orElseGet(() -> reference(document.path("metadata").path("component")));
    }

    /**
     * Whether an SBOM component is a dependency: the same group, name, version and classifier.
     *
     * @param component the component
     * @param artifact  the dependency
     * @return whether the component names the dependency
     */
    static boolean names(JsonNode component, Artifact artifact) {
        String named = CLASSIFIER.matcher(component.path("purl").asText()).results().findFirst()
            .map(classifier -> URLDecoder.decode(classifier.group(1), StandardCharsets.UTF_8)).orElse("");
        String version = component.path("version").asText();
        boolean coordinate = component.path("group").asText().equals(artifact.getGroupId())
            && component.path("name").asText().equals(artifact.getArtifactId());
        boolean release = version.equals(artifact.getVersion()) || version.equals(artifact.getBaseVersion());
        return coordinate && release && named.equals(Optional.ofNullable(artifact.getClassifier()).orElse(""));
    }

    private static String reference(JsonNode component) {
        return component.path(ReportSbom.REFERENCE).asText();
    }

    /**
     * A rewritten SBOM.
     *
     * @param json     its text
     * @param excluded how many components it marks excluded
     * @param embedded how many embedded components it adds
     */
    public record Rewritten(String json, int excluded, int embedded) {
    }
}

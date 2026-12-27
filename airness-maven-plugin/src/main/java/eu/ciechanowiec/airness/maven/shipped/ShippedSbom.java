package eu.ciechanowiec.airness.maven.shipped;

import com.fasterxml.jackson.core.util.DefaultIndenter;
import com.fasterxml.jackson.core.util.DefaultPrettyPrinter;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import eu.ciechanowiec.airness.maven.report.evidence.ModuleArtifacts;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import lombok.experimental.UtilityClass;
import org.apache.maven.artifact.Artifact;

/**
 * A module's SBOM, told what its product ships rather than what Maven resolved.
 *
 * <p>The CycloneDX Maven plugin writes {@code bom.json} from the dependency graph, which knows no npm package and no
 * file whose provenance a module declares, and {@link ShippedSbomFile} rewrites the file with this. Every component
 * the module's notices name that the document lacks is added, beneath the module or the sibling module that brings it,
 * and an npm package beneath the packages that require it.
 *
 * <p>The archive of a module that repackages departs from the graph two more ways. A dependency the shade's artifact
 * set leaves out, or one of provided scope, does not ship, so its component is marked {@code excluded}. A dependency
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
    private static final ObjectMapper JSON = new ObjectMapper();

    /**
     * Rewrites an SBOM's text.
     *
     * @param bom     the SBOM as the CycloneDX Maven plugin wrote it
     * @param archive what the finished archive of a module that repackages ships, empty for any other module
     * @param listed  the components the module's notices name
     * @return the rewritten SBOM, which the schema of its CycloneDX version accepts
     * @throws IllegalStateException when a component the notices name is still missing or marked excluded
     */
    @SneakyThrows
    static Rewritten rewrite(String bom, Optional<Shipped> archive, List<ListedComponent> listed) {
        ObjectNode document = (ObjectNode) JSON.readTree(bom);
        int excluded = archive.map(shipped -> excluded(document, shipped, listed)).orElse(0);
        int embedded = archive.map(shipped -> embedded(document, shipped)).orElse(0);
        int added = listed(document, listed);
        covered(document, listed);
        String json = JSON.writer(
            new DefaultPrettyPrinter().withArrayIndenter(DefaultIndenter.SYSTEM_LINEFEED_INSTANCE)
        ).writeValueAsString(document);
        CycloneDx.validate(json, "rewritten SBOM");
        return new Rewritten(json, excluded, embedded, added);
    }

    /**
     * The archives a document marks as left out of the product.
     *
     * @param bom the SBOM's text
     * @return the file name each excluded component's archive has in a repository
     */
    @SneakyThrows
    static List<String> excluded(String bom) {
        return JSON.readTree(bom).path(COMPONENTS).valueStream()
            .filter(component -> EXCLUDED.equals(component.path(SCOPE).asText())).map(Coordinate::archive).toList();
    }

    private static int excluded(ObjectNode document, Shipped archive, List<ListedComponent> listed) {
        Set<String> embedded = archive.carried().values().stream().flatMap(List::stream)
            .map(EmbeddedComponents.Embedded::reference).collect(Collectors.toUnmodifiableSet());
        List<Coordinate> shipped = archive.artifacts().stream().map(Coordinate::of).toList();
        List<ObjectNode> excluded = components(document).filter(ObjectNode.class::isInstance)
            .map(ObjectNode.class::cast)
            .filter(component -> !embedded.contains(reference(component)))
            .filter(component -> shipped.stream().noneMatch(coordinate -> coordinate.names(component)))
            .filter(component -> listed.stream().noneMatch(each -> each.named(component)))
            .toList();
        excluded.forEach(component -> component.put(SCOPE, EXCLUDED));
        return excluded.size();
    }

    private static int embedded(ObjectNode document, Shipped archive) {
        Map<String, Map<String, Object>> added = new TreeMap<>();
        Map<String, Set<String>> edges = new TreeMap<>();
        archive.carried().forEach(
            (identity, inside) -> {
                String carrier = carrier(document, archive.artifacts(), identity);
                inside.forEach(
                    component -> {
                        added.putIfAbsent(component.reference(), component.component());
                        edges.computeIfAbsent(carrier, _ -> new TreeSet<>()).add(component.reference());
                    }
                );
            }
        );
        return append(document, added, edges);
    }

    // The components the notices name and the document lacks, each beneath whatever brings it.
    private static int listed(ObjectNode document, List<ListedComponent> listed) {
        List<ListedComponent> absent = listed.stream()
            .filter(each -> components(document).noneMatch(each::named)).toList();
        Set<String> references = absent.stream().map(ListedComponent::reference).collect(Collectors.toSet());
        Map<String, Map<String, Object>> added = new TreeMap<>();
        Map<String, Set<String>> edges = new TreeMap<>();
        absent.forEach(
            component -> {
                added.putIfAbsent(component.reference(), component.component());
                Stream.concat(
                    component.beneathModule().map(reference -> Map.entry(brings(document, component), reference)),
                    component.edges().requires().stream().filter(references::contains)
                        .map(required -> Map.entry(component.reference(), required))
                ).forEach(edge -> edges.computeIfAbsent(edge.getKey(), _ -> new TreeSet<>()).add(edge.getValue()));
            }
        );
        return append(document, added, edges);
    }

    private static String brings(ObjectNode document, ListedComponent component) {
        return component.carrier().stream()
            .flatMap(carrier -> components(document).filter(carrier::names)).findFirst()
            .map(ShippedSbom::reference).orElseGet(() -> root(document));
    }

    // Adds the components the document lacks and every edge, and returns how many components it added.
    private static int append(
        ObjectNode document, Map<String, Map<String, Object>> found, Map<String, Set<String>> edges
    ) {
        Set<String> existing = components(document).map(ShippedSbom::reference)
            .collect(Collectors.toUnmodifiableSet());
        Map<String, Map<String, Object>> added = new TreeMap<>(found);
        added.keySet().removeAll(existing);
        ArrayNode components = document.withArrayProperty(COMPONENTS);
        added.values().forEach(component -> components.add(JSON.valueToTree(component)));
        link(document.withArrayProperty(DEPENDENCIES), added.keySet(), edges);
        return added.size();
    }

    // The notices and the SBOM describe one product, so each component the notices name ships in the SBOM too.
    private static void covered(ObjectNode document, List<ListedComponent> listed) {
        List<String> missing = listed.stream().filter(
            each -> components(document).filter(each::named)
                .allMatch(component -> EXCLUDED.equals(component.path(SCOPE).asText()))
        ).map(ListedComponent::name).distinct().toList();
        if (!missing.isEmpty()) {
            throw new IllegalStateException(
                "The SBOM leaves out component(s) the third-party notices name: " + String.join(", ", missing)
            );
        }
    }

    private static Stream<JsonNode> components(ObjectNode document) {
        return document.path(COMPONENTS).valueStream();
    }

    private static String root(ObjectNode document) {
        return reference(document.path("metadata").path("component"));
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
        return shipped.stream().filter(artifact -> ModuleArtifacts.identity(artifact).equals(identity))
            .map(Coordinate::of).flatMap(coordinate -> components(document).filter(coordinate::names))
            .findFirst().map(ShippedSbom::reference).orElseGet(() -> root(document));
    }

    private static String reference(JsonNode component) {
        return component.path(CycloneDx.REFERENCE).asText();
    }

    /**
     * What the finished archive of a module that repackages ships.
     *
     * @param artifacts the dependencies it ships
     * @param carried   the components each of them carries into it, by the dependency's identity
     */
    public record Shipped(List<Artifact> artifacts, Map<String, List<EmbeddedComponents.Embedded>> carried) {

        /**
         * Copies both collections, so what ships cannot change after it was read.
         *
         * @param artifacts the dependencies
         * @param carried   what each of them carries
         */
        public Shipped {
            artifacts = List.copyOf(artifacts);
            carried = Collections.unmodifiableMap(new LinkedHashMap<>(carried));
        }
    }

    /**
     * A rewritten SBOM.
     *
     * @param json     its text
     * @param excluded how many components it marks excluded
     * @param embedded how many embedded components it adds
     * @param listed   how many components only the notices named it adds
     */
    public record Rewritten(String json, int excluded, int embedded, int listed) {
    }
}

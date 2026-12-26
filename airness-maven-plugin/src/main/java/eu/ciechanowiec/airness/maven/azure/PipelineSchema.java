package eu.ciechanowiec.airness.maven.azure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import eu.ciechanowiec.airness.governance.Located;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.yaml.snakeyaml.nodes.MappingNode;
import org.yaml.snakeyaml.nodes.Node;
import org.yaml.snakeyaml.nodes.NodeTuple;
import org.yaml.snakeyaml.nodes.SequenceNode;
import org.yaml.snakeyaml.nodes.Tag;

/**
 * Holds an Azure Pipelines definition to the schema Microsoft publishes for its editors.
 *
 * <p>The schema is a pinned copy the harness ships, so a verdict needs neither the network nor an Azure DevOps
 * organization. It describes a definition whose expressions are already expanded, and every scalar as a string, so a
 * general validator refuses definitions Azure DevOps accepts. This reader applies the keywords the schema uses to the
 * YAML nodes themselves: an expression passes for whatever stands in its place, and a finding names the line. The
 * catalogue of tasks is not part of the copy, because each organization installs its own, so the name and the inputs
 * of a task are not judged.
 *
 * <p>Where the schema offers a choice, such as the kinds of step, the finding is about the alternative the definition
 * most plainly meant: the one whose leading key it writes, and then the one it departs from least.
 */
public final class PipelineSchema {

    private static final String RESOURCE = "/eu/ciechanowiec/airness/azure/pipelines-schema.json";
    private static final List<String> PIPELINE = List.of("pipeline");
    private static final List<String> TEMPLATE = List.of(
        "stepsTemplate", "jobsTemplate", "stagesTemplate", "variablesTemplate", "extendsTemplate", "pipeline"
    );
    private static final Map<String, String> KINDS = Map.of(
        "object", "a mapping", "array", "a list", "string", "a value"
    );

    private final JsonNode definitions;

    private PipelineSchema(JsonNode definitions) {
        this.definitions = definitions;
    }

    /**
     * The schema the installed harness ships.
     *
     * @return the schema
     * @throws UncheckedIOException when it cannot be read
     */
    public static PipelineSchema shipped() {
        try (
            InputStream input = Objects.requireNonNull(
                PipelineSchema.class.getResourceAsStream(RESOURCE), "The plugin jar carries no " + RESOURCE
            )
        ) {
            return new PipelineSchema(new ObjectMapper().readTree(input).path("definitions"));
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not read " + RESOURCE, exception);
        }
    }

    /**
     * Where a pipeline departs from the schema.
     *
     * @param document the root node of the definition
     * @return one problem per departure, with its line
     */
    public List<Located<String>> pipeline(Node document) {
        return this.located(PIPELINE, document);
    }

    /**
     * Where a template departs from every kind of template the schema knows.
     *
     * @param document the root node of the template
     * @return one problem per departure, with its line
     */
    public List<Located<String>> template(Node document) {
        return this.located(TEMPLATE, document);
    }

    /**
     * What tells a stage, a job or a step that takes a condition from any other mapping.
     *
     * @return the leading key of each kind the schema gives a condition
     */
    public Set<String> conditional() {
        return this.definitions.findParents("firstProperty").stream()
            .filter(kind -> kind.path("properties").has("condition"))
            .map(kind -> kind.path("firstProperty").path(0).asText())
            .collect(Collectors.toUnmodifiableSet());
    }

    private List<Located<String>> located(Collection<String> kinds, Node document) {
        List<SchemaPart> parts = kinds.stream()
            .map(kind -> new SchemaPart(this.definitions, this.definitions.path(kind)))
            .toList();
        return choice(parts, document).stream()
            .map(fault -> new Located<>(fault.line(), fault.message()))
            .distinct()
            .toList();
    }

    // An expression can stand for anything, and Azure DevOps reads a key without a value as one that is not there.
    private static List<Fault> judge(SchemaPart part, Node node) {
        if (PipelineNodes.computed(node) || Tag.NULL.equals(node.getTag())) {
            return List.of();
        }
        List<SchemaPart> alternatives = part.alternatives();
        return alternatives.isEmpty() ? plain(part, node) : choice(alternatives, node);
    }

    private static List<Fault> plain(SchemaPart part, Node node) {
        String held = SchemaPart.kind(node);
        String expected = part.expected(node);
        if (!expected.equals(held)) {
            return List.of(Fault.of(node, "holds " + KINDS.get(held) + " where " + KINDS.get(expected) + " goes"));
        }
        return switch (node) {
            case MappingNode mapping -> mapping(part, mapping);
            case SequenceNode sequence -> PipelineNodes.items(sequence).stream()
                .flatMap(item -> judge(part.item(), item).stream())
                .toList();
            default -> scalar(part, node);
        };
    }

    private static List<Fault> mapping(SchemaPart part, MappingNode mapping) {
        List<NodeTuple> entries = PipelineNodes.entries(mapping);
        Stream<Fault> held = entries.stream().flatMap(entry -> entry(part, mapping, entry).stream());
        Stream<Fault> missing = part.required().stream()
            .filter(_ -> !PipelineNodes.open(mapping))
            .filter(key -> entries.stream().noneMatch(entry -> key.equals(PipelineNodes.key(entry))))
            .map(key -> Fault.of(mapping, "lacks the key " + key));
        return Stream.concat(held, missing).toList();
    }

    private static List<Fault> entry(SchemaPart part, MappingNode mapping, NodeTuple entry) {
        String key = PipelineNodes.key(entry);
        return part.property(key).map(property -> judge(property, entry.getValueNode())).orElseGet(
            () -> part.closed() ? List.of(
                new Fault(
                    mapping, PipelineNodes.line(entry.getKeyNode()),
                    "holds the unknown key " + key + "; the keys here are " + part.keys()
                )
            ) : List.of()
        );
    }

    private static List<Fault> scalar(SchemaPart part, Node node) {
        String value = PipelineNodes.text(node);
        List<String> listed = part.listed();
        if (!listed.isEmpty() && !listed.contains(value)) {
            return List.of(refused(node, listed));
        }
        Pattern pattern = part.pattern();
        return pattern.matcher(value).find() ? List.of()
            : List.of(Fault.of(node, "holds " + value + ", which does not match " + pattern));
    }

    private static List<Fault> choice(List<SchemaPart> alternatives, Node node) {
        List<Alternative> judged = alternatives.stream()
            .map(part -> new Alternative(!part.accepts(node), !part.led(node), node, judge(part, node)))
            .toList();
        boolean fits = judged.stream().anyMatch(alternative -> alternative.faults().isEmpty());
        return fits ? List.of() : unnamed(alternatives, node).map(List::of).orElseGet(
            () -> judged.stream().min(Alternative.NEAREST).map(Alternative::faults).orElse(List.of())
        );
    }

    // What to say when nothing in the definition shows which alternative it meant: the leading keys, or the values.
    private static Optional<Fault> unnamed(List<SchemaPart> alternatives, Node node) {
        List<SchemaPart> fitting = alternatives.stream().filter(part -> part.accepts(node)).toList();
        return node instanceof MappingNode ? unled(fitting, node)
            : Optional.of(fitting.stream().flatMap(SchemaPart::known).distinct().toList())
                .filter(known -> !known.isEmpty())
                .map(known -> refused(node, known));
    }

    private static Optional<Fault> unled(List<SchemaPart> fitting, Node node) {
        boolean silent = fitting.stream().allMatch(part -> part.leading().findAny().isPresent() && !part.led(node));
        return Optional.of(fitting.stream().flatMap(SchemaPart::leading).distinct().toList())
            .filter(leading -> silent && !leading.isEmpty())
            .map(
                leading -> Fault.of(node, "holds none of the keys that say what it is: " + String.join(", ", leading))
            );
    }

    private static Fault refused(Node node, Collection<String> known) {
        return Fault.of(node, "holds " + PipelineNodes.text(node) + ", which is none of " + String.join(", ", known));
    }

    /**
     * One departure from the schema.
     *
     * @param holder  the node that departs, or the mapping whose key does
     * @param line    the line to repair
     * @param message what is wrong there
     */
    private record Fault(Node holder, int line, String message) {

        static Fault of(Node node, String message) {
            return new Fault(node, PipelineNodes.line(node), message);
        }
    }

    /**
     * One alternative of a choice, and how far the definition is from it.
     *
     * @param foreign whether it is of another kind than the node, such as a list where a mapping stands
     * @param unled   whether the node lacks its leading key
     * @param node    the node judged
     * @param faults  every departure from it
     */
    private record Alternative(boolean foreign, boolean unled, Node node, List<Fault> faults) {

        private static final Comparator<Alternative> NEAREST = Comparator.comparing(Alternative::foreign)
            .thenComparing(Alternative::unled)
            .thenComparingLong(Alternative::own)
            .thenComparingInt(alternative -> alternative.faults().size());

        // The departures of the node itself weigh more than those of what it holds.
        private long own() {
            return this.faults.stream().filter(fault -> fault.holder().equals(this.node)).count();
        }
    }
}

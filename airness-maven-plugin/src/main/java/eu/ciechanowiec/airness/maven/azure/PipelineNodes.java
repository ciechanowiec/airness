package eu.ciechanowiec.airness.maven.azure;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;
import org.yaml.snakeyaml.nodes.MappingNode;
import org.yaml.snakeyaml.nodes.Node;
import org.yaml.snakeyaml.nodes.NodeTuple;
import org.yaml.snakeyaml.nodes.ScalarNode;
import org.yaml.snakeyaml.nodes.SequenceNode;

/**
 * Reads the YAML nodes of a definition as Azure DevOps reads them once its template expressions are expanded.
 *
 * <p>An expression can stand where a key does. {@code ${{ if }}}, {@code ${{ elseif }}}, {@code ${{ else }}},
 * {@code ${{ each }}} and {@code ${{ insert }}} put what is written under them into the mapping or the list around
 * them, so what each branch holds is read as if it stood there. Which branch a run takes is not known here, so every
 * branch is read. An expression that inserts a value, or computes a key, puts something unknown there.
 */
@UtilityClass
final class PipelineNodes {

    private static final String EXPRESSION = "${{";
    // Mappings whose keys and values belong to the project or to a task, so one called script there is no step.
    private static final Set<String> FOREIGN = Set.of("env", "inputs", "variables");
    private static final Pattern DIRECTIVE = Pattern.compile(
        "\\s*\\$\\{\\{\\s*(?:if|elseif|else|each|insert)\\b.*}}\\s*", Pattern.DOTALL
    );

    /**
     * Whether an expression decides the value of a node, which can then be of any kind.
     *
     * @param node the node
     * @return whether it is a scalar that holds an expression
     */
    static boolean computed(Node node) {
        return node instanceof ScalarNode scalar && scalar.getValue().contains(EXPRESSION);
    }

    /**
     * The entries of a mapping, those of every branch among them.
     *
     * @param mapping the mapping
     * @return the entries whose key is written out
     */
    static List<NodeTuple> entries(MappingNode mapping) {
        return mapping.getValue().stream().flatMap(PipelineNodes::entry).toList();
    }

    /**
     * The values of a mapping that can hold stages, jobs and steps, those of every branch among them.
     *
     * @param mapping the mapping
     * @return the value of each entry, without the mappings whose keys belong to the project or to a task
     */
    static Stream<Node> parts(MappingNode mapping) {
        return entries(mapping).stream().filter(entry -> !FOREIGN.contains(key(entry))).map(NodeTuple::getValueNode);
    }

    /**
     * Whether an expression puts keys into a mapping that nothing here names.
     *
     * @param mapping the mapping
     * @return whether a key can be there without being written
     */
    static boolean open(MappingNode mapping) {
        return mapping.getValue().stream().filter(entry -> computed(entry.getKeyNode())).anyMatch(
            entry -> !(directive(entry) && entry.getValueNode() instanceof MappingNode branch) || open(branch)
        );
    }

    /**
     * The items of a list, those of every branch among them.
     *
     * @param sequence the list
     * @return the items
     */
    static List<Node> items(SequenceNode sequence) {
        return sequence.getValue().stream().flatMap(PipelineNodes::item).toList();
    }

    /**
     * The key of an entry.
     *
     * @param entry the entry
     * @return the text of its key, empty when the key is no scalar
     */
    static String key(NodeTuple entry) {
        return text(entry.getKeyNode());
    }

    /**
     * The value a mapping gives a key.
     *
     * @param mapping the mapping
     * @param key     the key, in any letter case, as Azure DevOps reads the inputs of a task
     * @return the first value of the key
     */
    static Optional<Node> value(MappingNode mapping, String key) {
        return entries(mapping).stream().filter(entry -> key(entry).equalsIgnoreCase(key))
            .map(NodeTuple::getValueNode).findFirst();
    }

    /**
     * The text of a scalar.
     *
     * @param node the node
     * @return its text, empty when it is a mapping or a list
     */
    static String text(Node node) {
        return node instanceof ScalarNode scalar ? scalar.getValue() : "";
    }

    /**
     * The line a node starts at.
     *
     * @param node the node
     * @return the one-based line
     */
    static int line(Node node) {
        return node.getStartMark().getLine() + 1;
    }

    private static boolean directive(NodeTuple entry) {
        return DIRECTIVE.matcher(key(entry)).matches();
    }

    private static Stream<NodeTuple> entry(NodeTuple entry) {
        if (!computed(entry.getKeyNode())) {
            return Stream.of(entry);
        }
        return directive(entry) && entry.getValueNode() instanceof MappingNode branch
            ? entries(branch).stream()
            : Stream.empty();
    }

    // An item that is nothing but branches stands for what they hold: a list of items, or one item.
    private static Stream<Node> item(Node node) {
        boolean branches = node instanceof MappingNode mapping && !mapping.getValue().isEmpty()
            && mapping.getValue().stream().allMatch(PipelineNodes::directive);
        return branches && node instanceof MappingNode mapping
            ? mapping.getValue().stream().map(NodeTuple::getValueNode).flatMap(PipelineNodes::branch)
            : Stream.of(node);
    }

    private static Stream<Node> branch(Node branch) {
        return branch instanceof SequenceNode sequence ? items(sequence).stream()
            : Stream.of(branch).filter(MappingNode.class::isInstance).flatMap(PipelineNodes::item);
    }
}

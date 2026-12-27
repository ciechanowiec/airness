package eu.ciechanowiec.airness.governance;

import java.io.StringReader;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.nodes.MappingNode;
import org.yaml.snakeyaml.nodes.Node;
import org.yaml.snakeyaml.nodes.SequenceNode;

/**
 * Walks the nodes of a YAML text, for a rule that depends on what the text says rather than on how it is spelled.
 *
 * <p>The text is composed into nodes and never constructed into values, so a tag only one tool knows, such as the
 * {@code !reset} of a Compose file, is carried rather than refused.
 */
@UtilityClass
public final class YamlNodes {

    /**
     * Visits every node of every document once, in the order they are written. A node an alias repeats is visited at
     * its anchor alone.
     *
     * @param text    the YAML text, which may hold several documents
     * @param visitor receives each node
     * @throws org.yaml.snakeyaml.error.YAMLException when the text does not parse, after the documents before the
     *                                                error were visited
     */
    public static void visit(String text, Consumer<Node> visitor) {
        Set<Node> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Node document : new Yaml(options()).composeAll(new StringReader(text))) {
            visit(document, visited, visitor);
        }
    }

    private static void visit(Node node, Set<Node> visited, Consumer<Node> visitor) {
        if (visited.add(node)) {
            visitor.accept(node);
            children(node).forEach(child -> visit(child, visited, visitor));
        }
    }

    private static LoaderOptions options() {
        LoaderOptions options = new LoaderOptions();
        // Nothing is constructed and every node is walked once, so neither an alias count nor a length is a risk.
        options.setMaxAliasesForCollections(Integer.MAX_VALUE);
        options.setCodePointLimit(Integer.MAX_VALUE);
        return options;
    }

    private static List<Node> children(Node node) {
        return switch (node) {
            case MappingNode mapping -> mapping.getValue().stream()
                .flatMap(entry -> Stream.of(entry.getKeyNode(), entry.getValueNode()))
                .toList();
            case SequenceNode sequence -> sequence.getValue();
            default -> List.of();
        };
    }
}

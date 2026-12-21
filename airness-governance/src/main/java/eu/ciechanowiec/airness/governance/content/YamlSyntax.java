package eu.ciechanowiec.airness.governance.content;

import eu.ciechanowiec.airness.governance.Located;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.error.Mark;
import org.yaml.snakeyaml.error.MarkedYAMLException;
import org.yaml.snakeyaml.error.YAMLException;
import org.yaml.snakeyaml.nodes.MappingNode;
import org.yaml.snakeyaml.nodes.Node;
import org.yaml.snakeyaml.nodes.NodeTuple;
import org.yaml.snakeyaml.nodes.ScalarNode;
import org.yaml.snakeyaml.nodes.SequenceNode;

/**
 * Composes every document of one YAML text and names what makes it unreadable or ambiguous: a syntax error, an alias
 * no anchor before it defines, or a key a mapping holds twice.
 *
 * <p>The text is composed into nodes and never constructed into values, so a tag only one tool knows, such as the
 * {@code !reset} of a Compose file, is carried rather than refused. A key given twice is valid to many parsers, which
 * keep one of the two values without a word, so a setting written twice silently loses the other. Plain scalar keys
 * are compared as written: {@code on} and {@code "on"} are one key here. A mapping an alias repeats is read once, at
 * its anchor.
 */
@UtilityClass
final class YamlSyntax {

    private static final int FIRST_LINE = 1;
    private static final String UNPARSED = "does not parse";

    /**
     * What breaks the text, each at its line.
     *
     * @param text the content, which may hold several documents
     * @return the problems, empty when every document composes with no key repeated
     */
    static List<Located<String>> problems(String text) {
        List<Located<String>> problems = new ArrayList<>();
        Set<Node> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        try {
            for (Node document : new Yaml(options()).composeAll(new StringReader(text))) {
                duplicates(document, visited, problems);
            }
        } catch (MarkedYAMLException exception) {
            int line = Optional.ofNullable(exception.getProblemMark()).map(YamlSyntax::line).orElse(FIRST_LINE);
            problems.add(new Located<>(line, Optional.ofNullable(exception.getProblem()).orElse(UNPARSED)));
        } catch (YAMLException exception) {
            problems.add(new Located<>(FIRST_LINE, Optional.ofNullable(exception.getMessage()).orElse(UNPARSED)));
        }
        return problems;
    }

    private static LoaderOptions options() {
        LoaderOptions options = new LoaderOptions();
        // Nothing is constructed and every node is walked once, so neither an alias count nor a length is a risk.
        options.setMaxAliasesForCollections(Integer.MAX_VALUE);
        options.setCodePointLimit(Integer.MAX_VALUE);
        return options;
    }

    private static void duplicates(Node node, Set<Node> visited, List<Located<String>> problems) {
        if (visited.add(node)) {
            keys(node, problems);
            children(node).forEach(child -> duplicates(child, visited, problems));
        }
    }

    private static void keys(Node node, List<Located<String>> problems) {
        Map<String, Integer> keys = new HashMap<>();
        Stream.of(node)
            .filter(MappingNode.class::isInstance)
            .map(MappingNode.class::cast)
            .flatMap(mapping -> mapping.getValue().stream())
            .map(NodeTuple::getKeyNode)
            .filter(ScalarNode.class::isInstance)
            .map(ScalarNode.class::cast)
            .forEach(key -> repeated(keys, key, problems));
    }

    private static void repeated(Map<String, Integer> keys, ScalarNode key, List<Located<String>> problems) {
        int line = line(key.getStartMark());
        Optional.ofNullable(keys.putIfAbsent(key.getValue(), line)).ifPresent(
            first -> problems.add(
                new Located<>(line, "duplicate key \"" + key.getValue() + "\", first given at line " + first)
            )
        );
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

    private static int line(Mark mark) {
        return mark.getLine() + 1;
    }
}

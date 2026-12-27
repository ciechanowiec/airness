package eu.ciechanowiec.airness.governance.action;

import eu.ciechanowiec.airness.governance.Located;
import eu.ciechanowiec.airness.governance.Quotes;
import eu.ciechanowiec.airness.governance.YamlNodes;
import eu.ciechanowiec.airness.governance.YamlText;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;
import org.yaml.snakeyaml.error.YAMLException;
import org.yaml.snakeyaml.nodes.MappingNode;
import org.yaml.snakeyaml.nodes.Node;
import org.yaml.snakeyaml.nodes.NodeTuple;
import org.yaml.snakeyaml.nodes.ScalarNode;

/**
 * Reads what a GitHub Actions workflow names that a rule judges: the images of its service containers, job
 * containers, and Docker actions, the JDK distribution a setup step installs, and every action a step uses.
 *
 * <p>A line reader, since each is one key and the value beside it. A job container written as a
 * mapping names its image on an {@code image} line of its own, which the same pattern reads. A value
 * carrying a workflow expression stays as written, and the rule reports it as one it cannot judge.
 *
 * <p>The {@code uses} keys alone are read from the parsed document, because GitHub accepts more spellings of a key and
 * its value than a pattern covers, and an action this reader missed would run without any rule judging it.
 */
@UtilityClass
public final class WorkflowFile {

    private static final Pattern IMAGE = Pattern.compile("^[ \\t]*(?:-[ \\t]*)?image:[ \\t]*(?<value>[^\\s#].*)$");
    private static final Pattern CONTAINER = Pattern.compile("^[ \\t]*container:[ \\t]*(?<value>[^\\s#].*)$");
    private static final Pattern DOCKER_ACTION = Pattern.compile("uses:[ \\t]*['\"]?docker://(?<value>[^'\"]+)");
    private static final Pattern USES = Pattern.compile("^[ \\t]*(?:-[ \\t]*)?uses:[ \\t]*(?<value>[^\\s#].*)$");
    // A step written as a flow mapping, as in "- { uses: owner/repo@ref, with: ... }", ends its value at a comma.
    private static final Pattern FLOW_USES = Pattern.compile(
        "[{,][ \\t]*uses:[ \\t]*(?<value>\"[^\"]*\"|'[^']*'|[^\\s,}#]+)"
    );
    private static final Pattern DISTRIBUTION = Pattern.compile("^[ \\t]*distribution:[ \\t]*(?<value>[^\\s#].*)$");
    private static final String COMMENT = "#";
    // Every line break YAML knows, so a line counted here is the line the parser counts.
    private static final Pattern LINE_BREAK = Pattern.compile("\\r\\n|[\\n\\r\\x85\\u2028\\u2029]");
    private static final String USES_KEY = "uses";

    /**
     * The images a workflow pulls.
     *
     * @param yaml the workflow
     * @return the references with their lines, in file order
     */
    public static List<Located<String>> images(String yaml) {
        return values(yaml, DOCKER_ACTION, IMAGE, CONTAINER);
    }

    /**
     * The JDK distributions a workflow installs.
     *
     * @param yaml the workflow
     * @return the distribution names with their lines, in file order
     */
    public static List<Located<String>> distributions(String yaml) {
        return values(yaml, DISTRIBUTION);
    }

    /**
     * Every action, local action, Docker action and reusable workflow the steps or jobs of a workflow or a
     * composite action use. A text that does not parse is read line by line instead, so it hides nothing a pattern
     * finds.
     *
     * @param yaml the workflow or the action metadata
     * @return the values of the {@code uses} keys with the lines the values are on, in file order, quotation marks
     *         removed
     */
    static List<Located<String>> actions(String yaml) {
        List<Located<String>> actions = new ArrayList<>();
        try {
            YamlNodes.visit(yaml, node -> uses(node).forEach(actions::add));
            return List.copyOf(actions);
        } catch (YAMLException _) {
            return values(yaml, USES, FLOW_USES);
        }
    }

    /**
     * The lines of a workflow, counted as a parser counts them.
     *
     * @param yaml the workflow
     * @return the lines without their breaks
     */
    static List<String> lines(CharSequence yaml) {
        return List.of(LINE_BREAK.split(yaml, -1));
    }

    private static Stream<Located<String>> uses(Node node) {
        return Stream.of(node)
            .filter(MappingNode.class::isInstance)
            .map(MappingNode.class::cast)
            .flatMap(mapping -> mapping.getValue().stream())
            .filter(entry -> entry.getKeyNode() instanceof ScalarNode key && USES_KEY.equals(key.getValue()))
            .map(NodeTuple::getValueNode)
            .filter(ScalarNode.class::isInstance)
            .map(ScalarNode.class::cast)
            .filter(value -> !value.getValue().isBlank())
            .map(value -> new Located<>(value.getStartMark().getLine() + 1, value.getValue().strip()));
    }

    private static List<Located<String>> values(String yaml, Pattern... patterns) {
        List<String> lines = lines(yaml);
        return IntStream.range(0, lines.size())
            .boxed()
            .filter(index -> !lines.get(index).strip().startsWith(COMMENT))
            .flatMap(
                index -> valueIn(lines.get(index), patterns).stream().map(value -> new Located<>(index + 1, value))
            ).toList();
    }

    private static Optional<String> valueIn(String line, Pattern... patterns) {
        return Stream.of(patterns)
            .map(pattern -> pattern.matcher(line))
            .filter(Matcher::find)
            .findFirst()
            .map(matched -> Quotes.stripped(YamlText.beforeComment(matched.group("value"))));
    }
}

package eu.ciechanowiec.airness.governance.markdown;

import java.io.StringReader;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.error.YAMLException;
import org.yaml.snakeyaml.nodes.MappingNode;
import org.yaml.snakeyaml.nodes.Node;
import org.yaml.snakeyaml.nodes.NodeTuple;
import org.yaml.snakeyaml.nodes.ScalarNode;

/**
 * The file beside a skill manifest that tells Codex whether it may start the skill on its own.
 *
 * <p>Claude Code and GitHub Copilot read {@code disable-model-invocation} in the manifest itself. Codex ignores that
 * key and reads {@code policy.allow_implicit_invocation} here, which is {@code true} unless the file says otherwise.
 */
@UtilityClass
final class CodexSkillPolicy {

    /**
     * Where the file stands, relative to the directory of the skill.
     */
    static final String FILE = "agents/openai.yaml";
    private static final String POLICY = "policy";
    private static final String IMPLICIT = "allow_implicit_invocation";
    // The spellings Codex reads as false. It takes "no", "off" and a quoted "false" for text and then ignores the
    // file, while the values this YAML library constructs would make "no" and "off" false too.
    private static final Set<String> FALSE = Set.of("false", "False", "FALSE");

    /**
     * Whether Codex starts the skill only when it is named.
     *
     * @param yaml the content of the file
     * @return whether the file forbids an implicit start, {@code false} for a file that does not parse, which the
     *         check of data files reports
     */
    static boolean manualOnly(String yaml) {
        try {
            return Optional.ofNullable(new Yaml(new LoaderOptions()).compose(new StringReader(yaml)))
                .flatMap(content -> value(content, POLICY))
                .flatMap(policy -> value(policy, IMPLICIT))
                .filter(ScalarNode.class::isInstance)
                .map(ScalarNode.class::cast)
                .filter(ScalarNode::isPlain)
                .map(ScalarNode::getValue)
                .filter(FALSE::contains)
                .isPresent();
        } catch (YAMLException _) {
            return false;
        }
    }

    private static Optional<Node> value(Node node, String key) {
        return Stream.of(node)
            .filter(MappingNode.class::isInstance)
            .map(MappingNode.class::cast)
            .flatMap(mapping -> mapping.getValue().stream())
            .filter(entry -> entry.getKeyNode() instanceof ScalarNode name && key.equals(name.getValue()))
            .map(NodeTuple::getValueNode)
            .findFirst();
    }
}

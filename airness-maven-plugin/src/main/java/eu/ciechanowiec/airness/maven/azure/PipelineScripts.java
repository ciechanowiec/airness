package eu.ciechanowiec.airness.maven.azure;

import eu.ciechanowiec.airness.governance.Repository;
import eu.ciechanowiec.airness.governance.action.AzureDefinitions;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.yaml.snakeyaml.nodes.MappingNode;
import org.yaml.snakeyaml.nodes.Node;
import org.yaml.snakeyaml.nodes.NodeTuple;
import org.yaml.snakeyaml.nodes.ScalarNode;
import org.yaml.snakeyaml.nodes.SequenceNode;

/**
 * Finds the shell scripts the steps of an Azure Pipelines definition carry.
 *
 * <p>A {@code bash} step is Bash wherever it runs, and so is the script written into a task that is told to run it
 * with Bash. A {@code script} step runs in Bash on Linux and macOS and in the command prompt on Windows, so it is
 * read as a shell script unless its pool is a Windows one. Where the definition does not say, as in a template, it is
 * read as one unless some definition of the repository names a Windows pool. A step in PowerShell is none.
 *
 * @param windows whether a definition of the repository names a Windows pool
 */
public record PipelineScripts(boolean windows) {

    private static final String WINDOWS = "windows";
    private static final String SCRIPT = "script";
    private static final String BASH = "bash";
    private static final String INLINE = "inline";
    private static final Map<String, Task> TASKS = Map.of(
        BASH, new Task("targetType", INLINE, SCRIPT),
        "azurecli", new Task("scriptType", BASH, "inlineScript"),
        "awsshellscript", new Task("scriptType", INLINE, "inlineScript")
    );

    /**
     * A finder for the definitions of one repository, which together say whether a script may run on Windows.
     *
     * @param definitions the definitions
     * @return the finder
     */
    public static PipelineScripts over(AzureDefinitions definitions) {
        return new PipelineScripts(
            definitions.files().stream().map(file -> Repository.readText(file).orElse(""))
                .anyMatch(PipelineScripts::namesWindows)
        );
    }

    /**
     * Whether the text of a definition names a Windows pool.
     *
     * @param text the definition
     * @return whether a hosted Windows image or the demand for a Windows agent stands in it
     */
    static boolean namesWindows(String text) {
        String lower = text.toLowerCase(Locale.ROOT);
        return lower.contains("windows-") || lower.contains("windows_nt");
    }

    /**
     * The shell scripts of a definition.
     *
     * @param document the root node of the definition
     * @return the scripts, in file order
     */
    public List<InlineScript> of(Node document) {
        return this.visit(document, !this.windows).toList();
    }

    private Stream<InlineScript> visit(Node node, boolean shell) {
        return switch (node) {
            case MappingNode mapping -> {
                boolean inside = PipelineNodes.value(mapping, "pool").flatMap(PipelineScripts::shell).orElse(shell);
                yield PipelineNodes.parts(mapping).flatMap(part -> this.visit(part, inside));
            }
            case SequenceNode sequence -> PipelineNodes.items(sequence).stream()
                .flatMap(item -> Stream.concat(step(item, shell).stream(), this.visit(item, shell)));
            default -> Stream.empty();
        };
    }

    // Whether a script step of the pool runs in a shell, or nothing where a variable or an expression decides.
    private static Optional<Boolean> shell(Node pool) {
        String named = pool instanceof MappingNode mapping
            ? PipelineNodes.entries(mapping).stream().map(NodeTuple::getValueNode).map(PipelineScripts::written)
                .collect(Collectors.joining(" "))
            : PipelineNodes.text(pool);
        return Optional.of(named).filter(Predicate.not(text -> text.contains("$")))
            .map(text -> !text.toLowerCase(Locale.ROOT).contains(WINDOWS));
    }

    private static String written(Node node) {
        return node instanceof SequenceNode sequence
            ? String.join(" ", PipelineNodes.items(sequence).stream().map(PipelineNodes::text).toList())
            : PipelineNodes.text(node);
    }

    private static Optional<InlineScript> step(Node item, boolean shell) {
        return item instanceof MappingNode mapping
            ? PipelineNodes.value(mapping, BASH)
                .or(() -> PipelineNodes.value(mapping, SCRIPT).filter(_ -> shell))
                .or(() -> task(mapping))
                .flatMap(PipelineScripts::script)
            : Optional.empty();
    }

    private static Optional<Node> task(MappingNode step) {
        String name = PipelineNodes.value(step, "task").map(PipelineNodes::text).orElse("");
        String bare = name.substring(0, Math.max(name.indexOf('@'), 0)).toLowerCase(Locale.ROOT);
        return Optional.ofNullable(TASKS.get(bare)).flatMap(
            task -> PipelineNodes.value(step, "inputs").filter(MappingNode.class::isInstance)
                .map(MappingNode.class::cast)
                .flatMap(task::script)
        );
    }

    private static Optional<InlineScript> script(Node node) {
        return Optional.of(node).filter(ScalarNode.class::isInstance).map(ScalarNode.class::cast)
            .filter(scalar -> !scalar.getValue().isBlank())
            .map(InlineScript::of);
    }

    /**
     * A task that can carry a script for Bash among its inputs.
     *
     * @param mode   the input that says what kind of script it runs
     * @param shell  the value of that input that makes it a script for Bash written into the definition
     * @param script the input that holds the script
     */
    private record Task(String mode, String shell, String script) {

        Optional<Node> script(MappingNode inputs) {
            boolean inline = PipelineNodes.value(inputs, this.mode).map(PipelineNodes::text)
                .filter(this.shell::equalsIgnoreCase).isPresent();
            return PipelineNodes.value(inputs, this.script).filter(_ -> inline);
        }
    }
}

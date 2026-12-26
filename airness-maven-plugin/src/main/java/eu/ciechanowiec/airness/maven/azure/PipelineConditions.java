package eu.ciechanowiec.airness.maven.azure;

import eu.ciechanowiec.airness.governance.Located;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.yaml.snakeyaml.nodes.MappingNode;
import org.yaml.snakeyaml.nodes.Node;
import org.yaml.snakeyaml.nodes.NodeTuple;
import org.yaml.snakeyaml.nodes.ScalarNode;
import org.yaml.snakeyaml.nodes.SequenceNode;

/**
 * Finds the conditions of an Azure Pipelines definition that say nothing about the status of the run.
 *
 * <p>A stage, a job or a step without a condition runs under {@code succeeded()}. A condition of its own replaces that
 * default instead of adding to it, so one that only compares variables also holds after an earlier failure and after
 * the run was canceled, and an agent then works to the end of a run nobody waits for. GitHub Actions adds the default
 * by itself, Azure Pipelines doesn't.
 *
 * <p>A condition names a status through a status function, through {@code Agent.JobStatus}, or through the result of a
 * dependency. Which of them it names is the project's choice, so {@code always()} passes. So does a condition that is
 * {@code false}, which never runs, and one that takes a part of itself from a template expression, which can put a
 * status there.
 *
 * @param kinds the keys that tell a stage, a job or a step from a mapping of the project's own
 */
public record PipelineConditions(Set<String> kinds) {

    // A template expression, an index written as text, and a text, which can hold template expressions of its own.
    private static final Pattern LEXEME = Pattern.compile(
        "\\$\\{\\{.*?}}|\\[\\s*'(?<index>(?:\\$\\{\\{.*?}}|[^'])*+)'\\s*]|'(?:\\$\\{\\{.*?}}|''|[^'])*+'",
        Pattern.DOTALL
    );
    private static final String EXPANDED = "${{}}";
    private static final Pattern STATUS = Pattern.compile(
        "(?<![\\w.-])(?:(?:succeeded|succeededOrFailed|failed|always|canceled)\\s*\\("
            + "|variables\\.Agent\\.JobStatus(?![\\w.-])"
            + "|(?:dependencies|stageDependencies)(?:\\.(?!outputs\\.)[\\w*-]+)+\\.result(?![\\w.-]))",
        Pattern.CASE_INSENSITIVE
    );
    private static final Pattern SPACE = Pattern.compile("\\s+");

    /**
     * Makes a defensive copy of the keys.
     *
     * @param kinds the keys that tell a stage, a job or a step from a mapping of the project's own
     */
    public PipelineConditions {
        kinds = Set.copyOf(kinds);
    }

    /**
     * The conditions of a definition that name no status.
     *
     * @param document the root node of the definition
     * @return one problem per condition, with its line
     */
    public List<Located<String>> of(Node document) {
        return this.visit(document).filter(Predicate.not(PipelineConditions::passes))
            .map(condition -> new Located<>(PipelineNodes.line(condition), message(condition)))
            .distinct().toList();
    }

    private Stream<ScalarNode> visit(Node node) {
        return switch (node) {
            case MappingNode mapping -> PipelineNodes.parts(mapping).flatMap(this::visit);
            case SequenceNode sequence -> PipelineNodes.items(sequence).stream()
                .flatMap(item -> Stream.concat(this.conditions(item), this.visit(item)));
            default -> Stream.empty();
        };
    }

    // Each branch of an expression can write a condition of its own.
    private Stream<ScalarNode> conditions(Node item) {
        return Stream.of(item).filter(MappingNode.class::isInstance).map(MappingNode.class::cast)
            .filter(this::runs)
            .flatMap(mapping -> PipelineNodes.entries(mapping).stream())
            .filter(entry -> "condition".equals(PipelineNodes.key(entry)))
            .map(NodeTuple::getValueNode)
            .filter(ScalarNode.class::isInstance).map(ScalarNode.class::cast);
    }

    // An item an expression puts keys into can be a stage, a job or a step without saying so.
    private boolean runs(MappingNode item) {
        return PipelineNodes.open(item)
            || PipelineNodes.entries(item).stream().map(PipelineNodes::key).anyMatch(this.kinds::contains);
    }

    // Azure DevOps reads a key without a value as one that is not there, so the default condition holds.
    private static boolean passes(ScalarNode condition) {
        String written = LEXEME.matcher(condition.getValue()).replaceAll(PipelineConditions::plain).strip();
        return written.isEmpty() || "false".equalsIgnoreCase(written) || written.contains(EXPANDED)
            || STATUS.matcher(written).find();
    }

    // An index reads a member as a dot does, and what a text says is compared and never evaluated.
    private static String plain(MatchResult lexeme) {
        return Optional.ofNullable(lexeme.group("index"))
            .map(index -> '.' + index.replaceAll("(?s)\\$\\{\\{.*?}}|[^\\w.-]", "_"))
            .orElseGet(() -> lexeme.group().startsWith("'") ? "''" : "\\${{}}");
    }

    private static String message(ScalarNode condition) {
        return ("the condition %s names no status, so it also holds after a failure and after the run is canceled; "
            + "write and(succeeded(), ...) around it, or name the status it is meant for, such as always()")
            .formatted(SPACE.matcher(condition.getValue().strip()).replaceAll(" "));
    }
}

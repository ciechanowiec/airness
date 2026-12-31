package eu.ciechanowiec.airness.maven.jq;

import eu.ciechanowiec.airness.governance.BlocklistFiles;
import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.Repository;
import eu.ciechanowiec.airness.governance.YamlNodes;
import eu.ciechanowiec.airness.governance.action.AzureDefinitions;
import eu.ciechanowiec.airness.governance.jq.InlineJq;
import eu.ciechanowiec.airness.governance.scanner.ScannerInventory;
import eu.ciechanowiec.airness.maven.azure.InlineScript;
import eu.ciechanowiec.airness.maven.azure.PipelineScripts;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntUnaryOperator;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.yaml.snakeyaml.error.YAMLException;
import org.yaml.snakeyaml.nodes.MappingNode;
import org.yaml.snakeyaml.nodes.Node;
import org.yaml.snakeyaml.nodes.NodeTuple;
import org.yaml.snakeyaml.nodes.ScalarNode;

/**
 * The jq programs the shell scripts of a repository carry although they belong in a module: those of its script files,
 * of the steps of its GitHub Actions workflows and composite actions, and of its Azure Pipelines definitions.
 *
 * <p>A definition that is no YAML carries no script here, and {@code data-files} reports it.
 */
final class InlinePrograms {

    private static final String HEADLINE
        = "jq programs a shell script carries (move each into a function of a .jq file,"
            + " where the build tests it, and call it with jq -L <directory> 'include \"<file>\"; <function>')";
    // A POSIX shell anywhere in the command that runs a step.
    private static final Pattern POSIX = Pattern.compile("(?:^|[\\s/])(?:ba|da|k)?sh(?:\\s|$)");

    private final Path root;
    private final List<Script> scripts;

    /**
     * Finds every shell script of the working tree.
     *
     * @param root the working tree root
     */
    InlinePrograms(Path root) {
        this.root = root;
        AzureDefinitions definitions = AzureDefinitions.read(root);
        PipelineScripts pipelines = PipelineScripts.over(definitions);
        ScannerInventory inventory = new ScannerInventory(root);
        this.scripts = Stream.of(
            inventory.scripts().stream().map(file -> new Script(file, text(file), IntUnaryOperator.identity())),
            BlocklistFiles.workflows(root, inventory.files()).stream().flatMap(
                file -> nodes(file).stream().flatMap(InlinePrograms::step).map(
                    script -> new Script(file, script.masked(), script::at)
                )
            ),
            definitions.files().stream().flatMap(
                file -> nodes(file).stream().limit(1).flatMap(document -> pipelines.of(document).stream())
                    .map(script -> new Script(file, script.masked(), script::at))
            )
        ).flatMap(found -> found).toList();
    }

    /**
     * How many shell scripts were read.
     *
     * @return the number of scripts, each step that carries one counted
     */
    int scanned() {
        return this.scripts.size();
    }

    /**
     * Every program that belongs in a module.
     *
     * @return the verdict
     */
    Findings findings() {
        return new Findings(HEADLINE, this.scripts.stream().flatMap(this::problems).toList());
    }

    private Stream<String> problems(Script script) {
        return InlineJq.problems(script.text()).stream().map(
            problem -> "%s:%d: %s".formatted(
                this.root.relativize(script.file()), script.line().applyAsInt(problem.line()), problem.value()
            )
        );
    }

    // Every node of a definition, the document itself first.
    private static List<Node> nodes(Path file) {
        List<Node> nodes = new ArrayList<>();
        try {
            YamlNodes.visit(text(file), nodes::add);
        } catch (YAMLException _) {
            return List.of();
        }
        return List.copyOf(nodes);
    }

    // The script of a step. A step that names a shell other than a POSIX one carries none.
    private static Stream<InlineScript> step(Node node) {
        return Stream.of(node).filter(MappingNode.class::isInstance).map(MappingNode.class::cast)
            .filter(step -> values(step, "shell").allMatch(shell -> POSIX.matcher(shell.getValue()).find()))
            .flatMap(step -> values(step, "run"))
            .map(InlineScript::of);
    }

    private static Stream<ScalarNode> values(MappingNode mapping, String key) {
        return mapping.getValue().stream()
            .filter(entry -> entry.getKeyNode() instanceof ScalarNode name && key.equals(name.getValue()))
            .map(NodeTuple::getValueNode)
            .filter(ScalarNode.class::isInstance)
            .map(ScalarNode.class::cast);
    }

    private static String text(Path file) {
        return Repository.readText(file).orElse("");
    }

    /**
     * A shell script and the file that holds it.
     *
     * @param file the file
     * @param text the script
     * @param line the line of the file a line of the script stands on
     */
    private record Script(Path file, String text, IntUnaryOperator line) {
    }
}

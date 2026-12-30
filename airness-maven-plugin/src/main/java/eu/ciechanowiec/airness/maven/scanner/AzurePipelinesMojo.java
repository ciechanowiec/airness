package eu.ciechanowiec.airness.maven.scanner;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.Located;
import eu.ciechanowiec.airness.governance.Repository;
import eu.ciechanowiec.airness.governance.action.AzureDefinitions;
import eu.ciechanowiec.airness.maven.AbstractRepositoryMojo;
import eu.ciechanowiec.airness.maven.ContainerTools;
import eu.ciechanowiec.airness.maven.azure.InlineScript;
import eu.ciechanowiec.airness.maven.azure.PipelineConditions;
import eu.ciechanowiec.airness.maven.azure.PipelineSchema;
import eu.ciechanowiec.airness.maven.azure.PipelineScripts;
import java.io.IOException;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Stream;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.jspecify.annotations.Nullable;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.error.YAMLException;
import org.yaml.snakeyaml.nodes.Node;

/**
 * Every Azure Pipelines definition is one Azure DevOps can read, its conditions name the status of the run they hold
 * under, and the shell scripts its steps carry pass ShellCheck, as a GitHub Actions workflow and its scripts pass
 * actionlint.
 *
 * <p>The definitions are held to the schema Microsoft publishes, in this build and without the network. The scripts
 * are written out, one file each, and read by the pinned ShellCheck image under the rules actionlint applies to the
 * scripts of a workflow.
 */
@Mojo(name = "azure-pipelines", defaultPhase = LifecyclePhase.PREPARE_PACKAGE, threadSafe = true)
public final class AzurePipelinesMojo extends AbstractRepositoryMojo {

    private static final String READABLE = "Azure Pipelines definitions Azure DevOps cannot read (repair each line)";
    private static final String CONDITIONS = "Azure Pipelines conditions that name no status of the run (repair each)";
    private static final String SCRIPTS = "Shell scripts in Azure Pipelines definitions that break ShellCheck rules";
    private static final String TOOL = "azure-pipelines";

    @Parameter(property = "shellcheck.image", required = true)
    private @Nullable String image;

    @Override
    protected List<Findings> findings() {
        Path root = this.repositoryRoot();
        AzureDefinitions definitions = AzureDefinitions.read(root);
        Definitions read = Definitions.of(root, definitions);
        List<Map.Entry<String, InlineScript>> scripts = read.scripts();
        String pinned = Objects.requireNonNull(this.image, "Maven did not inject shellcheck.image");
        this.getLog().info(
            "Azure Pipelines: %d pipeline(s), %d template(s) and %d shell script(s); %s".formatted(
                definitions.pipelines().size(), definitions.templates().size(), scripts.size(), pinned
            )
        );
        Findings readable = new Findings(
            READABLE, Stream.concat(definitions.missing().stream(), read.schemaProblems().stream()).toList()
        );
        return List.of(
            readable, new Findings(CONDITIONS, read.conditionProblems()),
            new Findings(SCRIPTS, scripts.isEmpty() ? List.of() : this.check(scripts, pinned))
        );
    }

    private List<String> check(List<Map.Entry<String, InlineScript>> scripts, String pinned) {
        try {
            ScannerTree tree = ScannerTree.empty(ScannerTree.cache(), TOOL);
            ContainerTools.ran(this.session().getRepositorySession().getData(), pinned);
            return tree.conclude(this.getLog()::info, () -> List.of(new Findings(SCRIPTS, scan(tree, scripts, pinned))))
                .getFirst().offences();
        } catch (IOException exception) {
            throw new UncheckedIOException("ShellCheck did not complete over the Azure Pipelines scripts", exception);
        }
    }

    private static List<String> scan(
        ScannerTree tree, List<Map.Entry<String, InlineScript>> scripts, String pinned
    ) throws IOException {
        List<String> arguments = new ArrayList<>(ShellcheckScan.inlineOptions());
        for (int index = 0; index < scripts.size(); index++) {
            Files.writeString(tree.input().resolve(String.valueOf(index)), scripts.get(index).getValue().masked());
            arguments.add(String.valueOf(index));
        }
        ScannerProcess process = new ScannerProcess(pinned, tree);
        int exit = AbstractDockerCheckMojo.executeScanner(process, "shellcheck", arguments);
        Path report = tree.directory().resolve("report.json");
        List<ShellcheckScan.Comment> comments = ShellcheckScan.comments(report);
        ScannerJson.exit(exit, !comments.isEmpty(), report);
        return comments.stream().map(comment -> named(comment, scripts.get(Integer.parseInt(comment.file()))))
            .distinct().toList();
    }

    private static String named(ShellcheckScan.Comment comment, Map.Entry<String, InlineScript> script) {
        return "%s:%d SC%d: %s".formatted(
            script.getKey(), script.getValue().at(comment.line()), comment.code(), comment.message()
        );
    }

    /**
     * What the definitions of one repository hold.
     *
     * @param schemaProblems    where each departs from the schema, or is no YAML
     * @param conditionProblems where a condition of each names no status
     * @param scripts           the shell scripts of each, under its path
     */
    private record Definitions(
        List<String> schemaProblems, List<String> conditionProblems, List<Map.Entry<String, InlineScript>> scripts
    ) {

        static Definitions of(Path root, AzureDefinitions definitions) {
            boolean windows = definitions.files().stream().map(Repository::read)
                .anyMatch(PipelineScripts::namesWindows);
            PipelineSchema schema = PipelineSchema.shipped();
            Reader reader = new Reader(
                root, schema, new PipelineConditions(schema.conditional()), new PipelineScripts(windows)
            );
            List<Definitions> each = Stream.concat(
                definitions.pipelines().stream().map(file -> reader.read(file, reader.schema()::pipeline)),
                definitions.templates().stream().map(file -> reader.read(file, reader.schema()::template))
            ).toList();
            return new Definitions(
                each.stream().flatMap(definition -> definition.schemaProblems().stream()).toList(),
                each.stream().flatMap(definition -> definition.conditionProblems().stream()).toList(),
                each.stream().flatMap(definition -> definition.scripts().stream()).toList()
            );
        }
    }

    /**
     * Reads one definition after another under the same rules.
     *
     * @param root       the repository root
     * @param schema     the schema each is held to
     * @param conditions finds the conditions of each that name no status
     * @param scripts    finds the shell scripts of each
     */
    private record Reader(
        Path root, PipelineSchema schema, PipelineConditions conditions, PipelineScripts scripts
    ) {

        Definitions read(Path file, Function<Node, List<Located<String>>> rules) {
            String name = this.root.relativize(file).toString().replace('\\', '/');
            try {
                Optional<Node> document = Optional.ofNullable(
                    new Yaml(new SafeConstructor(new LoaderOptions())).compose(new StringReader(Repository.read(file)))
                );
                List<Located<String>> problems = document.map(rules).orElse(List.of(new Located<>(1, "holds nothing")));
                return new Definitions(
                    placed(name, problems),
                    placed(name, document.map(this.conditions::of).orElse(List.of())),
                    document.stream().flatMap(node -> this.scripts.of(node).stream())
                        .map(script -> Map.entry(name, script)).toList()
                );
            } catch (YAMLException exception) {
                return new Definitions(List.of(name + ": is no YAML: " + exception.getMessage()), List.of(), List.of());
            }
        }

        private static List<String> placed(String name, List<Located<String>> problems) {
            return problems.stream().map(problem -> name + ':' + problem.line() + ": " + problem.value()).toList();
        }
    }
}

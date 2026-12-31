package eu.ciechanowiec.airness.maven.node;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.maven.AbstractGovernanceMojo;
import eu.ciechanowiec.airness.maven.ContainerTools;
import eu.ciechanowiec.airness.maven.HarnessVersions;
import eu.ciechanowiec.airness.maven.RepositoryProjects;
import eu.ciechanowiec.airness.maven.image.DockerImages;
import eu.ciechanowiec.airness.maven.node.project.NodeProjects;
import eu.ciechanowiec.airness.maven.node.project.NodeProjects.NodeProject;
import eu.ciechanowiec.airness.maven.npm.NodeTools;
import eu.ciechanowiec.airness.maven.npm.NpmEvidence;
import eu.ciechanowiec.airness.maven.report.ReportBrowser;
import eu.ciechanowiec.airness.maven.report.ReportProjects;
import eu.ciechanowiec.airness.maven.scanner.NucleiTemplates;
import eu.ciechanowiec.airness.maven.scanner.ScannerTools;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.maven.model.Plugin;
import org.apache.maven.model.Resource;
import org.apache.maven.plugin.MojoExecution;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.plugins.annotations.ResolutionScope;
import org.apache.maven.project.MavenProject;
import org.jspecify.annotations.Nullable;

/**
 * Runs one JS/TS gate in every declared node project and turns the result file it writes into findings.
 *
 * <p>Every node gate, whichever npm package ships it, runs through this goal with one execution per gate. The
 * command runs inside each node project as {@code pnpm exec <command> --result <file>} on the harness's Node
 * and pnpm, and the result file, under {@code target/airness/node/<project>/<gate>.json}, is the only
 * contract between Maven and the gate. The rule logic stays in the gate.
 *
 * <p>A build that skips the checks runs no gate, apart from {@code npm-inventory} in a module that builds its frontend
 * with {@code airness:node-run}: it writes which npm packages the product ships, which the notices and the SBOM name.
 *
 * <p>The {@code e2e} gate of a module that serves HTML itself is also handed what sweeping that interface takes,
 * prepared by {@link WebSweepLaunch}: the artifact this invocation packaged, the build's Java runtime and the
 * inventory of routes the sweep must cover. Such an interface left unassessed fails the gate.
 */
@Mojo(
    name = "node-gate", defaultPhase = LifecyclePhase.VERIFY, requiresDependencyResolution = ResolutionScope.TEST,
    threadSafe = true
)
public final class NodeGateMojo extends AbstractGovernanceMojo {

    /**
     * The environment variable a node gate reads the versions from.
     */
    private static final String VARIABLE = "AIRNESS_HARNESS_VERSIONS";

    /**
     * The environment variable a node gate reads the module's own version from. A harness package's own
     * module, such as airness-node, which inherits {@code airness-parent-node}, releases the package at
     * that version, and no parent in its chain names it.
     */
    private static final String MODULE_VARIABLE = "AIRNESS_MODULE_VERSION";

    /**
     * The environment variable a node gate reads the module's own identity from, as {@code groupId:artifactId}.
     * Only the module that builds a harness package may name its node project after it and link it to itself.
     * the mapping lives in airness-node's {@code harness-packages.ts}.
     */
    private static final String IDENTITY_VARIABLE = "AIRNESS_MODULE";

    private static final String BROWSER_GATE = "e2e";
    private static final String IMAGE_GATE = "image";
    private static final String INVENTORY_GATE = "npm-inventory";
    // The image gate lists the packages of every image it builds with the scanner image the installed harness pins,
    // which a project cannot replace.
    private static final String TRIVY_VARIABLE = "AIRNESS_TRIVY_IMAGE";
    // It lists them with the command that lists the packages of every image the build names.
    private static final String PACKAGES_VARIABLE = "AIRNESS_IMAGE_PACKAGES_SCRIPT";
    // It reads the files of the image with the script the installed harness carries, for what that scanner leaves out.
    private static final String CONTENTS_VARIABLE = "AIRNESS_IMAGE_CONTENTS_SCRIPT";
    // It scans every application it boots with the engine and the commit of the templates the installed harness pins.
    private static final String NUCLEI_VARIABLE = "AIRNESS_NUCLEI_IMAGE";
    private static final String TEMPLATES_VARIABLE = "AIRNESS_NUCLEI_TEMPLATES";
    private static final String ASSESSED = ": an assessed web interface";

    /**
     * The gate id, which the result file must repeat. Only an execution an Airness parent binds names it: no
     * property sets it, so no command line can point the goal at another gate or another command. It is not
     * required of Maven, so a command-line run reaches the refusal that names the repair.
     */
    @Parameter
    private @Nullable String gate;

    /**
     * The command that runs the gate inside a node project through {@code pnpm exec}, before
     * {@code --result <file>}, named by the same bound execution.
     */
    @Parameter
    private @Nullable String command;

    /**
     * The module's node project directories, comma-separated and relative to the module.
     */
    @Parameter(property = NodeProjects.PROPERTY)
    private @Nullable String declared;

    /**
     * The execution being run, which tells a command-line run from a bound one.
     */
    @Parameter(defaultValue = "${mojoExecution}", readonly = true, required = true)
    private @Nullable MojoExecution execution;

    @Override
    protected boolean applies() {
        return !RepositoryProjects.harnessParent(this.project()) && !this.projects().none();
    }

    @Override
    protected boolean records() {
        return records(this.gate, this.project().getBuildPlugins());
    }

    /**
     * Whether a gate writes what the module ships. The notices and the SBOM name the npm packages the inventory lists,
     * so a module whose packages every build installs writes it in every build.
     *
     * @param gate    the gate id
     * @param plugins the module's build plugins
     * @return whether the gate is the inventory of a module that builds its frontend with {@code node-run}
     */
    static boolean records(@Nullable String gate, Collection<Plugin> plugins) {
        return INVENTORY_GATE.equals(gate) && NodeProjects.buildsWithNodeRun(plugins);
    }

    @Override
    protected List<Findings> findings() {
        Optional<NodeGate> named = this.fromCommandLine() ? Optional.empty() : this.boundGate();
        if (named.isEmpty()) {
            return List.of(
                new Findings(
                    "Node gate from the command line: an execution an Airness parent binds",
                    List.of(
                        "airness:node-gate runs only in the node-gate executions the Airness parents bind, and "
                            + this.executionId() + " is none of them; run mvn verify, or one bound execution by its"
                            + " id, such as airness:node-gate@node-gate-types (the Extended gates with -Pextended)"
                    )
                )
            );
        }
        return this.gated(named.orElseThrow());
    }

    // The gate in every declared project, held to the web interface the module serves when it sweeps one.
    private List<Findings> gated(NodeGate bound) {
        MavenProject module = this.project();
        WebInterface web = BROWSER_GATE.equals(bound.id())
            ? WebInterfaceMojo.of(module) : new WebInterface(List.of(), "the gate sweeps no browser");
        WebSweepLaunch launch = web.detected() ? this.launch(module) : new WebSweepLaunch(Map.of(), List.of());
        if (!launch.problems().isEmpty()) {
            return List.of(new Findings(this.subject(bound) + ASSESSED, launch.problems()));
        }
        NodeTools tools = AbstractNodeMojo.located(this.getLog());
        List<NodeGateResult> results = this.projects().projects().stream()
            .map(project -> this.run(bound, project, tools, launch.environment()))
            .toList();
        Stream<Findings> unassessed = WebSweepLaunch.unassessed(module.getArtifactId(), web, results).stream()
            .map(problem -> new Findings(this.subject(bound) + ASSESSED, List.of(problem)));
        return Stream.concat(results.stream().map(NodeGateResult::findings), unassessed).toList();
    }

    private String subject(NodeGate bound) {
        return "Node gate " + bound.id() + " in " + this.project().getArtifactId();
    }

    private WebSweepLaunch launch(MavenProject module) {
        WebSweepLaunch.Packaged build = new WebSweepLaunch.Packaged(
            Optional.ofNullable(module.getArtifact().getFile()).map(File::toPath),
            Path.of(module.getBuild().getDirectory()),
            this.session().getStartTime().toInstant().toEpochMilli(),
            WebSweepLaunch.counter(module.getArtifacts())
        );
        return WebSweepLaunch.prepare(
            module.getArtifactId(), build,
            module.getResources().stream().map(Resource::getDirectory).map(Path::of).toList(),
            System.getProperty("java.home")
        );
    }

    private NodeGateResult run(NodeGate bound, NodeProject project, NodeTools tools, Map<String, String> launch) {
        if (project.outside() || !project.hasManifest()) {
            return new NodeGateResult(
                new Findings(
                    "Node gate " + bound.id() + " in " + project.key() + ": a node project to run in",
                    List.of(project.key() + " is no node project inside the module, so the gate cannot run there")
                ),
                project.key() + " is no node project", List.of(), true
            );
        }
        Path build = Path.of(this.project().getBuild().getDirectory());
        Path results = project.results(build);
        Path result = bound.result(results);
        Path log = bound.log(project.logs(build));
        try {
            Files.createDirectories(results);
            clear(result);
            int exit = runner(bound, tools).pnpm(
                bound.arguments(result), project.directory(), log, this.gateEnvironment(bound, log, launch)
            );
            NodeGateResult read = NodeGateResult.read(bound.id(), project.key(), result, exit);
            read.tools().forEach(
                image -> ContainerTools.ran(this.session().getRepositorySession().getData(), image)
            );
            if (!read.findings().clean()) {
                AbstractNodeMojo.replay(log, this.getLog());
            }
            this.getLog().info(read.line());
            return read;
        } catch (IOException exception) {
            throw new UncheckedIOException(
                "Could not run the node gate " + bound.id() + " in " + project.key(), exception
            );
        }
    }

    private static NodeTools runner(NodeGate gate, NodeTools tools) {
        return BROWSER_GATE.equals(gate.id())
            ? new NodeTools(tools.node(), tools.pnpm(), Duration.ofHours(6)) : tools;
    }

    private Map<String, String> gateEnvironment(NodeGate gate, Path log, Map<String, String> launch) {
        Map<String, String> environment = new HashMap<>(this.environment());
        if (BROWSER_GATE.equals(gate.id())) {
            environment.put(NodeTools.PROGRESS_LOG, log.toString());
            environment.putAll(launch);
        }
        if (IMAGE_GATE.equals(gate.id())) {
            environment.put(TRIVY_VARIABLE, ScannerTools.image("trivy"));
            environment.put(PACKAGES_VARIABLE, DockerImages.PACKAGES_SCRIPT);
            environment.put(CONTENTS_VARIABLE, DockerImages.contentsScript());
            environment.put(NUCLEI_VARIABLE, ScannerTools.image("nuclei"));
            environment.put(TEMPLATES_VARIABLE, NucleiTemplates.pinned().commit());
        }
        return Map.copyOf(environment);
    }

    /**
     * The variables every gate runs with: the parents' versions and the module's own version and identity, which
     * wiring compares, and the verification mode. The report browser cache remains available to tools that
     * render reports. The node browser suite connects to its independently pinned container image.
     *
     * @param module the module the gate runs in
     * @return the variables
     */
    static Map<String, String> environment(MavenProject module) {
        Map<String, String> environment = new HashMap<>(ReportBrowser.environment());
        environment.put(VARIABLE, HarnessVersions.of(module).value());
        environment.put(MODULE_VARIABLE, module.getVersion());
        environment.put(IDENTITY_VARIABLE, module.getGroupId() + ':' + module.getArtifactId());
        environment.put("AIRNESS_VERIFICATION_MODE", ReportProjects.active(module, "delta") ? "delta" : "full");
        return Map.copyOf(environment);
    }

    private Map<String, String> environment() {
        Map<String, String> environment = new HashMap<>(environment(this.project()));
        environment.put("AIRNESS_REPOSITORY_ROOT", this.repositoryRoot().toString());
        environment.put(
            "AIRNESS_NODE_ROOTS", this.session().getAllProjects().stream()
                .flatMap(project -> NpmEvidence.directories(project).stream())
                .map(Path::toString).distinct().collect(Collectors.joining(File.pathSeparator))
        );
        return Map.copyOf(environment);
    }

    // The previous result and every evidence file it listed, so a gate cannot pass on what an earlier run left.
    private static void clear(Path result) throws IOException {
        for (Path stale : NodeGateResult.previousEvidence(result)) {
            Files.deleteIfExists(stale);
        }
        Files.deleteIfExists(result);
    }

    // Maven names the execution of a goal given on the command line default-cli.
    private boolean fromCommandLine() {
        return "default-cli".equals(this.executionId());
    }

    // The gate and the command a bound execution names. A goal run by the id of no bound execution names neither.
    private Optional<NodeGate> boundGate() {
        return Optional.ofNullable(this.gate)
            .flatMap(id -> Optional.ofNullable(this.command).map(line -> NodeGate.of(id, line)));
    }

    private String executionId() {
        return Objects.requireNonNull(this.execution, "Maven did not inject the mojo execution").getExecutionId();
    }

    private NodeProjects projects() {
        return NodeProjects.of(this.project().getBasedir().toPath(), this.declared);
    }
}

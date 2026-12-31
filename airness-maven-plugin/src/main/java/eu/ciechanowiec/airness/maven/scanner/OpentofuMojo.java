package eu.ciechanowiec.airness.maven.scanner;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.PublisherAnswers;
import eu.ciechanowiec.airness.governance.scanner.ScannerInventory;
import eu.ciechanowiec.airness.maven.AbstractRepositoryMojo;
import eu.ciechanowiec.airness.maven.ContainerTools;
import eu.ciechanowiec.airness.maven.cloud.ConfiguredEngines;
import eu.ciechanowiec.airness.maven.cloud.EngineVersionCheck;
import eu.ciechanowiec.airness.maven.cloud.ModuleSources;
import eu.ciechanowiec.airness.maven.cloud.RegistryReleases;
import eu.ciechanowiec.airness.maven.cloud.SupportCalendar;
import eu.ciechanowiec.airness.maven.opentofu.AssignedVariables;
import eu.ciechanowiec.airness.maven.opentofu.TestDuties;
import eu.ciechanowiec.airness.maven.version.ProjectImages;
import eu.ciechanowiec.airness.maven.version.ReactorNodeProjects;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.jspecify.annotations.Nullable;

/**
 * Checks the repository's OpenTofu configuration: its format, that every root module initializes from its committed
 * lock file and validates, that a test plans every root module whole and proves every condition, that the tests pass,
 * and that every AWS service it names runs a version AWS supports and the repository runs as a container. It also
 * reports newer releases of the providers.
 */
@Mojo(name = "opentofu", defaultPhase = LifecyclePhase.PREPARE_PACKAGE, threadSafe = true)
public final class OpentofuMojo extends AbstractRepositoryMojo {

    private static final String HEADLINE = "OpenTofu";

    @Parameter(property = "opentofu.image", required = true)
    private @Nullable String image;

    @Override
    protected List<Findings> findings() {
        ScannerInventory inventory = new ScannerInventory(this.repositoryRoot());
        OpentofuInputs inputs = new OpentofuInputs(inventory.root(), inventory.files());
        if (!inputs.present()) {
            return List.of(new Findings(HEADLINE, List.of()));
        }
        try {
            ScannerTree tree = ScannerTree.create(ScannerTree.cache(), "opentofu", inventory);
            ContainerTools.ran(this.session().getRepositorySession().getData(), Objects.requireNonNull(this.image));
            return tree.conclude(this.getLog()::info, () -> this.verdicts(tree, inputs));
        } catch (IOException exception) {
            throw new UncheckedIOException("OpenTofu did not complete", exception);
        }
    }

    private List<Findings> verdicts(ScannerTree tree, OpentofuInputs inputs) throws IOException {
        ScannerProcess process = new ScannerProcess(Objects.requireNonNull(this.image), tree);
        process.validate(OpentofuCommands.EXECUTABLE);
        List<Path> modules = inputs.modules();
        List<Path> tested = inputs.tested();
        this.getLog().info(
            "OpenTofu: " + modules.size() + " root module(s), " + tested.size() + " with tests; " + process.image()
        );
        List<String> findings = new ArrayList<>(inputs.problems());
        findings.addAll(new TestDuties(inputs.root(), inputs.files(), modules, inputs.suites()).findings());
        findings.addAll(format(process));
        OpentofuWorkspace workspace = workspace(tree);
        OpentofuRun run = new OpentofuRun(
            tree.directory(), (operation, module) -> OpentofuCommands.of(process, workspace, operation, module),
            ScannerCommand::execute
        );
        OpentofuModules checked = new OpentofuModules(run, modules, tested);
        findings.addAll(checked.findings());
        return Stream.concat(
            Stream.of(new Findings(HEADLINE, findings)),
            this.versions(checked.configurations(), inputs, tree).stream()
        ).toList();
    }

    // The versions of the AWS services the valid root modules name, and the releases of the providers they pin.
    private List<Findings> versions(
        Map<Path, Path> configurations, OpentofuInputs inputs, ScannerTree tree
    ) throws IOException {
        List<ConfiguredEngines> readings = new ArrayList<>();
        for (Map.Entry<Path, Path> shown : new TreeMap<>(configurations).entrySet()) {
            Path directory = inputs.root().resolve(shown.getKey()).normalize();
            readings.add(
                ConfiguredEngines.read(
                    shown.getKey(), ScannerJson.read(shown.getValue()),
                    AssignedVariables.of(directory, inputs.files()),
                    ModuleSources.of(tree.input().resolve(shown.getKey()))
                )
            );
        }
        ConfiguredEngines services = ConfiguredEngines.joined(readings);
        PublisherAnswers answers = PublisherAnswers.inHome();
        EngineVersionCheck check = new EngineVersionCheck(
            services, SupportCalendar.published(answers),
            ProjectImages.from(
                this.repositoryRoot(), this.reactorSourceRoots(), ReactorNodeProjects.of(this.session().getProjects())
            ),
            LocalDate.now(ZoneOffset.UTC)
        );
        this.getLog().info("OpenTofu names the version of " + services.versions().size() + " AWS service(s)");
        this.list("The following versions are known only at deployment, so they are unread:", services.unread());
        this.list("The following AWS versions are not judged by their support:", check.notes());
        this.list(
            "The following stable provider updates are available:",
            RegistryReleases.published(answers).updates(inputs.root(), inputs.files())
        );
        answers.standIns().forEach(this.getLog()::warn);
        return check.findings();
    }

    private void list(String heading, List<String> lines) {
        if (!lines.isEmpty()) {
            this.getLog().info(heading);
            lines.forEach(line -> this.getLog().info("  " + line));
        }
    }

    private static List<String> format(ScannerProcess process) throws IOException {
        int exit = AbstractDockerCheckMojo.executeScanner(
            process, OpentofuCommands.EXECUTABLE, OpentofuCommands.format()
        );
        Path report = process.tree().directory().resolve("report.json");
        return OpentofuReport.format(exit, Files.readString(report), Files.readString(log(report)));
    }

    private static OpentofuWorkspace workspace(ScannerTree tree) throws IOException {
        Path providers = Files.createDirectories(ScannerTree.cache().resolveSibling("opentofu").resolve("providers"));
        Path roots = Files.createDirectory(tree.location().resolve("roots"));
        HostRoots.write(roots.resolve("host.pem"));
        return new OpentofuWorkspace(providers, roots, OpentofuWorkspace.owner(tree.input()));
    }

    private static Path log(Path output) {
        return output.resolveSibling(output.getFileName() + ".log");
    }
}

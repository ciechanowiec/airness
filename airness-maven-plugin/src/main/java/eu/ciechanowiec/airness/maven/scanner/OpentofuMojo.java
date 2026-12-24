package eu.ciechanowiec.airness.maven.scanner;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.scanner.ScannerInventory;
import eu.ciechanowiec.airness.maven.AbstractRepositoryMojo;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.jspecify.annotations.Nullable;

/**
 * Checks the repository's OpenTofu configuration: its format, that every root module initializes from its committed
 * lock file and validates, and that the tests of every module that holds some pass.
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
        findings.addAll(format(process));
        OpentofuWorkspace workspace = workspace(tree);
        OpentofuRun run = new OpentofuRun(
            tree.directory(), (operation, module) -> OpentofuCommands.of(process, workspace, operation, module),
            ScannerCommand::execute
        );
        findings.addAll(new OpentofuModules(run, modules, tested).findings());
        return List.of(new Findings(HEADLINE, findings));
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

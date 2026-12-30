package eu.ciechanowiec.airness.maven.scanner;

import eu.ciechanowiec.airness.governance.BlocklistFiles;
import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.scanner.ScannerInventory;
import eu.ciechanowiec.airness.maven.AbstractRepositoryMojo;
import eu.ciechanowiec.airness.maven.ContainerTools;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.jspecify.annotations.Nullable;

/**
 * Every GitHub Actions workflow and composite action passes the security audits of zizmor that
 * {@link ZizmorReport} enforces, under the pinned image.
 *
 * <p>Each file is named to zizmor, because a directory would be collected under the ignore files of the staged
 * tree. The scan runs offline and reads no configuration and no ignore comment, so nothing in the repository
 * silences a finding, and a file zizmor cannot read fails the scan rather than being passed over. It runs under the
 * pedantic persona, because the default one hides the broad permissions of a workflow with a single job.
 */
@Mojo(name = "zizmor", defaultPhase = LifecyclePhase.PREPARE_PACKAGE, threadSafe = true)
public final class ZizmorMojo extends AbstractRepositoryMojo {

    /**
     * The options of every scan, before the files it reads.
     */
    static final List<String> OPTIONS = List.of(
        "--offline", "--no-config", "--no-ignores", "--strict-collection", "--persona=pedantic", "--no-progress",
        "--format=json-v1"
    );
    private static final String ZIZMOR = "zizmor";
    private static final String HEADLINE = "Workflows that break the zizmor rules (repair each line it names)";

    @Parameter(property = "zizmor.image", required = true)
    private @Nullable String image;

    @Override
    protected List<Findings> findings() {
        Path root = this.repositoryRoot();
        ScannerInventory inventory = new ScannerInventory(root);
        List<String> workflows = BlocklistFiles.workflows(root, inventory.files()).stream()
            .map(file -> root.relativize(file).toString()).sorted().toList();
        String pinned = Objects.requireNonNull(this.image, "Maven did not inject zizmor.image");
        this.getLog().info("zizmor: " + workflows.size() + " workflow(s) and action(s); " + pinned);
        if (workflows.isEmpty()) {
            return List.of(new Findings(HEADLINE, List.of()));
        }
        try {
            ScannerTree tree = ScannerTree.create(ScannerTree.cache(), ZIZMOR, inventory);
            ContainerTools.ran(this.session().getRepositorySession().getData(), pinned);
            return tree.conclude(this.getLog()::info, () -> audit(new ScannerProcess(pinned, tree), workflows));
        } catch (IOException exception) {
            throw new UncheckedIOException("zizmor did not complete", exception);
        }
    }

    private static List<Findings> audit(ScannerProcess process, List<String> workflows) throws IOException {
        List<String> arguments = new ArrayList<>(OPTIONS);
        arguments.addAll(workflows);
        int exit = AbstractDockerCheckMojo.executeScanner(process, ZIZMOR, arguments);
        Path report = process.tree().directory().resolve("report.json");
        return List.of(new Findings(HEADLINE, ZizmorReport.read(report, exit)));
    }
}

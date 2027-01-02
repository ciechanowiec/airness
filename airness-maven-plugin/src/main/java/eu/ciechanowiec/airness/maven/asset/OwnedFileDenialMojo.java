package eu.ciechanowiec.airness.maven.asset;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.asset.OwnedFileDenial;
import eu.ciechanowiec.airness.maven.AbstractRepositoryMojo;
import java.nio.file.Path;
import java.util.List;
import javax.inject.Inject;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.project.ProjectBuilder;
import org.jspecify.annotations.Nullable;

/**
 * The shared agent settings hold no edit denial of a file the harness pins or a generator writes, because the
 * agent runtime applies such a denial to commands that only read the file too.
 */
@Mojo(name = "owned-file-denial", defaultPhase = LifecyclePhase.PACKAGE, threadSafe = true)
public final class OwnedFileDenialMojo extends AbstractRepositoryMojo {

    /**
     * Repository-relative paths of further files a generator owns, comma-separated, beside the files the stack
     * layers declare. A project can only add to that set.
     */
    @Parameter(property = RepositorySettings.GENERATED)
    private @Nullable String declared;

    /**
     * Repository-relative paths this project has taken over from the harness, comma-separated. A pinned file
     * listed here belongs to the project, so the project may deny its edits.
     */
    @Parameter(property = RepositorySettings.UNMANAGED)
    private @Nullable String unmanaged;

    private final ProjectBuilder builder;

    /**
     * Receives the builder that reads the models of every module in the repository.
     *
     * @param builder the Maven project builder
     */
    @Inject
    public OwnedFileDenialMojo(ProjectBuilder builder) {
        this.builder = builder;
    }

    @Override
    protected List<Findings> findings() {
        Path root = this.repositoryRoot();
        RepositorySettings settings = RepositorySettings.of(
            this.builder, this.session().getProjectBuildingRequest(), this.project(), root
        );
        List<String> owned = OwnedFiles.generatedAndPinned(
            root, RepositorySites.read(this.builder, this.session().getProjectBuildingRequest(), root),
            settings.entries(RepositorySettings.GENERATED, this.declared),
            settings.entries(RepositorySettings.UNMANAGED, this.unmanaged)
        );
        OwnedFileDenial denial = new OwnedFileDenial(
            owned, ClaudeSettings.denials(root.resolve(ClaudeSettings.SHARED))
        );
        this.getLog().info(
            "Agent settings read " + denial.deny().size() + " deny rule(s) against " + denial.owned().size()
                + " file(s) the harness pins or a generator writes"
        );
        return denial.findings();
    }
}

package eu.ciechanowiec.airness.maven.repository;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.content.DataFileCheck;
import eu.ciechanowiec.airness.maven.AbstractRepositoryMojo;
import eu.ciechanowiec.airness.maven.CommaList;
import eu.ciechanowiec.airness.maven.asset.GeneratedDenialMojo;
import eu.ciechanowiec.airness.maven.asset.RepositorySites;
import java.nio.file.Path;
import java.util.List;
import javax.inject.Inject;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.project.ProjectBuilder;
import org.jspecify.annotations.Nullable;

/**
 * Every committable JSON and YAML file parses, gives no key twice in one object or mapping, and names no YAML alias
 * without its anchor. A file a generator owns, as the stack layers, the {@code airness.generated.files} property or a
 * node project's {@code airness.generatedArtefacts} declare it, is left unread.
 */
@Mojo(name = "data-files", defaultPhase = LifecyclePhase.PACKAGE, threadSafe = true)
public final class DataFilesMojo extends AbstractRepositoryMojo {

    /**
     * Repository-relative paths of further files a generator owns, comma-separated, which the check leaves unread
     * beside the files the stack layers and the node projects declare generated.
     */
    @Parameter(property = "airness.generated.files")
    private @Nullable String generated;

    private final ProjectBuilder builder;

    /**
     * Receives the builder that reads the models of every module in the repository.
     *
     * @param builder the Maven project builder
     */
    @Inject
    public DataFilesMojo(ProjectBuilder builder) {
        this.builder = builder;
    }

    @Override
    protected List<Findings> findings() {
        Path root = this.repositoryRoot();
        List<String> owned = GeneratedDenialMojo.generated(
            root, RepositorySites.read(this.builder, this.session().getProjectBuildingRequest(), root),
            CommaList.entries(this.generated)
        );
        DataFileCheck check = new DataFileCheck(root, owned);
        this.getLog().info("Data files left " + check.generated() + " generated JSON and YAML file(s) unread");
        this.getLog().info("Data files read " + check.scanned() + " JSON and YAML file(s)");
        return check.findings();
    }
}

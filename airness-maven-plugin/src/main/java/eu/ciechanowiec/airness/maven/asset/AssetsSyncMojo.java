package eu.ciechanowiec.airness.maven.asset;

import eu.ciechanowiec.airness.governance.Repository;
import eu.ciechanowiec.airness.governance.asset.AssetSite;
import eu.ciechanowiec.airness.governance.asset.AssetSync;
import eu.ciechanowiec.airness.governance.asset.OwnedFileDenial;
import eu.ciechanowiec.airness.governance.markdown.SkillLinks;
import eu.ciechanowiec.airness.maven.RepositoryProjects;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;
import javax.inject.Inject;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.project.MavenProject;
import org.apache.maven.project.ProjectBuilder;
import org.jspecify.annotations.Nullable;

/**
 * Writes the files the harness owns into this project when explicitly requested, and removes from
 * {@code .claude/settings.json} the edit denials of the files the harness pins or forbids or a generator writes,
 * keeping every other rule.
 *
 * <p>The parent does not bind this goal to the lifecycle. An ordinary build checks the files without
 * changing them, so its verdict describes the tree that started the build. A project opts into repair
 * by calling this goal directly.
 */
@Mojo(name = "assets-sync", threadSafe = true)
public final class AssetsSyncMojo extends AbstractMojo {

    @Parameter(defaultValue = "${project}", readonly = true, required = true)
    private @Nullable MavenProject project;

    @Parameter(defaultValue = "${session}", readonly = true, required = true)
    private @Nullable MavenSession session;

    /**
     * Whether tests and Airness-managed operations are bypassed.
     */
    @Parameter(property = "skipTests", defaultValue = "false")
    private boolean skip;

    /**
     * Repository-relative paths this project has taken over, comma-separated. These are left alone.
     */
    @Parameter(property = RepositorySettings.UNMANAGED)
    private @Nullable String unmanaged;

    /**
     * Repository-relative paths of further files a generator owns, comma-separated, whose edit
     * denials are removed beside those of the generated and pinned files the harness places.
     */
    @Parameter(property = RepositorySettings.GENERATED)
    private @Nullable String generated;

    private final ProjectBuilder builder;

    /**
     * Receives the builder that reads the models of every module in the repository.
     *
     * @param builder the Maven project builder
     */
    @Inject
    public AssetsSyncMojo(ProjectBuilder builder) {
        this.builder = builder;
    }

    /**
     * Writes the managed files once, from the project that owns the repository.
     *
     * <p>Ownership is decided by {@link RepositoryProjects}, the same answer {@code assets-check}
     * uses. Asking only whether this is the top-level project left the two goals disagreeing about
     * which project owns the assets, so the harness could check its own files and never sync them.
     *
     * <p>Every branch says something. A goal a project is told to run and then review has to
     * distinguish "nothing needed writing" from "this project was not the one to write it", and a
     * silent exit with an empty diff reads identically to both.
     *
     * @throws MojoFailureException when a module whose layers decide the files cannot be read
     */
    @Override
    public void execute() throws MojoFailureException {
        if (this.skip) {
            this.getLog().info("Skipping Airness because skipTests is true");
        } else if (RepositoryProjects.owns(this.session().getTopLevelProject(), this.project())) {
            this.write();
        } else {
            this.getLog().info(
                "Skipping Airness because " + this.project().getArtifactId()
                    + " does not own the repository files; run this goal from "
                    + this.session().getTopLevelProject().getArtifactId()
            );
        }
    }

    private void write() throws MojoFailureException {
        Path root = Repository.rootFrom(this.project().getBasedir().toPath());
        List<LeftOutProject> leftOut = new ArrayList<>();
        List<AssetSite> sites = RepositorySites.read(
            this.builder, this.session().getProjectBuildingRequest(), root, leftOut::add
        );
        leftOut.forEach(unread -> this.getLog().warn(unread.description()));
        refuseMissingLayers(leftOut);
        RepositorySettings declared = RepositorySettings.of(
            this.builder, this.session().getProjectBuildingRequest(), this.project(), root
        );
        List<String> unmanagedFiles = declared.entries(RepositorySettings.UNMANAGED, this.unmanaged);
        AssetSync assets = new AssetSync(root, TreeCatalogue.of(this.project(), root), unmanagedFiles, sites);
        List<String> files = assets.write();
        List<String> owned = OwnedFiles.generatedAndPinned(
            root, sites, declared.entries(RepositorySettings.GENERATED, this.generated), unmanagedFiles
        );
        Path settings = root.resolve(ClaudeSettings.SHARED);
        // A file the harness once pinned and now forbids may still have its old denial.
        List<String> denials = new OwnedFileDenial(
            Stream.concat(owned.stream(), assets.forbidden().stream()).toList(), ClaudeSettings.denials(settings)
        ).rules();
        ClaudeSettings.removeDenials(settings, denials);
        // After the managed files, so a skill just written gets its link in the same run.
        List<String> links = new SkillLinks(root).repair();
        List<String> written = Stream.concat(files.stream(), links.stream()).toList();
        written.forEach(path -> this.getLog().info("Wrote " + path));
        denials.forEach(rule -> this.getLog().info("Removed " + rule + " from " + ClaudeSettings.SHARED));
        if (written.isEmpty() && denials.isEmpty()) {
            this.getLog().info("Every file the harness owns was already in place");
        }
    }

    // Without the layers of such a module the run would take their blocks out of the files they share.
    private static void refuseMissingLayers(List<LeftOutProject> leftOut) throws MojoFailureException {
        List<String> modules = leftOut.stream().filter(LeftOutProject::mayCarryLayer)
            .map(unread -> unread.file().toString()).toList();
        if (!modules.isEmpty()) {
            throw new MojoFailureException(
                "Wrote no managed file, because Maven cannot build " + String.join(", ", modules)
                    + ", which may carry a layer whose files this run would remove. Repair each file named, or move one"
                    + " that is no module of this repository to a resource directory"
            );
        }
    }

    private MavenProject project() {
        return Objects.requireNonNull(this.project, "Maven did not inject the current project");
    }

    private MavenSession session() {
        return Objects.requireNonNull(this.session, "Maven did not inject the current session");
    }
}

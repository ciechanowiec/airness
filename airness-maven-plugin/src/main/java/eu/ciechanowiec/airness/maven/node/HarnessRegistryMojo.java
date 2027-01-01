package eu.ciechanowiec.airness.maven.node;

import eu.ciechanowiec.airness.governance.GitPlumbing;
import eu.ciechanowiec.airness.maven.ContinuousIntegration;
import eu.ciechanowiec.airness.maven.LocalRepository;
import eu.ciechanowiec.airness.maven.SessionLock;
import eu.ciechanowiec.airness.maven.node.project.NodeInstallFiles;
import eu.ciechanowiec.airness.maven.node.project.NodeProjects;
import eu.ciechanowiec.airness.maven.node.project.NodeProjects.NodeProject;
import eu.ciechanowiec.airness.maven.node.registry.HarnessRegistry;
import eu.ciechanowiec.airness.maven.node.registry.PackedPackage;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.locks.Lock;
import java.util.stream.Stream;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.project.MavenProject;
import org.jspecify.annotations.Nullable;

/**
 * Serves the npm packages of a SNAPSHOT harness, which are never published, to the node projects of the module until
 * the build ends, and keeps their lockfiles current with them.
 *
 * <p>The registry listens on a free port of this machine and serves the packages of the Airness parents the module
 * inherits, each from the tarball a module of the same reactor packed or else the one installed in the local
 * repository. A scope line the goal adds to the {@code .npmrc} of each node project routes the packages to it, and
 * every other package keeps its registry. The line goes when the Maven session ends, however the build ends, and
 * when the build is interrupted. A build that is killed cannot remove it, so the next registry replaces it, and
 * node-dependencies removes one that leads nowhere. A project whose {@code .npmrc} already names a registry for the
 * packages is left to it, lock included.
 *
 * <p>Bound at {@code initialize}, before the frozen install of node-dependencies, because every change to the harness
 * under one version changes the integrity a lockfile records. The goal refreshes a lock such an install would refuse,
 * one with merge conflict markers and a missing one, and then fails the build, which rewrote a tracked file. Once it
 * finds such a lock, it refreshes those of every other module of the build too, so one build repairs them all. In CI
 * it refreshes nothing and fails. Under a released harness, whose packages install from the public registry, it does
 * nothing.
 */
@Mojo(name = "harness-registry", defaultPhase = LifecyclePhase.INITIALIZE, threadSafe = true)
public final class HarnessRegistryMojo extends AbstractNodeMojo {

    @Parameter(defaultValue = "${session}", readonly = true, required = true)
    private @Nullable MavenSession session;

    /**
     * Whether the build applies the formatters, so a stale lockfile is named and left as it is.
     */
    @Parameter(property = "airness.source.formatting.apply", defaultValue = "false")
    private boolean formatting;

    @Override
    public void execute() throws MojoExecutionException, MojoFailureException {
        // Modules of a parallel build take turns, because the first to find a stale lock refreshes the locks of the
        // others too.
        Lock turn = SessionLock.of(this.session().getRepositorySession().getData(), HarnessRegistryMojo.class);
        turn.lock();
        try {
            this.serve(this.needs(this.project(), this.nodeProjects()));
        } finally {
            turn.unlock();
        }
    }

    // Nothing in a module whose node projects this build installs no dependency of.
    private Optional<HarnessModule> needs(MavenProject module, NodeProjects declared) {
        return Optional.of(module).filter(each -> this.prepares(each, declared)).map(
            each -> HarnessModule.of(
                each, declared, this.session().getAllProjects(), LocalRepository.of(this.session())
            )
        ).filter(needed -> !needed.idle());
    }

    private void serve(Optional<HarnessModule> needed) throws MojoExecutionException, MojoFailureException {
        if (needed.isEmpty()) {
            this.getLog().debug("No node project here waits for a package of a SNAPSHOT harness");
            return;
        }
        HarnessModule own = needed.get();
        refuseCommittable(own.projects());
        try {
            List<PackedPackage> served = this.started(directories(own), own.tarballs());
            LockRefresh refresh = new LockRefresh(this.mode(), this.getLog());
            List<ServedLock> stale = refresh.stale(own.locks(served, this.buildDirectory()));
            if (!stale.isEmpty()) {
                refresh.refresh(
                    Stream.concat(stale.stream(), this.staleElsewhere(refresh).stream()).toList(), this.tools()
                );
            }
        } catch (IOException exception) {
            throw new MojoExecutionException(
                "Could not serve the npm packages of the harness: " + exception.getMessage(), exception
            );
        }
    }

    // The stale locks of the other modules this build selects, so one build refreshes them all. A module whose own
    // turn would fail before its locks are judged, or whose packages are not packed yet, is left to that turn.
    private List<ServedLock> staleElsewhere(LockRefresh refresh) throws IOException, MojoFailureException {
        List<ServedLock> stale = new ArrayList<>();
        for (MavenProject module : this.session().getProjects()) {
            NodeProjects declared = NodeProjects.of(
                module.getBasedir().toPath(), module.getProperties().getProperty(NodeProjects.PROPERTY)
            );
            Optional<HarnessModule> needed = this.needs(module, declared)
                .filter(other -> other.packed() && committable(other.projects()).isEmpty());
            if (needed.isPresent()) {
                // In the build directory of this module, because a parallel build may be cleaning the other's now.
                Path logs = this.buildDirectory().resolve("airness").resolve("reactor-locks")
                    .resolve(module.getGroupId() + '.' + module.getArtifactId());
                stale.addAll(this.served(needed.get(), refresh, logs));
            }
        }
        return stale;
    }

    // Only a project whose lock is refreshed now is routed here, and its module serves the others in its own turn.
    private List<ServedLock> served(
        HarnessModule other, LockRefresh refresh, Path logs
    ) throws IOException, MojoFailureException {
        List<ServedLock> stale = refresh.stale(other.locks(PackedPackage.all(other.tarballs()), logs));
        if (!stale.isEmpty()) {
            this.started(stale.stream().map(each -> each.lock().project()).toList(), other.tarballs());
        }
        return stale;
    }

    private List<PackedPackage> started(List<Path> directories, List<Path> tarballs) throws IOException {
        List<PackedPackage> served = this.closedWithSession(HarnessRegistry.start(directories, tarballs)).served();
        tarballs.forEach(tarball -> this.getLog().info("Serving " + tarball + " until this build ends"));
        return served;
    }

    private HarnessRegistry closedWithSession(HarnessRegistry registry) {
        this.session().getRepositorySession().addOnSessionEndedHandler(registry::close);
        return registry;
    }

    private static List<Path> directories(HarnessModule module) {
        return module.projects().stream().map(NodeProject::directory).toList();
    }

    // The route stands until the session ends, so in a file a commit would carry it fails the check that the build
    // changed no such file, in words that never name this one.
    private static void refuseCommittable(List<NodeProject> projects) throws MojoFailureException {
        List<String> committable = committable(projects);
        if (!committable.isEmpty()) {
            throw new MojoFailureException(
                "The build routes the packages of a SNAPSHOT harness through " + String.join(", ", committable)
                    + ", which Git must ignore. Add .npmrc to the .gitignore beside it. If it is tracked, also run git"
                    + " rm --cached on it and move its lines to the .npmrc of your home directory."
            );
        }
    }

    private static List<String> committable(List<NodeProject> projects) {
        return projects.stream().map(NodeProject::directory).filter(HarnessRegistryMojo::committable)
            .map(directory -> directory.resolve(NodeInstallFiles.NPMRC)).map(Path::toString).toList();
    }

    private static boolean committable(Path directory) {
        return GitPlumbing.attempt(directory, List.of("rev-parse", "--is-inside-work-tree")).isPresent()
            && GitPlumbing.attempt(directory, List.of("check-ignore", "--quiet", "--", NodeInstallFiles.NPMRC))
                .isEmpty();
    }

    private LockRefresh.Mode mode() {
        if (this.formatting) {
            return LockRefresh.Mode.KEEP;
        }
        return ContinuousIntegration.runs(System.getenv()) ? LockRefresh.Mode.REFUSE : LockRefresh.Mode.REFRESH;
    }

    private MavenSession session() {
        return Objects.requireNonNull(this.session, "Maven did not inject the current session");
    }
}

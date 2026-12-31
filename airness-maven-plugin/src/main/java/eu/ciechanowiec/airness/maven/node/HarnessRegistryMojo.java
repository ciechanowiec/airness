package eu.ciechanowiec.airness.maven.node;

import eu.ciechanowiec.airness.governance.GitPlumbing;
import eu.ciechanowiec.airness.maven.AirnessCoordinates;
import eu.ciechanowiec.airness.maven.ContinuousIntegration;
import eu.ciechanowiec.airness.maven.HarnessVersions;
import eu.ciechanowiec.airness.maven.LocalRepository;
import eu.ciechanowiec.airness.maven.SnapshotVersions;
import eu.ciechanowiec.airness.maven.node.project.NodeInstallFiles;
import eu.ciechanowiec.airness.maven.node.project.NodeProjects.NodeProject;
import eu.ciechanowiec.airness.maven.node.project.StaleHarnessRoutes;
import eu.ciechanowiec.airness.maven.node.registry.HarnessLock;
import eu.ciechanowiec.airness.maven.node.registry.HarnessRegistry;
import eu.ciechanowiec.airness.maven.node.registry.PackedPackage;
import eu.ciechanowiec.airness.maven.npm.NodeTools;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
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
 * one with merge conflict markers and a missing one, and then fails the build, which rewrote a tracked file. In CI it
 * refreshes nothing and fails. Under a released harness, whose packages install from the public registry, it does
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
        List<Path> tarballs = this.prepares() ? this.tarballs() : List.of();
        List<NodeProject> projects = tarballs.isEmpty() ? List.of() : this.unrouted();
        if (projects.isEmpty()) {
            this.getLog().debug("No node project here waits for a package of a SNAPSHOT harness");
        } else {
            this.serve(projects, tarballs);
        }
    }

    // The projects whose .npmrc names no registry for the harness packages, or one that no longer runs.
    private List<NodeProject> unrouted() {
        StaleHarnessRoutes routes = StaleHarnessRoutes.onThisMachine();
        return this.nodeProjects().projects().stream().filter(project -> !project.outside() && project.hasManifest())
            .filter(project -> !routes.routed(project.directory().resolve(NodeInstallFiles.NPMRC))).toList();
    }

    private void serve(
        List<NodeProject> projects, List<Path> tarballs
    ) throws MojoExecutionException, MojoFailureException {
        refuseCommittable(projects);
        try {
            List<Path> directories = projects.stream().map(NodeProject::directory).toList();
            List<PackedPackage> served = this.closedWithSession(HarnessRegistry.start(directories, tarballs)).served();
            tarballs.forEach(tarball -> this.getLog().info("Serving " + tarball + " until this build ends"));
            this.refresh(projects, served);
        } catch (IOException exception) {
            throw new MojoExecutionException(
                "Could not serve the npm packages of the harness: " + exception.getMessage(), exception
            );
        }
    }

    // The route stands until the session ends, so in a file a commit would carry it fails the check that the build
    // changed no such file, in words that never name this one.
    private static void refuseCommittable(List<NodeProject> projects) throws MojoFailureException {
        List<String> committable = projects.stream().map(NodeProject::directory)
            .filter(HarnessRegistryMojo::committable).map(directory -> directory.resolve(NodeInstallFiles.NPMRC))
            .map(Path::toString).toList();
        if (!committable.isEmpty()) {
            throw new MojoFailureException(
                "The build routes the packages of a SNAPSHOT harness through " + String.join(", ", committable)
                    + ", which Git must ignore. Add .npmrc to the .gitignore beside it. If it is tracked, also run git"
                    + " rm --cached on it and move its lines to the .npmrc of your home directory."
            );
        }
    }

    private static boolean committable(Path directory) {
        return GitPlumbing.attempt(directory, List.of("rev-parse", "--is-inside-work-tree")).isPresent()
            && GitPlumbing.attempt(directory, List.of("check-ignore", "--quiet", "--", NodeInstallFiles.NPMRC))
                .isEmpty();
    }

    private HarnessRegistry closedWithSession(HarnessRegistry registry) {
        this.session().getRepositorySession().addOnSessionEndedHandler(registry::close);
        return registry;
    }

    private void refresh(
        List<NodeProject> projects, List<PackedPackage> served
    ) throws IOException, MojoExecutionException, MojoFailureException {
        NodeTools tools = this.tools();
        LockRefresh refresh = new LockRefresh(this.mode(), this.getLog());
        for (NodeProject project : projects) {
            refresh.apply(lock(project, served), tools, project.logs(this.buildDirectory()));
        }
    }

    private static HarnessLock lock(NodeProject project, List<PackedPackage> served) {
        return new HarnessLock(project.directory(), served);
    }

    private LockRefresh.Mode mode() {
        if (this.formatting) {
            return LockRefresh.Mode.KEEP;
        }
        return ContinuousIntegration.runs(System.getenv()) ? LockRefresh.Mode.REFUSE : LockRefresh.Mode.REFRESH;
    }

    // The packages the projects install of the Airness parents in the module's chain, at the versions those have.
    private List<Path> tarballs() {
        Set<String> installed = this.nodeProjects().installed();
        return HarnessVersions.of(this.project()).versions().entrySet().stream()
            .filter(version -> installed.contains(version.getKey()))
            .filter(version -> SnapshotVersions.snapshot(version.getValue())).sorted(Map.Entry.comparingByKey())
            .flatMap(
                version -> HarnessVersions.artifact(version.getKey())
                    .map(artifact -> this.tarball(artifact, version.getValue())).stream()
            ).toList();
    }

    // The one the module that packs it left in its build directory, as in the reactor of the harness itself, whichever
    // modules this build selects, or else the installed one.
    private Path tarball(String artifact, String version) {
        Path installed = HarnessRegistry.tarball(LocalRepository.of(this.session()), artifact, version);
        return this.session().getAllProjects().stream()
            .filter(module -> AirnessCoordinates.GROUP.equals(module.getGroupId()))
            .filter(module -> artifact.equals(module.getArtifactId()))
            .map(module -> Path.of(module.getBuild().getDirectory()).resolve(installed.getFileName()))
            .filter(Files::isRegularFile).findFirst().orElse(installed);
    }

    private MavenSession session() {
        return Objects.requireNonNull(this.session, "Maven did not inject the current session");
    }
}

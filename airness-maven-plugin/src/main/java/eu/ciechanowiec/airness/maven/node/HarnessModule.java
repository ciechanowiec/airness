package eu.ciechanowiec.airness.maven.node;

import eu.ciechanowiec.airness.maven.AirnessCoordinates;
import eu.ciechanowiec.airness.maven.HarnessVersions;
import eu.ciechanowiec.airness.maven.LocalRepository;
import eu.ciechanowiec.airness.maven.SnapshotVersions;
import eu.ciechanowiec.airness.maven.node.project.NodeInstallFiles;
import eu.ciechanowiec.airness.maven.node.project.NodeProjects;
import eu.ciechanowiec.airness.maven.node.project.NodeProjects.NodeProject;
import eu.ciechanowiec.airness.maven.node.project.StaleHarnessRoutes;
import eu.ciechanowiec.airness.maven.node.registry.HarnessLock;
import eu.ciechanowiec.airness.maven.node.registry.HarnessRegistry;
import eu.ciechanowiec.airness.maven.node.registry.PackedPackage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apache.maven.project.MavenProject;

/**
 * What a module of the build needs of a SNAPSHOT harness: the node projects that wait for its packages, and the
 * tarballs that hold them.
 *
 * @param projects the node projects no registry serves yet, none when the module waits for no package
 * @param tarballs the tarballs of the packages they install, none when the module waits for no package
 */
record HarnessModule(List<NodeProject> projects, List<Path> tarballs) {

    HarnessModule {
        projects = List.copyOf(projects);
        tarballs = List.copyOf(tarballs);
    }

    /**
     * Reads what a module needs.
     *
     * @param module     the module
     * @param declared   the node projects it declares
     * @param reactor    every module of the reactor, whichever of them the build selects
     * @param repository the local Maven repository
     * @return what it needs
     */
    static HarnessModule of(
        MavenProject module, NodeProjects declared, Collection<MavenProject> reactor, LocalRepository repository
    ) {
        List<Path> tarballs = tarballs(module, declared.installed(), reactor, repository);
        List<NodeProject> projects = tarballs.isEmpty() ? List.of() : unrouted(declared);
        return new HarnessModule(projects, projects.isEmpty() ? List.of() : tarballs);
    }

    // The projects whose .npmrc names no registry for the harness packages, or one that no longer runs.
    private static List<NodeProject> unrouted(NodeProjects declared) {
        StaleHarnessRoutes routes = StaleHarnessRoutes.onThisMachine();
        return declared.projects().stream().filter(project -> !project.outside() && project.hasManifest())
            .filter(project -> !routes.routed(project.directory().resolve(NodeInstallFiles.NPMRC))).toList();
    }

    // The packages the projects install of the Airness parents in the module's chain, at the versions those have.
    private static List<Path> tarballs(
        MavenProject module, Set<String> installed, Collection<MavenProject> reactor, LocalRepository repository
    ) {
        return HarnessVersions.of(module).versions().entrySet().stream()
            .filter(version -> installed.contains(version.getKey()))
            .filter(version -> SnapshotVersions.snapshot(version.getValue())).sorted(Map.Entry.comparingByKey())
            .flatMap(
                version -> HarnessVersions.artifact(version.getKey())
                    .map(artifact -> tarball(artifact, version.getValue(), reactor, repository)).stream()
            ).toList();
    }

    // The one the module that packs it left in its build directory, as in the reactor of the harness itself, whichever
    // modules this build selects, or else the installed one.
    private static Path tarball(
        String artifact, String version, Collection<MavenProject> reactor, LocalRepository repository
    ) {
        Path installed = HarnessRegistry.tarball(repository, artifact, version);
        return reactor.stream().filter(module -> AirnessCoordinates.GROUP.equals(module.getGroupId()))
            .filter(module -> artifact.equals(module.getArtifactId()))
            .map(module -> Path.of(module.getBuild().getDirectory()).resolve(installed.getFileName()))
            .filter(Files::isRegularFile).findFirst().orElse(installed);
    }

    /**
     * Whether no node project of the module waits for a package of a SNAPSHOT harness.
     *
     * @return whether there is nothing to serve
     */
    boolean idle() {
        return this.projects.isEmpty();
    }

    /**
     * Whether every package is there to be served, which one that a later module of this reactor packs is not.
     *
     * @return whether each tarball is a file
     */
    boolean packed() {
        return this.tarballs.stream().allMatch(Files::isRegularFile);
    }

    /**
     * The lockfile of each node project beside the packages a registry serves it.
     *
     * @param served         the packages read from the tarballs
     * @param buildDirectory the build directory the output of a refresh goes beneath
     * @return the lockfiles, in the order of the projects
     */
    List<ServedLock> locks(List<PackedPackage> served, Path buildDirectory) {
        return this.projects.stream().map(
            project -> new ServedLock(
                new HarnessLock(project.directory(), served), project.logs(buildDirectory)
            )
        ).toList();
    }
}

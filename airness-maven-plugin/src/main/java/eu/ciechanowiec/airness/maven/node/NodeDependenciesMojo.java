package eu.ciechanowiec.airness.maven.node;

import eu.ciechanowiec.airness.maven.node.project.NodeProjects.NodeProject;
import eu.ciechanowiec.airness.maven.node.project.StaleHarnessRoutes;
import eu.ciechanowiec.airness.maven.npm.NodeTools;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;

/**
 * Installs each declared node project's dependencies from its own lockfile, exactly as locked, with every
 * lifecycle script switched off, and then runs the build scripts of exactly the dependencies the project
 * approves with {@code true} in {@code allowBuilds} of its {@code pnpm-workspace.yaml}. The project's own
 * lifecycle scripts never run, an undecided dependency's script stays unrun rather than failing the install,
 * no setting that would approve every dependency at once takes effect, and no pnpmfile hook runs. Whether
 * the record decides every dependency that has a script, and only those, is the install-scripts gate's to
 * judge.
 *
 * <p>Bound at {@code initialize}, so dependencies are present before any phase in which a
 * project could build its frontend with airness:node-run. A declared project with a {@code package.json} but
 * without its own lockfile fails here, naming the command that writes one: nothing could be installed in it,
 * so the gates, which run through the harness package installed there, could not even start and report it. A project
 * whose {@code node_modules} is a symbolic link fails here too, before anything is installed through the link.
 *
 * <p>Before the first install, a line of the module's or a project's {@code .npmrc} that routes the harness packages
 * to a registry on this machine that no longer runs is removed, as {@link StaleHarnessRoutes} describes, so a project
 * that a SNAPSHOT build's registry left such a line in installs from the registry the line hid.
 */
@Mojo(name = "node-dependencies", defaultPhase = LifecyclePhase.INITIALIZE, threadSafe = true)
public final class NodeDependenciesMojo extends AbstractNodeMojo {

    /**
     * Keeps pnpm from running the hooks of a pnpmfile, which is code of the project that no gate has judged yet.
     */
    static final String NO_PNPMFILE = "--ignore-pnpmfile";
    private static final List<String> INSTALL = List.of(
        "install", "--frozen-lockfile", "--ignore-scripts", NO_PNPMFILE
    );
    private static final List<String> APPROVED_BUILDS = List.of(
        "rebuild", NO_PNPMFILE, "--config.strict-dep-builds=false", "--config.dangerously-allow-all-builds=false"
    );

    @Override
    public void execute() throws MojoExecutionException, MojoFailureException {
        this.refuseUnlocked();
        this.refuseLinked();
        List<NodeProject> locked = this.locked();
        if (locked.isEmpty()) {
            this.getLog().debug("No node project with its own lockfile to install dependencies for here");
        } else {
            this.forgetStaleRoutes(locked);
            NodeTools tools = this.tools();
            for (NodeProject project : locked) {
                Path logs = project.logs(this.buildDirectory());
                this.pnpm(tools, INSTALL, project.directory(), logs.resolve("install.log"));
                this.pnpm(tools, APPROVED_BUILDS, project.directory(), logs.resolve("rebuild.log"));
            }
        }
    }

    private void forgetStaleRoutes(List<NodeProject> projects) {
        StaleHarnessRoutes routes = StaleHarnessRoutes.onThisMachine();
        Stream.concat(Stream.of(this.project().getBasedir().toPath()), projects.stream().map(NodeProject::directory))
            .map(directory -> directory.resolve(".npmrc"))
            .distinct()
            .forEach(
                npmrc -> routes.forget(npmrc).forEach(
                    line -> this.getLog().info(
                        "Removed " + line.strip() + " from " + npmrc
                            + ": it routes the harness packages to a registry on this machine that no longer runs"
                    )
                )
            );
    }

    private void refuseUnlocked() throws MojoFailureException {
        List<String> unlocked = this.prepares()
            ? this.nodeProjects().unlocked().stream().map(NodeProject::key).toList()
            : List.of();
        if (!unlocked.isEmpty()) {
            throw new MojoFailureException(
                "pnpm-lock.yaml is missing in the node project " + String.join(", ", unlocked)
                    + "; run pnpm install there to write it, and commit it"
            );
        }
    }

    private void refuseLinked() throws MojoFailureException {
        List<String> linked = this.prepares()
            ? this.nodeProjects().linked().stream().map(NodeProject::key).toList()
            : List.of();
        if (!linked.isEmpty()) {
            throw new MojoFailureException(
                "node_modules is a symbolic link in the node project " + String.join(", ", linked)
                    + "; an install through it would change the packages of the checkout it leads to, so remove the"
                    + " link, and the build installs the project's own"
            );
        }
    }

    private List<NodeProject> locked() {
        if (!this.prepares()) {
            return List.of();
        }
        return this.nodeProjects().projects().stream()
            .filter(project -> !project.outside() && project.hasLockfile())
            .toList();
    }
}

package eu.ciechanowiec.airness.maven.node;

import eu.ciechanowiec.airness.maven.RepositoryProjects;
import eu.ciechanowiec.airness.maven.node.project.NodeProjects;
import eu.ciechanowiec.airness.maven.npm.NodeToolchain;
import eu.ciechanowiec.airness.maven.npm.NodeTools;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;
import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugin.logging.Log;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.project.MavenProject;
import org.jspecify.annotations.Nullable;

/**
 * What the node goals that build rather than judge share: the declared node projects, the harness's Node
 * and pnpm, and running pnpm with its output in the build log.
 *
 * <p>These goals are not checks, so {@code airness.enforce} does not reach them and a failure of theirs is a
 * failed build step. Under {@code -DskipTests} the installing goals still run when the module binds
 * airness:node-run, because that goal builds the frontend into the artifact. A module that binds none
 * installs nothing in Skip mode.
 */
public abstract class AbstractNodeMojo extends AbstractMojo {

    @Parameter(defaultValue = "${project}", readonly = true, required = true)
    private @Nullable MavenProject mavenProject;

    /**
     * The module's node project directories, comma-separated and relative to the module.
     */
    @Parameter(property = NodeProjects.PROPERTY)
    private @Nullable String declared;

    /**
     * Whether Maven tests and Airness quality and governance checks are skipped.
     */
    @Parameter(property = "skipTests", defaultValue = "false")
    private boolean skip;

    /**
     * The pinned Node and pnpm, as the toolchain installs them on the path.
     *
     * @param log where to say which were found
     * @return the executables
     * @throws IllegalStateException when the path holds no {@code node} or no {@code pnpm}
     */
    public static NodeTools located(Log log) {
        NodeToolchain toolchain = NodeToolchain.pinned();
        NodeTools tools = toolchain.onPath(Objects.requireNonNullElse(System.getenv("PATH"), ""));
        log.info(toolchain.description() + " of the toolchain, at " + tools.node() + " and " + tools.pnpm());
        return tools;
    }

    /**
     * Writes a command's log into the build log, line by line.
     *
     * @param file the command's log file
     * @param log  the build log
     * @throws UncheckedIOException when the log cannot be read
     */
    public static void replay(Path file, Log log) {
        try (Stream<String> lines = Files.lines(file)) {
            lines.forEach(log::info);
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not read " + file, exception);
        }
    }

    /**
     * Whether the installing goals have work in this module: it is a consumer, it declares a node project, and
     * either the build is not skipping or the module builds a frontend into its artifact.
     *
     * @return whether to install
     */
    protected final boolean prepares() {
        return this.prepares(this.project(), this.nodeProjects());
    }

    /**
     * Whether the installing goals have work in a module of this build, as {@link #prepares()} answers for the one
     * being built.
     *
     * @param module       the module
     * @param nodeProjects the node projects it declares
     * @return whether they install there
     */
    final boolean prepares(MavenProject module, NodeProjects nodeProjects) {
        return !RepositoryProjects.harnessParent(module)
            && !nodeProjects.none()
            && (!this.skip || NodeProjects.buildsWithNodeRun(module.getBuildPlugins()));
    }

    /**
     * The toolchain's Node and pnpm.
     *
     * @return the executables
     * @throws MojoExecutionException when the path holds no pinned Node or pnpm
     */
    protected final NodeTools tools() throws MojoExecutionException {
        try {
            return located(this.getLog());
        } catch (IllegalStateException exception) {
            throw new MojoExecutionException(exception.getMessage(), exception);
        }
    }

    /**
     * Runs pnpm in a directory, replays its output, and fails the build on a nonzero exit.
     *
     * @param tools     the executables
     * @param arguments the pnpm arguments
     * @param directory the working directory
     * @param log       where the output goes
     * @throws MojoExecutionException when pnpm cannot be started or outlives its timeout
     * @throws MojoFailureException   when pnpm exits nonzero
     */
    protected final void pnpm(
        NodeTools tools, List<String> arguments, Path directory, Path log
    ) throws MojoExecutionException, MojoFailureException {
        String described = "pnpm " + String.join(" ", arguments) + " in " + directory;
        this.getLog().info("Running " + described);
        int exit = exit(tools, arguments, directory, log);
        replay(log, this.getLog());
        if (exit != 0) {
            throw new MojoFailureException(described + " exited " + exit + "; its output is above and in " + log);
        }
    }

    private static int exit(
        NodeTools tools, List<String> arguments, Path directory, Path log
    ) throws MojoExecutionException {
        try {
            return tools.pnpm(arguments, directory, log);
        } catch (IOException exception) {
            throw new MojoExecutionException(
                "Could not run pnpm " + String.join(" ", arguments) + " in " + directory, exception
            );
        }
    }

    /**
     * The node projects the module declares.
     *
     * @return the declared projects
     */
    protected final NodeProjects nodeProjects() {
        return NodeProjects.of(this.project().getBasedir().toPath(), this.declared);
    }

    /**
     * The module's build directory, beneath which every node project's results go.
     *
     * @return the build directory
     */
    protected final Path buildDirectory() {
        return Path.of(this.project().getBuild().getDirectory());
    }

    /**
     * The module being built.
     *
     * @return the project
     */
    protected final MavenProject project() {
        return Objects.requireNonNull(this.mavenProject, "Maven did not inject the current project");
    }
}

package eu.ciechanowiec.airness.maven.node;

import eu.ciechanowiec.airness.maven.RepositoryProjects;
import eu.ciechanowiec.airness.maven.node.project.NodeProjects.NodeProject;
import eu.ciechanowiec.airness.maven.npm.NodeTools;
import java.util.List;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;

/**
 * Applies the formatters of every declared node project, {@code airness-node format}, when the build is asked to
 * shape its sources.
 *
 * <p>An ordinary build only reports what Biome, ESLint and Stylelint would rewrite, through the node gates. This
 * goal applies it under the switch that rewrites the Java sources too, {@code airness.source.formatting.apply},
 * which only the parent's {@code format} profile sets, so {@code mvn process-resources -Pformat} shapes every
 * source of a module, scripts and stylesheets as well as Java and templates, and the gates of the same build
 * confirm the apply landed. It does nothing in a module that declares no node project.
 */
@Mojo(name = "node-format", defaultPhase = LifecyclePhase.PROCESS_RESOURCES, threadSafe = true)
public final class NodeFormatMojo extends AbstractNodeMojo {

    private static final List<String> FORMAT = List.of("exec", "airness-node", "format");

    /**
     * Whether to rewrite the sources, which the {@code format} profile alone sets.
     */
    @Parameter(property = "airness.source.formatting.apply", defaultValue = "false")
    private boolean apply;

    @Override
    public void execute() throws MojoExecutionException, MojoFailureException {
        if (!this.apply || RepositoryProjects.harnessParent(this.project()) || this.nodeProjects().none()) {
            return;
        }
        NodeTools tools = this.tools();
        for (NodeProject project : this.nodeProjects().projects()) {
            this.pnpm(tools, FORMAT, project.directory(), project.logs(this.buildDirectory()).resolve("format.log"));
        }
    }
}

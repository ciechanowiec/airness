package eu.ciechanowiec.airness.maven.report;

import java.util.List;
import java.util.Map;
import lombok.experimental.UtilityClass;
import org.eclipse.aether.artifact.DefaultArtifact;
import org.eclipse.aether.graph.DefaultDependencyNode;

/**
 * Resolved build tools and the nodes of their dependency graphs.
 */
@UtilityClass
final class PluginGraphs {

    static PluginResolution resolution(String module, String root) {
        return new PluginResolution(
            module, new DefaultArtifact(root), List.of(new DefaultArtifact("example:library:1.0")), Map.of()
        );
    }

    static DefaultDependencyNode node(String coordinate) {
        return new DefaultDependencyNode(new DefaultArtifact(coordinate));
    }
}

package eu.ciechanowiec.airness.governance.maven;

import java.util.stream.IntStream;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * Reads the declarations of a project model that pin an artifact outside its dependencies and plugins: the
 * build extensions and the {@code artifactItem} entries a plugin's configuration names.
 *
 * <p>{@link DeclaredCoordinates} does not return them, so the licence and freshness checks that read its
 * coordinates are unchanged. The shape follows Maven's own: an extension is one of a {@code build} of the
 * project or of a profile, and an artifact item is one of a declared plugin's configuration, written at the
 * plugin level or in one of its executions. The same tags elsewhere in a plugin's arbitrary configuration name
 * nothing Maven resolves for the project, and are not read.
 */
@UtilityClass
final class PinnedArtifacts {

    /**
     * Every build extension a project model declares, its profiles included. The {@code .mvn/extensions.xml}
     * entries are no part of a project model and are read by {@link MavenExtensions}.
     *
     * @param root the root element of the project model
     * @return the extension declarations
     */
    static Stream<Node> extensions(Element root) {
        return elements(root, "extension").filter(PinnedArtifacts::buildExtension);
    }

    /**
     * Every artifact a declared plugin's configuration names as an {@code artifactItem}, such as one the
     * dependency plugin copies or unpacks, at the plugin level or in one of its executions.
     *
     * @param root the root element of the project model
     * @return the artifact item declarations
     */
    static Stream<Node> artifactItems(Element root) {
        return elements(root, "artifactItem").filter(PinnedArtifacts::artifactItem);
    }

    private static boolean buildExtension(Node node) {
        Node extensions = node.getParentNode();
        Node build = extensions.getParentNode();
        return DeclaredCoordinates.named(extensions, "extensions")
            && DeclaredCoordinates.named(build, "build")
            && DeclaredCoordinates.projectOrProfile(build.getParentNode());
    }

    private static boolean artifactItem(Node node) {
        Node items = node.getParentNode();
        Node configuration = items.getParentNode();
        boolean configured = DeclaredCoordinates.named(items, "artifactItems")
            && DeclaredCoordinates.named(configuration, "configuration");
        return configured && pluginConfiguration(configuration.getParentNode());
    }

    private static boolean pluginConfiguration(Node owner) {
        return declaredPlugin(owner) || executionOfPlugin(owner);
    }

    private static boolean executionOfPlugin(Node node) {
        Node executions = node.getParentNode();
        return DeclaredCoordinates.named(node, "execution")
            && DeclaredCoordinates.named(executions, "executions")
            && declaredPlugin(executions.getParentNode());
    }

    private static boolean declaredPlugin(Node node) {
        return DeclaredCoordinates.named(node, "plugin") && DeclaredCoordinates.PluginDeclaration.matches(node);
    }

    private static Stream<Node> elements(Element root, String tag) {
        NodeList nodes = root.getElementsByTagName(tag);
        return IntStream.range(0, nodes.getLength()).mapToObj(nodes::item);
    }
}

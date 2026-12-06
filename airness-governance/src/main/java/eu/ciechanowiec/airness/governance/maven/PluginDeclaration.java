package eu.ciechanowiec.airness.governance.maven;

import lombok.experimental.UtilityClass;
import org.w3c.dom.Node;

/**
 * Recognizes a {@code plugin} element that declares a plugin of the project model: one in the {@code plugins}
 * of a {@code build} or {@code reporting}, or of a build's {@code pluginManagement}, of the project or of one of
 * its profiles. The same tag inside a plugin's arbitrary configuration declares nothing Maven resolves.
 */
@UtilityClass
final class PluginDeclaration {

    /**
     * Whether a {@code plugin} element is a plugin declaration of the project model.
     *
     * @param node the {@code plugin} element
     * @return whether the element declares a plugin of the project or of one of its profiles
     */
    static boolean matches(Node node) {
        Node plugins = node.getParentNode();
        Node owner = plugins.getParentNode();
        return DeclaredCoordinates.named(plugins, "plugins") && (direct(owner) || managed(owner));
    }

    private static boolean direct(Node owner) {
        return (DeclaredCoordinates.named(owner, "build") || DeclaredCoordinates.named(owner, "reporting"))
            && DeclaredCoordinates.projectOrProfile(owner.getParentNode());
    }

    private static boolean managed(Node owner) {
        return DeclaredCoordinates.named(owner, "pluginManagement")
            && DeclaredCoordinates.named(owner.getParentNode(), "build")
            && DeclaredCoordinates.projectOrProfile(owner.getParentNode().getParentNode());
    }
}

package eu.ciechanowiec.airness.governance.maven;

import eu.ciechanowiec.airness.governance.Repository;
import eu.ciechanowiec.airness.governance.Xml;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

/**
 * Requires every version that pins an artifact to read a version property the project declares itself.
 *
 * <p>This is the other half of {@link VersionProperties}, which refuses a version property nothing reads.
 * Together they make the property blocks of a project's poms the whole list of what it pins: a version
 * written in place is a pin the list leaves out, and the same artifact family pinned twice in two places is
 * one a change moves apart. A version is therefore exactly {@code ${name.version}}, or
 * {@code ${project.version}} for a module of the same build, and never a literal or a property with text
 * around it.
 *
 * <p>The property must be declared by the pom or by one of the project's own poms above it. Every Airness
 * parent inherits the harness's root pom, whose properties version the harness's own build, so a project
 * reading one of them would take a version the harness chose and moves for reasons of its own. The caller
 * therefore passes the names the project's poms declare, read up to the Airness parent and not beyond it.
 * A name the project may not declare, one {@link ManagedVersions} protects or one under {@code airness.},
 * is refused as Airness's rather than with a repair that another rule would refuse in turn.
 *
 * <p>The positions read are those that name an artifact: a dependency wherever Maven reads one, a plugin,
 * an annotation processor path, a build extension and an {@code artifactItem} a plugin's configuration
 * names. The project's own version and its parent's are not pins of an artifact the project uses, and a
 * {@code <version>} elsewhere in a configuration, such as the enforcer's {@code requireMavenVersion}, names
 * none. A coordinate {@link ManagedVersions} owns is passed over, since that rule already refuses a version
 * the project writes for it.
 */
@UtilityClass
public final class VersionReferences {

    private static final String PROJECT_VERSION = "project.version";
    private static final String MODEL_PREFIX = "project.";
    private static final Pattern REFERENCE = Pattern.compile("\\$\\{([^${}]+)}");

    /**
     * The names every property block of a pom declares, its profiles included.
     *
     * @param pom raw pom
     * @return the declared property names
     */
    public static Set<String> declaredProperties(Path pom) {
        Element root = Xml.parse(Repository.read(pom)).getDocumentElement();
        return DeclaredCoordinates.propertyBlocks(root)
            .flatMap(block -> PomPropertyOrder.propertyNames(block).stream())
            .collect(Collectors.toUnmodifiableSet());
    }

    /**
     * Every version of a pom that pins an artifact without reading a property the project declares.
     *
     * @param pom      raw pom
     * @param declared the property names the pom and the project's own poms above it declare
     * @return problems ordered by their message
     */
    public static List<String> problems(Path pom, Set<String> declared) {
        Element root = Xml.parse(Repository.read(pom)).getDocumentElement();
        return problems(root, declared).sorted().toList();
    }

    static Stream<String> problems(Element root, Set<String> declared) {
        Stream<Pin> plugins = DeclaredCoordinates.plugins(root)
            .map(node -> new Pin(node, DeclaredCoordinates.MAVEN_PLUGIN_GROUP));
        Stream<Pin> artifacts = Stream.of(
            DeclaredCoordinates.dependencies(root),
            DeclaredCoordinates.paths(root),
            PinnedArtifacts.extensions(root),
            PinnedArtifacts.artifactItems(root)
        ).flatMap(nodes -> nodes).map(node -> new Pin(node, ""));
        return Stream.concat(plugins, artifacts)
            .filter(pin -> !pin.managed())
            .flatMap(pin -> pin.problem(declared).stream())
            .distinct();
    }

    /**
     * A declaration that names an artifact, with the group Maven assumes where the declaration names none.
     *
     * @param declaration  the declaring element
     * @param defaultGroup the group of a declaration that writes no {@code groupId}
     */
    private record Pin(Node declaration, String defaultGroup) {

        boolean managed() {
            String group = group();
            String artifact = artifact();
            return ManagedVersions.coordinates().stream()
                .anyMatch(coordinate -> coordinate.group().equals(group) && coordinate.artifact().equals(artifact));
        }

        Optional<String> problem(Set<String> declared) {
            return Xml.text(this.declaration, "version").flatMap(version -> problem(version, declared));
        }

        private Optional<String> problem(String version, Set<String> declared) {
            Matcher reference = REFERENCE.matcher(version);
            return reference.matches()
                ? referenceProblem(reference.group(1), version, declared)
                : Optional.of(replacement(version));
        }

        private Optional<String> referenceProblem(String name, String version, Set<String> declared) {
            if (PROJECT_VERSION.equals(name) || declaredVersion(name, declared)) {
                return Optional.empty();
            }
            return Optional.of(versionProperty(name) ? undeclared(name) : replacement(version));
        }

        private String undeclared(String name) {
            return airnessOwned(name)
                ? "Version " + coordinate() + " from a property of the project's own; Airness owns ${" + name + '}'
                : "Declare " + name + " in this project's properties for " + coordinate() + "; ${" + name
                    + "} is declared by no pom of the project, so it resolves to no version the project chose";
        }

        private String replacement(String version) {
            return "Replace <version>" + version + "</version> of " + coordinate() + " with ${" + artifact()
                + ".version} declared in this project's properties; every version that pins an artifact reads"
                + " a property of the project's own";
        }

        private String coordinate() {
            return group() + ':' + artifact();
        }

        private String group() {
            return Xml.text(this.declaration, "groupId").orElse(this.defaultGroup);
        }

        private String artifact() {
            return Xml.text(this.declaration, "artifactId").orElse("");
        }

        private static boolean declaredVersion(String name, Set<String> declared) {
            return versionProperty(name) && declared.contains(name);
        }

        private static boolean versionProperty(String name) {
            return name.endsWith(VersionProperties.VERSION_SUFFIX) && !name.startsWith(MODEL_PREFIX);
        }

        // A project may declare no property under the Airness namespace, so every name in it belongs to Airness.
        private static boolean airnessOwned(String name) {
            return name.startsWith(ProjectProperties.NAMESPACE)
                || ManagedVersions.protectedProperties().contains(name);
        }
    }
}

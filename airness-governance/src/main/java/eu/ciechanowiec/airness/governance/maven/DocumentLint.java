package eu.ciechanowiec.airness.governance.maven;

import eu.ciechanowiec.airness.governance.Repository;
import eu.ciechanowiec.airness.governance.Xml;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;
import org.apache.maven.artifact.ArtifactUtils;
import org.apache.maven.artifact.versioning.ComparableVersion;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

/**
 * What a project may decide about the lint of its documents, which the parents bind to every project.
 *
 * <p>adocent lints every {@code README.adoc} of a repository, and the project's own {@code adocent.yaml} settles
 * its rules. The version of the plugin is the one version of a harness plugin a project may choose, because a
 * document answers to the guideline of the adocent it was written with, so a project may move ahead of the
 * harness. The version the harness pins is the lowest one, which keeps the rules of an earlier release from
 * standing in for the ones the harness vouches for.
 */
@UtilityClass
public final class DocumentLint {

    /**
     * The plugin that lints the documents.
     */
    static final String PLUGIN = "adocent-maven-plugin";

    /**
     * The property that versions the plugin, which a project may raise.
     */
    public static final String VERSION = PLUGIN + ".version";

    static final String EXECUTION = "airness-documents";

    /*
     * The root project of adocent itself. Its settings name the version under development, which the plugin the
     * harness pins refuses, and only its own build produces that version. Its tests lint its documents instead.
     */
    private static final String SOURCE = "adocent-reactor";

    /*
     * A version adocent releases or its SNAPSHOT: no range, no reference to another property, no word such as
     * LATEST, and no timestamp or other qualifier, which Maven would order after the release it precedes.
     */
    private static final Pattern EXACT = Pattern.compile("[0-9]+(?:\\.[0-9]+)*(?:-SNAPSHOT)?");

    private static final String RELEASED = "; a released project takes no SNAPSHOT";

    /**
     * Every version of the plugin a raw pom declares that a project may not choose.
     *
     * @param pom       raw child pom
     * @param pinned    the version the harness pins
     * @param snapshots whether the project may take a SNAPSHOT, which a released project may not
     * @return problems in the order the pom declares the versions
     */
    public static List<String> problems(Path pom, String pinned, boolean snapshots) {
        Element root = Xml.parse(Repository.read(pom)).getDocumentElement();
        return DeclaredCoordinates.propertyBlocks(root)
            .flatMap(DocumentLint::declared)
            .filter(version -> !accepted(version, pinned, snapshots))
            .map(version -> problem(version, pinned) + (unreleased(version, snapshots) ? RELEASED : ""))
            .toList();
    }

    /**
     * Whether a project file is the root of adocent itself, whose build cannot run the plugin it produces.
     *
     * <p>The project has to write its group out, because every project that inherits an Airness parent directly
     * inherits the group of adocent with it.
     *
     * @param root the project element
     * @return whether the project may leave the inherited lint out
     */
    static boolean exempt(Node root) {
        return ManagedVersions.AIRNESS_GROUP.equals(Xml.text(root, "groupId").orElse(""))
            && SOURCE.equals(Xml.text(root, "artifactId").orElse(""));
    }

    private static String problem(String version, String pinned) {
        return "Set " + VERSION + " to an exact version of at least " + pinned + " instead of " + version;
    }

    private static boolean unreleased(String version, boolean snapshots) {
        return !snapshots && ArtifactUtils.isSnapshot(version);
    }

    private static boolean accepted(String version, String pinned, boolean snapshots) {
        return EXACT.matcher(version).matches() && !unreleased(version, snapshots)
            && new ComparableVersion(version).compareTo(new ComparableVersion(pinned)) >= 0;
    }

    private static Stream<String> declared(Node block) {
        return IntStream.range(0, block.getChildNodes().getLength())
            .mapToObj(index -> block.getChildNodes().item(index))
            .filter(property -> VERSION.equals(property.getNodeName()))
            .map(property -> property.getTextContent().strip());
    }
}

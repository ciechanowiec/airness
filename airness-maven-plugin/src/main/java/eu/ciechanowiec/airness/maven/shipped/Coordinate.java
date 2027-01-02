package eu.ciechanowiec.airness.maven.shipped;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.regex.Pattern;
import org.apache.maven.artifact.Artifact;

/**
 * The coordinate of a Maven artifact, as an SBOM component states it.
 *
 * @param group      the group
 * @param artifact   the artifact
 * @param type       the type, such as {@code jar}
 * @param classifier the classifier, empty when it has none
 * @param version    the resolved version
 * @param base       the version the POM names, which for a deployed snapshot differs from the resolved one
 */
public record Coordinate(
    String group, String artifact, String type, String classifier, String version, String base
) {

    private static final Pattern CLASSIFIER = Pattern.compile("[?&]classifier=([^&#]*)");
    private static final String GROUP = "group";
    private static final String ARTIFACT = "name";
    private static final String TYPE = "type";
    private static final String QUALIFIER = "classifier";
    private static final String VERSION = "version";
    private static final String BASE = "baseVersion";

    static Coordinate of(Artifact artifact) {
        return new Coordinate(
            artifact.getGroupId(), artifact.getArtifactId(), Optional.ofNullable(artifact.getType()).orElse("jar"),
            Optional.ofNullable(artifact.getClassifier()).orElse(""), artifact.getVersion(), artifact.getBaseVersion()
        );
    }

    static Optional<Coordinate> of(JsonNode written) {
        return Optional.of(written).filter(JsonNode::isObject).map(
            node -> new Coordinate(
                node.path(GROUP).asText(), node.path(ARTIFACT).asText(), node.path(TYPE).asText(),
                node.path(QUALIFIER).asText(), node.path(VERSION).asText(), node.path(BASE).asText()
            )
        );
    }

    ObjectNode json(ObjectNode owner) {
        return owner.objectNode().put(GROUP, this.group).put(ARTIFACT, this.artifact).put(TYPE, this.type)
            .put(QUALIFIER, this.classifier).put(VERSION, this.version).put(BASE, this.base);
    }

    /**
     * The package URL, as the CycloneDX Maven plugin writes it.
     *
     * @return the package URL
     */
    public String purl() {
        String qualifier = this.classifier.isEmpty() ? "" : "classifier=" + this.classifier + '&';
        return "pkg:maven/" + this.group + '/' + this.artifact + '@'
            + URLEncoder.encode(this.base, StandardCharsets.UTF_8) + '?' + qualifier + "type=" + this.type;
    }

    /**
     * Whether an SBOM component is this artifact: the same group, name, version and classifier.
     *
     * @param component the component
     * @return whether the component names the artifact
     */
    boolean names(JsonNode component) {
        String named = classifier(component);
        String stated = component.path(VERSION).asText();
        boolean artifactNamed = component.path(GROUP).asText().equals(this.group)
            && component.path(ARTIFACT).asText().equals(this.artifact);
        boolean versionNamed = stated.equals(this.version) || stated.equals(this.base);
        return artifactNamed && versionNamed && named.equals(this.classifier);
    }

    /**
     * The file name a component's archive has in a repository.
     *
     * @param component the SBOM component
     * @return the artifact, version and classifier, joined as Maven joins them
     */
    static String archive(JsonNode component) {
        String classifier = classifier(component);
        return component.path(ARTIFACT).asText() + '-' + component.path(VERSION).asText()
            + (classifier.isEmpty() ? "" : '-' + classifier) + ".jar";
    }

    private static String classifier(JsonNode component) {
        return CLASSIFIER.matcher(component.path("purl").asText()).results().findFirst()
            .map(found -> URLDecoder.decode(found.group(1), StandardCharsets.UTF_8)).orElse("");
    }
}

package eu.ciechanowiec.airness.maven.shipped;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import eu.ciechanowiec.airness.maven.npm.ShippedPackage;
import eu.ciechanowiec.airness.maven.report.evidence.PackageUrl;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import org.apache.maven.artifact.Artifact;

/**
 * One component of the components file as the SBOM lists it.
 *
 * @param kind       the component's kind: a Maven artifact, an npm package or a file
 * @param name       the name the notices give it, which for an npm package is its package URL
 * @param license    the license expression its supplier declares
 * @param file       the name and the digest of a declared file, both empty for anything else
 * @param coordinate the coordinate of a Maven artifact
 * @param carrier    the sibling module that brings the component, empty when the module itself does
 * @param edges      where an npm package stands in its dependency graph
 */
public record ListedComponent(
    String kind, String name, String license, DeclaredBytes file, Optional<Coordinate> coordinate,
    Optional<Coordinate> carrier, ShippedPackage.Edges edges
) {

    private static final String FILE_REFERENCE = "file:";
    private static final String VERSION = "version";
    private static final String COORDINATE = "coordinate";
    private static final String CARRIER = "carrier";

    /**
     * Reads an entry of the components file.
     *
     * @param entry the entry
     * @return the component
     */
    static ListedComponent of(JsonNode entry) {
        return new ListedComponent(
            entry.path(GeneratedNotices.KIND).asText(), entry.path(GeneratedNotices.NAME).asText(),
            entry.path(GeneratedNotices.DECLARED).asText(),
            new DeclaredBytes(
                entry.path(GeneratedNotices.FILE_NAME).asText(), entry.path(GeneratedNotices.DIGEST).asText()
            ),
            Coordinate.of(entry.path(COORDINATE)), Coordinate.of(entry.path(CARRIER)),
            new ShippedPackage.Edges(
                entry.path(ShippedPackage.Edges.DIRECT).asBoolean(), entry.path(ShippedPackage.Edges.REQUIRES)
                    .valueStream().map(JsonNode::asText).toList()
            )
        );
    }

    static ObjectNode coordinate(ObjectNode location, Artifact artifact) {
        location.set(COORDINATE, Coordinate.of(artifact).json(location));
        return location;
    }

    static void carrier(ObjectNode location, Optional<Artifact> sibling) {
        sibling.map(Coordinate::of).ifPresent(carrier -> location.set(CARRIER, carrier.json(location)));
    }

    static void edges(ObjectNode location, ShippedPackage.Edges edges, Optional<Artifact> sibling) {
        ArrayNode requires = location.put(ShippedPackage.Edges.DIRECT, edges.direct()).putArray(
            ShippedPackage.Edges.REQUIRES
        );
        edges.requires().forEach(requires::add);
        carrier(location, sibling);
    }

    /**
     * What the SBOM references the component by.
     *
     * @return the package URL, or a reference made of the file's name
     */
    String reference() {
        return this.coordinate.map(Coordinate::purl)
            .orElseGet(() -> GeneratedNotices.NPM.equals(this.kind) ? this.name : FILE_REFERENCE + this.name);
    }

    /**
     * The component as a dependency of the module that brings it, which an npm package only another package requires is
     * not.
     *
     * @return the component's reference, or nothing
     */
    Stream<String> beneathModule() {
        return Stream.of(this.reference())
            .filter(_ -> this.edges.direct() || !GeneratedNotices.NPM.equals(this.kind));
    }

    /**
     * Whether an SBOM component is this one.
     *
     * @param component the SBOM component
     * @return whether it has this one's reference or, for a Maven artifact, its coordinate, or is the gem a
     *         declaration of the module names
     */
    boolean named(JsonNode component) {
        return this.reference().equals(component.path(CycloneDx.REFERENCE).asText())
            || this.coordinate.filter(each -> each.names(component)).isPresent() || this.gem(component);
    }

    // The declaration <gem>.gem describes a gem the SBOM lists by its package URL, the platform a qualifier of it.
    private boolean gem(JsonNode component) {
        String[] purl = component.path("purl").asText().split("[?]platform=", 2);
        String platform = purl.length > 1 ? '-' + purl[1] : "";
        String declaration = component.path(GeneratedNotices.NAME).asText() + '-' + component.path(VERSION).asText()
            + platform + ".gem";
        return purl[0].startsWith("pkg:gem/") && declaration.equals(this.name);
    }

    /**
     * The CycloneDX component, its keys in the order the CycloneDX Maven plugin writes them.
     *
     * @return the component
     */
    Map<String, Object> component() {
        Map<String, Object> component = new LinkedHashMap<>();
        boolean bare = GeneratedNotices.FILE.equals(this.kind);
        component.put("type", bare ? GeneratedNotices.FILE : "library");
        component.put(CycloneDx.REFERENCE, this.reference());
        this.coordinate.ifPresent(each -> component.put("group", each.group()));
        component.putAll(this.identity());
        if (!this.file.digest().isEmpty()) {
            component.put("hashes", List.of(Map.of("alg", "SHA-256", "content", this.file.digest())));
        }
        List<Map<String, Object>> licenses = ReportLicenseChoice.from(List.of(this.license));
        if (!licenses.isEmpty()) {
            component.put("licenses", licenses);
        }
        if (!bare) {
            component.put("purl", this.reference());
        }
        return component;
    }

    // The name and the version, and for an npm package the scope as its group, as the npm SBOM writes it.
    private Map<String, Object> identity() {
        Map<String, Object> identity = new LinkedHashMap<>();
        if (this.coordinate.isPresent()) {
            identity.put(GeneratedNotices.NAME, this.coordinate.get().artifact());
            identity.put(VERSION, this.coordinate.get().version());
        } else if (GeneratedNotices.NPM.equals(this.kind)) {
            PackageUrl npm = PackageUrl.parse(this.name);
            identity.put("group", npm.namespace());
            identity.put(GeneratedNotices.NAME, npm.name());
            identity.put(VERSION, npm.version());
            identity.values().removeIf(""::equals);
        } else {
            identity.put(GeneratedNotices.NAME, this.name);
        }
        return identity;
    }

    /**
     * What identifies a declared file inside an archive.
     *
     * @param name   its file name
     * @param digest its SHA-256, which only a file the repository holds has
     */
    public record DeclaredBytes(String name, String digest) {
    }
}

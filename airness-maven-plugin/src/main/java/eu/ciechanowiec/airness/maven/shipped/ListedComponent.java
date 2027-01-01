package eu.ciechanowiec.airness.maven.shipped;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import eu.ciechanowiec.airness.maven.npm.CarriedPlace;
import eu.ciechanowiec.airness.maven.npm.ShippedPackage;
import eu.ciechanowiec.airness.maven.report.evidence.CycloneDx;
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
 * @param license    the license expression its supplier declares, or the one its license file was recognized as
 * @param file       the name and the digest of a declared file, both empty for anything else
 * @param coordinate the coordinate of a Maven artifact
 * @param carrier    the sibling module that brings the component, empty when the module itself does
 * @param edges      where an npm package stands in its dependency graph
 */
public record ListedComponent(
    String kind, String name, String license, DeclaredBytes file, Optional<Coordinate> coordinate,
    Optional<Coordinate> carrier, ShippedPackage.Edges edges
) {

    /**
     * What the reference of a declared file starts with.
     */
    public static final String FILE_REFERENCE = "file:";

    private static final String VERSION = "version";
    private static final String COORDINATE = "coordinate";
    private static final String CARRIER = "carrier";
    private static final String LOCATION = "location";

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
            edges(entry)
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
        edges.carried().ifPresent(
            carried -> location.putObject(CarriedPlace.FIELD).put(LOCATION, carried.location())
                .put(CycloneDx.CONCLUDED, carried.concluded())
        );
        carrier(location, sibling);
    }

    private static ShippedPackage.Edges edges(JsonNode entry) {
        JsonNode carried = entry.path(CarriedPlace.FIELD);
        return new ShippedPackage.Edges(
            entry.path(ShippedPackage.Edges.DIRECT).asBoolean(), entry.path(ShippedPackage.Edges.REQUIRES)
                .valueStream().map(JsonNode::asText).toList(),
            List.of(), Optional.of(carried).filter(JsonNode::isObject).map(
                place -> CarriedPlace.read(
                    entry.path(GeneratedNotices.NAME).asText(), place.path(LOCATION).asText(),
                    place.path(CycloneDx.CONCLUDED).asBoolean()
                )
            )
        );
    }

    // A license read from the text of a license file is a conclusion of this build rather than the supplier's word.
    private static Map<String, Object> concluded(Map<String, Object> choice) {
        Map<String, Object> concluded = new LinkedHashMap<>();
        choice.forEach(
            (form, license) -> {
                if (license instanceof Map<?, ?> named) {
                    Map<Object, Object> marked = new LinkedHashMap<>(named);
                    marked.put(CycloneDx.ACKNOWLEDGEMENT, CycloneDx.CONCLUDED);
                    concluded.put(form, marked);
                } else {
                    concluded.put(form, license);
                    concluded.put(CycloneDx.ACKNOWLEDGEMENT, CycloneDx.CONCLUDED);
                }
            }
        );
        return concluded;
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
        List<Map<String, Object>> licenses = this.licenses();
        if (!licenses.isEmpty()) {
            component.put("licenses", licenses);
        }
        if (!bare) {
            component.put("purl", this.reference());
        }
        this.edges.carried().ifPresent(
            place -> component.put(
                "properties",
                List.of(Map.of(GeneratedNotices.NAME, CarriedPlace.PROPERTY, "value", place.location()))
            )
        );
        return component;
    }

    private List<Map<String, Object>> licenses() {
        List<Map<String, Object>> declared = ReportLicenseChoice.from(List.of(this.license));
        return this.edges.carried().filter(CarriedPlace::concluded).isPresent()
            ? declared.stream().map(ListedComponent::concluded).toList() : declared;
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

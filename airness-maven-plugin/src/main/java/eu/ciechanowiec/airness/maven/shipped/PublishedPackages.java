package eu.ciechanowiec.airness.maven.shipped;

import com.fasterxml.jackson.databind.JsonNode;
import eu.ciechanowiec.airness.governance.notices.ThirdPartyNotices;
import eu.ciechanowiec.airness.maven.npm.CarriedPlace;
import eu.ciechanowiec.airness.maven.npm.ShippedPackage;
import eu.ciechanowiec.airness.maven.report.evidence.CycloneDx;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import lombok.SneakyThrows;
import lombok.experimental.UtilityClass;

/**
 * The npm packages a published module's SBOM lists, which carry no license file, since an SBOM quotes none.
 */
@UtilityClass
final class PublishedPackages {

    private static final String PREFIX = "pkg:npm/";
    private static final String PURL = "purl";

    /**
     * Reads the npm packages of an SBOM.
     *
     * @param sbom the CycloneDX document
     * @return the packages, in the document's order
     */
    static List<ShippedPackage> of(JsonNode sbom) {
        Map<String, List<String>> edges = sbom.path("dependencies").valueStream().collect(
            Collectors.toUnmodifiableMap(
                entry -> entry.path("ref").asText(),
                entry -> entry.path("dependsOn").valueStream().map(JsonNode::asText).toList(), (first, _) -> first
            )
        );
        List<String> direct = edges.getOrDefault(
            sbom.path("metadata").path("component").path(CycloneDx.REFERENCE).asText(), List.of()
        );
        return sbom.path("components").valueStream()
            .filter(component -> component.path(PURL).asText().startsWith(PREFIX))
            .map(component -> published(component, direct, edges)).toList();
    }

    /**
     * Whether a library's own notices name an npm package, which stands on a line of its own in the package's section.
     *
     * @param archive   the library's archive
     * @param directory the directory of its notices
     * @return whether the archive carries such notices
     */
    @SneakyThrows
    static boolean named(Path archive, String directory) {
        try (ZipFile zip = new ZipFile(archive.toFile())) {
            Optional<ZipEntry> notices = Optional.ofNullable(zip.getEntry(directory + ThirdPartyNotices.FILE));
            return notices.isPresent() && ReportNotices.text(archive, zip, notices.get()).stream()
                .flatMap(String::lines).map(String::strip).anyMatch(line -> line.startsWith(PREFIX));
        }
    }

    private static ShippedPackage published(
        JsonNode component, List<String> direct, Map<String, List<String>> edges
    ) {
        String purl = component.path(PURL).asText();
        String group = component.path("group").asText();
        String scope = group.isEmpty() ? "" : group + '/';
        return new ShippedPackage(
            ".", scope + component.path("name").asText(), component.path("version").asText(), purl, license(component),
            Map.of(), new ShippedPackage.Edges(
                direct.contains(purl), edges.getOrDefault(purl, List.of()), List.of(), carried(component, purl)
            )
        );
    }

    private static Optional<CarriedPlace> carried(JsonNode component, String purl) {
        boolean concluded = component.path("licenses").valueStream()
            .flatMap(choice -> Stream.of(choice, choice.path("license")))
            .anyMatch(license -> CycloneDx.CONCLUDED.equals(license.path(CycloneDx.ACKNOWLEDGEMENT).asText()));
        return component.path("properties").valueStream()
            .filter(property -> CarriedPlace.PROPERTY.equals(property.path("name").asText())).findFirst()
            .map(property -> CarriedPlace.read(purl, property.path("value").asText(), concluded));
    }

    private static String license(JsonNode component) {
        return component.path("licenses").valueStream().flatMap(
            choice -> Stream.of(
                choice.path("expression"), choice.path("license").path("id"), choice.path("license").path("name")
            ).map(JsonNode::asText).filter(text -> !text.isEmpty()).limit(1)
        ).collect(Collectors.joining(" OR "));
    }
}

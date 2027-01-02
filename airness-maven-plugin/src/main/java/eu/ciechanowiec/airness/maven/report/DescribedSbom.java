package eu.ciechanowiec.airness.maven.report;

import eu.ciechanowiec.airness.governance.software.SoftwareProject;
import eu.ciechanowiec.airness.maven.AirnessCoordinates;
import eu.ciechanowiec.airness.maven.report.evidence.CycloneDx;
import eu.ciechanowiec.airness.maven.report.evidence.ReportJson;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import lombok.experimental.UtilityClass;

/**
 * The aggregate inventory with what it describes, when it was generated and by what.
 */
@UtilityClass
final class DescribedSbom {

    /**
     * Adds the metadata to an assembled inventory.
     *
     * @param sbom      the inventory
     * @param product   the product it describes
     * @param generated when it was generated, in UTC
     * @return the whole document
     */
    static String of(String sbom, SoftwareProject product, String generated) {
        Map<String, Object> document = new LinkedHashMap<>(ReportSbom.plain(ReportJson.parse(sbom)));
        document.put(
            "metadata", Map.of(
                "timestamp", generated, "tools", Map.of(CycloneDx.COMPONENTS, List.of(tool())), "component",
                Map.of("type", "application", "name", product.name(), "version", product.version())
            )
        );
        String json = ReportJson.encode(document);
        ReportSbom.validateAggregate(json);
        return json;
    }

    private static Map<String, Object> tool() {
        String version = DescribedSbom.class.getPackage().getImplementationVersion();
        return Map.of(
            "type", "application", "group", AirnessCoordinates.GROUP, "name", AirnessCoordinates.PLUGIN, "version",
            Objects.requireNonNullElse(version, "unpackaged")
        );
    }
}

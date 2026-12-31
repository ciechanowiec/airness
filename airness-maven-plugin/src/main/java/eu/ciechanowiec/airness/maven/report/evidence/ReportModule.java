package eu.ciechanowiec.airness.maven.report.evidence;

import eu.ciechanowiec.airness.governance.report.ReportAdvisory;
import eu.ciechanowiec.airness.governance.report.ReportImagePackage;
import eu.ciechanowiec.airness.governance.report.ReportPackage;
import eu.ciechanowiec.airness.governance.software.SoftwareImage;
import java.util.List;
import java.util.Map;

/**
 * Evidence collected after one module has completed its package phase.
 *
 * @param coordinate module identity
 * @param packages   resolved dependencies and build tools
 * @param advisories findings from that module's scanner
 * @param evidence   exact per-module SBOM and scanner provenance
 * @param repairs    what the module does about the open findings its shipped images hold
 * @param images     every package the module's shipped images hold
 * @param shipped    the images the module ships
 */
public record ReportModule(
    String coordinate, List<ReportPackage> packages, List<ReportAdvisory> advisories,
    Map<String, String> evidence, List<String> repairs, List<ReportImagePackage> images,
    List<SoftwareImage> shipped
) {

    /**
     * The evidence key of the state of the National Vulnerability Database that the scan read.
     */
    public static final String NVD_STATE = "NVD state";

    public ReportModule {
        packages = List.copyOf(packages);
        advisories = List.copyOf(advisories);
        evidence = Map.copyOf(evidence);
        repairs = List.copyOf(repairs);
        images = List.copyOf(images);
        shipped = List.copyOf(shipped);
    }

    /**
     * Evidence of a module that ships no image needing a repair.
     *
     * @param coordinate module identity
     * @param packages   resolved dependencies and build tools
     * @param advisories findings from that module's scanner
     * @param evidence   exact per-module SBOM and scanner provenance
     */
    public ReportModule(
        String coordinate, List<ReportPackage> packages, List<ReportAdvisory> advisories, Map<String, String> evidence
    ) {
        this(coordinate, packages, advisories, evidence, List.of(), List.of(), List.of());
    }
}

package eu.ciechanowiec.airness.governance.software;

import eu.ciechanowiec.airness.governance.report.ReportLicensePolicy;
import java.util.List;

/**
 * Everything a software report states, without a word of its wording.
 *
 * @param project    the project
 * @param components every component, which the SBOM lists too
 * @param licenses   the license texts and the list of allowed licenses
 * @param images     the container images the build creates
 * @param findings   the vulnerabilities the search returned
 * @param source     the source code
 * @param evidence   how the report came to be
 */
public record SoftwareReport(
    SoftwareProject project, List<SoftwareComponent> components, Licenses licenses, List<SoftwareImage> images,
    List<SoftwareFinding> findings, SoftwareSource source, SoftwareEvidence evidence
) {

    public SoftwareReport {
        components = List.copyOf(components);
        images = List.copyOf(images);
        findings = List.copyOf(findings);
    }

    /**
     * What the report states about licenses beside the components.
     *
     * @param policy the list of allowed licenses
     * @param texts  the license texts the included components provide
     */
    public record Licenses(ReportLicensePolicy policy, List<SharedLicense> texts) {

        public Licenses {
            texts = List.copyOf(texts);
        }
    }
}

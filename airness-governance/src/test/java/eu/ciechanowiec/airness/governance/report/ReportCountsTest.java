package eu.ciechanowiec.airness.governance.report;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * The build log counts each vulnerability once, however many packages it reaches.
 */
class ReportCountsTest {

    private static final String ZLIB = "pkg:apk/alpine/zlib@1.3.2-r0";

    @Test
    void countsOneVulnerabilityOfOnePackage() {
        assertEquals(
            "1 vulnerability (1 high)", ReportCounts.vulnerabilities(List.of(advisory("CVE-2026-1", "HIGH", ZLIB)))
        );
    }

    @Test
    void countsAVulnerabilityOfSeveralPackagesOnceAndNamesTheirNumber() {
        assertEquals(
            "2 vulnerabilities (1 critical, 1 low), in 3 package versions,", ReportCounts.vulnerabilities(
                List.of(
                    advisory("CVE-2026-1", "CRITICAL", ZLIB),
                    advisory("CVE-2026-1", "CRITICAL", "pkg:apk/alpine/libcrypto3@3.5.7-r0"),
                    advisory("CVE-2026-2", "LOW", "pkg:apk/alpine/libssl3@3.5.7-r0")
                )
            )
        );
    }

    @Test
    void namesTheOnePackageSeveralVulnerabilitiesReach() {
        assertEquals(
            "2 vulnerabilities (2 medium), in 1 package version,", ReportCounts.vulnerabilities(
                List.of(advisory("CVE-2026-1", "MEDIUM", ZLIB), advisory("CVE-2026-2", "MODERATE", ZLIB))
            )
        );
    }

    private static ReportAdvisory advisory(String identity, String severity, String artifact) {
        return new ReportAdvisory(identity, severity, artifact, "A defect.", Optional.empty(), List.of(), "");
    }
}

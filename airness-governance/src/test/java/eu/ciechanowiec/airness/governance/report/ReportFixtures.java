package eu.ciechanowiec.airness.governance.report;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import lombok.experimental.UtilityClass;

/**
 * Small pieces of evidence the report tests read.
 */
@UtilityClass
final class ReportFixtures {

    static final String ROOT_MODULE = "root";
    static final String MIT = "MIT";
    static final String DIRECT = "Direct";
    static final ReportLicensePolicy POLICY = new ReportLicensePolicy(
        Set.of(MIT, "MPL-2.0"),
        Map.of("MIT License", MIT)
    );

    static ReportAdvisory open(String identity, String severity) {
        return new ReportAdvisory(
            identity, severity, "pkg:maven/group/library@1?type=jar",
            "A parser overflows. It needs a nested input.", Optional.empty(), List.of(), ""
        );
    }

    static ReportAdvisory mitigated(String identity, String severity) {
        return new ReportAdvisory(
            identity, severity, "pkg:maven/group/library@1?type=jar",
            "A parser overflows. It needs a nested input.", Optional.of(
                ReportMitigation.of(
                    "Added 2026-10-13. The parser is absent. Mitigation: Removed with the next upgrade."
                )
            ), List.of(), ""
        );
    }

    static ReportPackage dependency(String license) {
        return new ReportPackage(
            "group:library:jar:1", List.of(license),
            List.of(new ReportUse(ROOT_MODULE, "compile", DIRECT)), Map.of()
        );
    }
}

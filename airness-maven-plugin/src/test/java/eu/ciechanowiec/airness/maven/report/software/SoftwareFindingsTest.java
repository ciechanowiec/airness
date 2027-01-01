package eu.ciechanowiec.airness.maven.report.software;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.governance.report.LicenseClass;
import eu.ciechanowiec.airness.governance.report.ReportAdvisory;
import eu.ciechanowiec.airness.governance.report.ReportMitigation;
import eu.ciechanowiec.airness.governance.report.ReportSeverity;
import eu.ciechanowiec.airness.governance.software.ComponentGroup;
import eu.ciechanowiec.airness.governance.software.SoftwareComponent;
import eu.ciechanowiec.airness.governance.software.SoftwareFinding;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class SoftwareFindingsTest {

    private static final LocalDate TODAY = LocalDate.of(2027, 1, 3);
    private static final String LIBRARY = "org.lib:parser:jar:3.1";
    private static final String TLS = "pkg:apk/alpine/tls@3.5?distro=3.24";
    private static final SoftwareFindings FINDINGS = SoftwareFindings.of(
        Stream.of(LIBRARY, "org.lib:printer:jar:3.1", TLS).map(SoftwareFindingsTest::component).toList(), TODAY
    );

    @Test
    void joinsTheComponentsThatShareARecordedReason() {
        ReportMitigation reason = new ReportMitigation("Never called.", "2026-10-13");
        List<SoftwareFinding> found = FINDINGS.read(
            List.of(
                accepted("pkg:maven/org.lib/parser@3.1?type=jar", reason),
                accepted("pkg:maven/org.lib/printer@3.1?type=jar", reason),
                accepted("bundle.js", new ReportMitigation("Other.", "soon"))
            )
        );
        assertEquals(1, found.size());
        assertEquals(SoftwareFinding.Status.ACCEPTED, found.getFirst().status());
        assertEquals("https://nvd.nist.gov/vuln/detail/CVE-2026-1", found.getFirst().address());
        assertEquals(
            List.of(
                new SoftwareFinding.Account(
                    List.of(LIBRARY, "org.lib:printer:jar:3.1"), "", false, "Never called.", LocalDate.of(2026, 10, 13)
                ), new SoftwareFinding.Account(List.of("bundle.js"), "", false, "Other.", TODAY)
            ), found.getFirst().accounts()
        );
    }

    @Test
    void namesTheBaseThatAFindingWaitsForWithoutItsDigest() {
        ReportMitigation waiting = ReportMitigation.awaiting("node:26@sha256:0a", true, "2027-01-03");
        SoftwareFinding found = FINDINGS.read(
            List.of(
                new ReportAdvisory(
                    "ALPINE-CVE-2026-2", "Unknown", "pkg:apk/alpine/tls@3.5?distro=3.24.1", " ",
                    Optional.of(waiting), List.of("GHSA-aaaa-bbbb-cccc", "CVE-2026-2"), ""
                )
            )
        ).getFirst();
        assertEquals("CVE-2026-2", found.identity());
        assertEquals(SoftwareFinding.Status.AWAITING, found.status());
        assertEquals("", found.description());
        assertEquals(
            List.of(new SoftwareFinding.Account(List.of(TLS), "node:26", true, "", TODAY)), found.accounts()
        );
    }

    @Test
    void ordersBySeverityWithTheUnratedLastAndNamesWhatIsNoComponent() {
        List<SoftwareFinding> found = FINDINGS.read(
            List.of(
                open("GHSA-aaaa-bbbb-cccc", "", "pkg:npm/absent@1.0.0"), open("CVE-2026-4", "LOW", LIBRARY),
                open("OSV-1", "CRITICAL", LIBRARY)
            )
        );
        assertEquals(
            List.of(ReportSeverity.CRITICAL, ReportSeverity.LOW, ReportSeverity.UNRATED),
            found.stream().map(SoftwareFinding::severity).toList()
        );
        assertEquals("https://osv.dev/vulnerability/OSV-1", found.getFirst().address());
        assertEquals("https://github.com/advisories/GHSA-aaaa-bbbb-cccc", found.getLast().address());
        assertEquals(
            "", FINDINGS.read(List.of(open("jquery issue: 11974", "LOW", "bundle.js"))).getFirst().address(),
            "no database has a page for a name in words"
        );
        assertEquals(
            "", FINDINGS.read(List.of(open("CVE-2026-1/{user-home}[x]", "LOW", "bundle.js"))).getFirst().address(),
            "a name can't change the address"
        );
        assertEquals(List.of("absent 1.0.0"), found.getLast().accounts().getFirst().references());
    }

    @Test
    void namesTheComponentThatHoldsAPartNoListNames() {
        SoftwareFinding found = FINDINGS.read(
            List.of(
                new ReportAdvisory(
                    "CVE-2026-5", "HIGH", "pkg:maven/org.inner/client@5.5", "", Optional.empty(), List.of(),
                    "pkg:maven/org.lib/parser@3.1"
                ),
                new ReportAdvisory(
                    "CVE-2026-5", "HIGH", "pkg:maven/org.inner/core@5.3", "", Optional.empty(), List.of(),
                    "pkg:maven/org.lib/absent@1.0"
                )
            )
        ).getFirst();
        assertEquals(Map.of("org.inner:client 5.5", LIBRARY), found.holders());
        assertEquals(
            List.of("org.inner:client 5.5", "org.inner:core 5.3"), found.accounts().getFirst().references()
        );
    }

    private static ReportAdvisory accepted(String artifact, ReportMitigation reason) {
        return new ReportAdvisory(
            "CVE-2026-1", "HIGH", artifact, "A flaw.", Optional.of(reason), List.of(), ""
        );
    }

    private static ReportAdvisory open(String identity, String severity, String artifact) {
        return new ReportAdvisory(identity, severity, artifact, "", Optional.empty(), List.of(), "");
    }

    private static SoftwareComponent component(String reference) {
        return new SoftwareComponent(
            ComponentNames.of(reference).identity(reference), ComponentGroup.INCLUDED, "MIT", LicenseClass.PERMISSIVE,
            true, false, List.of()
        );
    }
}

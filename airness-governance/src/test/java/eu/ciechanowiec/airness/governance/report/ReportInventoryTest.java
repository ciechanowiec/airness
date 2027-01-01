package eu.ciechanowiec.airness.governance.report;

import static eu.ciechanowiec.airness.governance.report.ReportFixtures.DIRECT;
import static eu.ciechanowiec.airness.governance.report.ReportFixtures.MIT;
import static eu.ciechanowiec.airness.governance.report.ReportFixtures.POLICY;
import static eu.ciechanowiec.airness.governance.report.ReportFixtures.ROOT_MODULE;
import static eu.ciechanowiec.airness.governance.report.ReportFixtures.dependency;
import static eu.ciechanowiec.airness.governance.report.ReportFixtures.mitigated;
import static eu.ciechanowiec.airness.governance.report.ReportFixtures.open;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ReportInventoryTest {

    private static final String HIGH = "HIGH";

    @Test
    void failsOnARefusedLicenseAndAnOpenAdvisoryAlone() {
        ReportInventory inventory = new ReportInventory(
            List.of(dependency("GPL-3.0")), List.of(open("CVE-2026-0007", HIGH), mitigated("CVE-2026-0008", HIGH)),
            POLICY
        );
        assertEquals(
            List.of(
                "License outside inherited policy: group:library:jar:1 [GPL-3.0]",
                "Open vulnerability: CVE-2026-0007 in pkg:maven/group/library@1?type=jar"
            ), inventory.failures()
        );
        assertEquals(List.of(), new ReportInventory(List.of(dependency(MIT)), List.of(), POLICY).failures());
    }

    @Test
    void leavesAToolThatRunsAsAContainerUnjudged() {
        ReportPackage tool = new ReportPackage(
            "pkg:docker/hadolint/hadolint@v2.17.0", List.of("GPL-3.0-only"), List.of(ReportUse.tool(ROOT_MODULE)),
            Map.of()
        );
        ReportInventory inventory = new ReportInventory(List.of(tool), List.of(), POLICY);
        assertEquals(LicenseClass.NOT_JUDGED, inventory.classification(tool));
        assertEquals(List.of(), inventory.failures());
    }

    @Test
    void readsEverySeverityOnOneScale() {
        ReportAdvisory moderate = open("CVE-2026-0009", "MODERATE");
        ReportAdvisory medium = open("CVE-2026-0010", "MEDIUM");
        ReportAdvisory high = open("CVE-2026-0011", HIGH);
        assertEquals(
            List.of(high, moderate, medium),
            new ReportInventory(List.of(), List.of(medium, high, moderate), POLICY).advisories()
        );
        assertEquals(ReportSeverity.MEDIUM, ReportSeverity.of(" Moderate "));
        assertEquals(ReportSeverity.HIGH, ReportSeverity.of("important"));
        assertEquals(ReportSeverity.LOW, ReportSeverity.of("NONE"));
        assertEquals(ReportSeverity.UNRATED, ReportSeverity.of("Unknown"));
        assertEquals("Unrated", ReportSeverity.of("").label());
    }

    @Test
    void mergesOneFindingReportedByTwoModules() {
        ReportAdvisory first = open("CVE-2026-0008", HIGH);
        ReportAdvisory second = new ReportAdvisory(
            first.identity(), first.severity(), first.artifact(), first.description(), first.mitigation(),
            List.of("GHSA-aaaa-bbbb-cccc"), ""
        );
        assertEquals(first.key(), second.key());
        assertEquals(List.of("GHSA-aaaa-bbbb-cccc"), first.merge(second).aliases());
    }

    @Test
    void tellsAFindingThatAwaitsAFixFromAMitigatedOne() {
        ReportAdvisory mitigated = mitigated("CVE-2026-0012", HIGH);
        assertTrue(mitigated.mitigated());
        assertFalse(mitigated.awaitingFix());
        ReportAdvisory open = open("CVE-2026-0013", HIGH);
        assertTrue(open.open());
        assertFalse(open.mitigated());
        ReportAdvisory awaiting = open.covered(ReportMitigation.awaiting("alpine:3", true, "2026-10-13"));
        assertTrue(awaiting.awaitingFix());
        assertFalse(awaiting.mitigated());
    }

    @Test
    void shipsOnlyWhatAProductionUseReaches() {
        assertTrue(new ReportUse(ROOT_MODULE, "runtime", DIRECT).production());
        assertTrue(new ReportUse(ROOT_MODULE, ReportUse.PRODUCTION, DIRECT).production());
        assertFalse(new ReportUse(ROOT_MODULE, ReportUse.DEVELOPMENT, DIRECT).production());
        assertFalse(new ReportUse(ROOT_MODULE, ReportUse.EXCLUDED, DIRECT).production());
        assertEquals("Transitive", new ReportUse(ROOT_MODULE, ReportUse.PRODUCTION, "transitive").relationLabel());
        assertEquals("", new ReportUse(ROOT_MODULE, "", "").relationLabel());
    }

    @Test
    void readsTheLicenseOfAPackageAsThePolicyNamesIt() {
        assertEquals("MIT OR MPL-2.0", licensed("MIT License", "MIT", "MPL-2.0").licenseIds(POLICY));
        assertEquals("", licensed().licenseIds(POLICY), "nothing is declared");
        assertEquals("", licensed(" ").licenseIds(POLICY));
    }

    @Test
    void keepsWhatAnImageHoldsApartFromWhatThePolicyJudges() {
        ReportImagePackage zlib = new ReportImagePackage("pkg:apk/alpine/zlib@1.3", List.of("GPL-3.0-only"));
        ReportInventory inventory = new ReportInventory(List.of(), List.of(), POLICY, List.of(zlib));
        assertEquals(List.of("GPL-3.0-only"), inventory.images().getFirst().licenses());
        assertEquals(List.of(), inventory.failures());
    }

    private static ReportPackage licensed(String... licenses) {
        return new ReportPackage(
            "group:library:jar:1", List.of(licenses), List.of(new ReportUse(ROOT_MODULE, "test", DIRECT)),
            Map.of("LICENSE", "Free.")
        );
    }
}

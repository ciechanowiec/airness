package eu.ciechanowiec.airness.governance.report;

import static eu.ciechanowiec.airness.governance.report.ReportFixtures.container;
import static eu.ciechanowiec.airness.governance.report.ReportFixtures.dependency;
import static eu.ciechanowiec.airness.governance.report.ReportFixtures.report;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class LicenseClassTest {

    @Test
    void ordersTheClassesFromPermissiveToNotJudged() {
        assertEquals(
            List.of(
                LicenseClass.PERMISSIVE, LicenseClass.WEAK_COPYLEFT, LicenseClass.OUTSIDE_POLICY,
                LicenseClass.NOT_JUDGED
            ),
            List.of(LicenseClass.values())
        );
    }

    @Test
    void pairsEachReadableLabelWithTheKeyTheReportStylesItBy() {
        assertEquals("Permissive", LicenseClass.PERMISSIVE.label());
        assertEquals("permissive", LicenseClass.PERMISSIVE.key());
        assertEquals("Weak copyleft", LicenseClass.WEAK_COPYLEFT.label());
        assertEquals("weak-copyleft", LicenseClass.WEAK_COPYLEFT.key());
        assertEquals("Outside policy", LicenseClass.OUTSIDE_POLICY.label());
        assertEquals("refused", LicenseClass.OUTSIDE_POLICY.key());
        assertEquals("Not judged", LicenseClass.NOT_JUDGED.label());
        assertEquals("not-judged", LicenseClass.NOT_JUDGED.key());
    }

    @Test
    void rendersEveryClassAsAFilterOptionLegendEntryAndChip() {
        String html = ComplianceReportHtml.render(
            report(
                List.of(dependency("MIT"), dependency("MPL-2.0"), dependency("Proprietary"), container("GPL-3.0-only")),
                List.of()
            )
        );
        for (LicenseClass licenseClass : LicenseClass.values()) {
            assertTrue(
                html.contains("<option value=\"" + licenseClass.key() + "\">" + licenseClass.label() + "</option>"),
                licenseClass::label
            );
            assertTrue(html.contains("<li class=\"key-" + licenseClass.key() + "\">" + licenseClass.label() + ": 1 ("));
            String chip = "<span class=\"chip chip-" + licenseClass.key() + "\">";
            assertTrue(html.contains(chip + licenseClass.label() + "</span>"));
        }
    }

    @Test
    void listsAContainerToolWithoutJudgingItsLicense() {
        ComplianceReport report = report(List.of(dependency("MIT"), container("GPL-3.0-only")), List.of());
        String html = ComplianceReportHtml.render(report);
        assertTrue(report.inventory().withinPolicy(), "a tool that runs as a container is not judged");
        assertTrue(html.contains("<td>hadolint/<wbr>hadolint</td><td><span class=\"mono\">v2.17.0</span></td>"), html);
        assertTrue(html.contains("<code>GPL-3.0-only</code>"));
        assertTrue(html.contains("The 1 package version has a license the policy allows."), "the statement counts one");
        assertTrue(report.csv().contains("\"GPL-3.0-only\",\"Not judged\",\"root\",\"Build\""), report.csv());
        String plain = ComplianceReportHtml.render(report(List.of(dependency("MIT")), List.of()));
        assertFalse(
            plain.contains("<li class=\"key-not-judged\">"), "a report without such a tool names no such class"
        );
    }

    @Test
    void exportsTheReadableLabelToTheCsv() {
        String csv = report(List.of(dependency("MPL-2.0")), List.of()).csv();
        assertTrue(csv.contains(",\"Weak copyleft\","));
    }
}

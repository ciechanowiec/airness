package eu.ciechanowiec.airness.it.browser;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

// A page type only a project's specification reaches is judged by every pass, and a page linked only from a closed
// menu fails the sweep. Each state is a fixture of its own, swept once on first use.
@Tag("browser")
@Tag("browser-evidence")
@ResourceLock("browser")
class BrowserProjectScanTest {

    private static final String COVERAGE_FILE
        = "node_modules/.airness/e2e/test-results/airness-sweep/coverage.txt";

    @Test
    void defectsOnlyOperatingThePageShowsFailItsProjectScan() {
        assertEquals(1, Defects.RUN.status(), Defects.RUN::toString);
    }

    @Test
    void theProjectScanReportsAFaintFocusIndicator() {
        assertTrue(BrowserFixtures.reports(Defects.RUN, "[focus-contrast] /items/one"), Defects.RUN::toString);
    }

    @Test
    void theProjectScanReportsAPointerCursorOnWhatNobodyCanOperate() {
        assertTrue(BrowserFixtures.reports(Defects.RUN, "[pointer-only] /items/one"), Defects.RUN::toString);
    }

    // The fixture's specification also proves that the passes cast no vote on the page they operated.
    @Test
    void aRepairedPageOfTheSameTypePasses() {
        assertEquals(0, Valid.RUN.status(), Valid.RUN::toString);
    }

    @Test
    void theCoverageSummaryNamesThePageTypeEveryPassJudged() {
        assertTrue(Valid.covers("project scan: /items/[slug] by every pass"), Valid.RUN::toString);
    }

    @Test
    void aPageItsAddressDoesNotOpenAgainIsJudgedAtRestAlone() {
        assertTrue(
            Valid.covers("project scan: /steps/[step] at rest alone, because its page was forwarded to / when"),
            Valid.RUN::toString
        );
    }

    @Test
    void aLinkAClosedMenuKeepsInThePageIsDiscovered() {
        assertFalse(BrowserFixtures.reports(Valid.RUN, "only while it is open"), Valid.RUN::toString);
    }

    @Test
    void aPageLinkedOnlyFromAnOpenMenuFails() {
        assertEquals(1, Menu.RUN.status(), Menu.RUN::toString);
    }

    @Test
    void theSummaryNamesTheMenuAndThePageItHides() {
        assertTrue(
            BrowserFixtures.reports(Menu.RUN, "links to /notes/two only while it is open"), Menu.RUN::toString
        );
    }

    private static Consumer recorded(String mode) {
        return BrowserFixtures.committed(
            BrowserFixtures.generated(
                BrowserFixtures.prepared("browser-project-scan-" + mode), "create-project-scan-case", mode
            ),
            mode + " project scan"
        );
    }

    private static final class Defects {

        private static final Execution RUN = BrowserFixtures.swept(
            recorded("defects"), "browser_project_scan_defects"
        );
    }

    private static final class Valid {

        private static final Consumer CONSUMER = recorded("valid");
        private static final Execution RUN = BrowserFixtures.swept(CONSUMER, "browser_project_scan_valid");

        // A sweep that passes prints no coverage summary, so the file it leaves is read.
        private static boolean covers(String line) {
            return CONSUMER.read(COVERAGE_FILE).filter(coverage -> coverage.contains(line)).isPresent();
        }
    }

    private static final class Menu {

        private static final Execution RUN = BrowserFixtures.swept(recorded("menu"), "browser_project_scan_menu");
    }
}

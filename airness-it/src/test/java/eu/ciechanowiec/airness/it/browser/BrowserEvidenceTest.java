package eu.ciechanowiec.airness.it.browser;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import java.util.Map;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

// Real application states prove the upstream motion, clipping, missing-page and completed-scan contracts. Each state
// is a fixture of its own, swept once on first use.
@Tag("browser")
@Tag("browser-evidence")
@ResourceLock("browser")
class BrowserEvidenceTest {

    @Test
    void realMotionClippingAndErrorPageDefectsFail() {
        assertEquals(1, Defects.RUN.status(), Defects.RUN::toString);
    }

    @Test
    void browserSweepReportsClippedTextClipping() {
        assertTrue(BrowserFixtures.reports(Defects.RUN, "[clipped-text] /clipping"), Defects.RUN::toString);
    }

    @Test
    void browserSweepReportsAxeLandmarkMainIsTopLevelNotFound() {
        assertTrue(
            BrowserFixtures.reports(Defects.RUN, "[axe:landmark-main-is-top-level] not-found:"), Defects.RUN::toString
        );
    }

    @Test
    void browserSweepReportsNormalMotion() {
        assertTrue(BrowserFixtures.reports(Defects.RUN, "normal motion):"), Defects.RUN::toString);
    }

    @Test
    void browserSweepReportsFocusDoesNotReturn() {
        assertTrue(BrowserFixtures.reports(Defects.RUN, "focus does not return"), Defects.RUN::toString);
    }

    @Test
    void browserSweepReportsActivationDidNotOpenTheDisclosure() {
        Execution run = Defects.RUN;
        assertTrue(BrowserFixtures.reports(run, "activation did not open the disclosure"), run::toString);
    }

    @Test
    void browserSweepReportsObscuredPointer() {
        assertTrue(BrowserFixtures.reports(Defects.RUN, "[obscured] /pointer"), Defects.RUN::toString);
    }

    @Test
    void browserSweepReportsHoldsFocusButIsNotPerceivable() {
        assertTrue(BrowserFixtures.reports(Defects.RUN, "holds focus but is not perceivable"), Defects.RUN::toString);
    }

    @Test
    void repairedPagesAndCompletedProjectScansPass() {
        assertEquals(0, Valid.RUN.status(), Valid.RUN::toString);
    }

    // Discovery names the route only the project's own scan reaches, long before the summary judges it.
    @Test
    void discoveryNoticesTheRouteOnlyAProjectScanReaches() {
        assertTrue(
            BrowserFixtures.reports(Valid.RUN, "[airness-sweep]   /private/[account]"), Valid.RUN::toString
        );
    }

    @Test
    void anUnexecutedProjectScanFails() {
        assertEquals(1, Unexecuted.RUN.status(), Unexecuted.RUN::toString);
    }

    @Test
    void browserSweepReportsRouteUnexecuted() {
        assertTrue(BrowserFixtures.reports(Unexecuted.RUN, "route-unexecuted"), Unexecuted.RUN::toString);
    }

    private static Consumer recorded(String mode) {
        return BrowserFixtures.committed(
            BrowserFixtures.generated(
                BrowserFixtures.prepared("browser-evidence-" + mode), "create-browser-evidence-case", mode
            ),
            mode + " browser evidence"
        );
    }

    private static final class Defects {

        private static final Execution RUN = BrowserFixtures.swept(recorded("defects"), "browser_evidence_defects");
    }

    private static final class Valid {

        private static final Execution RUN = BrowserFixtures.swept(recorded("valid"), "browser_evidence_valid");
    }

    // Told not to, the fixture's specification leaves the page it visits unswept, so the project scan it declares
    // stays unexecuted.
    private static final class Unexecuted {

        private static final Execution RUN = BrowserFixtures.swept(
            recorded("unexecuted"), "browser_evidence_unexecuted", Map.of("AIRNESS_FIXTURE_SCAN", "no")
        );
    }
}

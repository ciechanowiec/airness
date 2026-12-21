package eu.ciechanowiec.airness.it.browser;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

// Real layout pages swept through the installed harness: first repaired, then each holding its planted defect.
@Tag("browser")
@ResourceLock("browser")
class BrowserLayoutTest {

    private static final String OPEN_DISCLOSURE = "/open-disclosure-overlap @%s (chromium, resting): overlapping text:";
    private static final String CLOSED_SUMMARY = "/closed-summary-overlap @%s (chromium, resting): overlapping text:";
    private static final String CLOSED_BOX = "/closed-disclosure-box @%s (chromium, resting): touching boxes";
    private static final String PHONE = "390x844";
    private static final String DESKTOP = "1280x800";

    @Test
    void realRepairedPagesAndAScannedDynamicRoutePass() {
        assertEquals(0, Repaired.RUN.status(), Repaired.RUN::toString);
    }

    @Test
    void realLayoutDefectsFailTheGate() {
        assertEquals(1, Defects.RUN.status(), Defects.RUN::toString);
    }

    @Test
    void browserSweepReportsAttachedVerify() {
        assertTrue(BrowserFixtures.reports(Defects.RUN, "[attached] /verify"), Defects.RUN::toString);
    }

    @Test
    void browserSweepReportsTextOverlapTextOverlap() {
        assertTrue(BrowserFixtures.reports(Defects.RUN, "[text-overlap] /text-overlap"), Defects.RUN::toString);
    }

    @Test
    void browserSweepReportsOverflowOverflow() {
        assertTrue(BrowserFixtures.reports(Defects.RUN, "[overflow] /overflow"), Defects.RUN::toString);
    }

    @Test
    void browserSweepReportsClippedTextClipped() {
        assertTrue(BrowserFixtures.reports(Defects.RUN, "[clipped-text] /clipped"), Defects.RUN::toString);
    }

    @Test
    void browserSweepReportsClippedTextTruncated() {
        assertTrue(BrowserFixtures.reports(Defects.RUN, "[clipped-text] /truncated"), Defects.RUN::toString);
    }

    @Test
    void browserSweepReportsOffscreenTextOffscreen() {
        assertTrue(BrowserFixtures.reports(Defects.RUN, "[offscreen-text] /offscreen"), Defects.RUN::toString);
    }

    @Test
    void browserSweepReportsExemptionUnexplained() {
        assertTrue(BrowserFixtures.reports(Defects.RUN, "[exemption] /unexplained"), Defects.RUN::toString);
    }

    @Test
    void browserSweepReportsExemptionStale() {
        assertTrue(BrowserFixtures.reports(Defects.RUN, "[exemption] /stale"), Defects.RUN::toString);
    }

    @Test
    void browserSweepReportsOpenDisclosureOverlap390x844ChromiumRestingOverlappingText() {
        assertTrue(BrowserFixtures.reports(Defects.RUN, OPEN_DISCLOSURE.formatted(PHONE)), Defects.RUN::toString);
    }

    @Test
    void browserSweepReportsClosedSummaryOverlap390x844ChromiumRestingOverlappingText() {
        assertTrue(BrowserFixtures.reports(Defects.RUN, CLOSED_SUMMARY.formatted(PHONE)), Defects.RUN::toString);
    }

    @Test
    void browserSweepReportsClosedDisclosureBox390x844ChromiumRestingTouchingBoxes() {
        assertTrue(BrowserFixtures.reports(Defects.RUN, CLOSED_BOX.formatted(PHONE)), Defects.RUN::toString);
    }

    @Test
    void browserSweepReportsOpenDisclosureOverlap1280x800ChromiumRestingOverlappingText() {
        assertTrue(BrowserFixtures.reports(Defects.RUN, OPEN_DISCLOSURE.formatted(DESKTOP)), Defects.RUN::toString);
    }

    @Test
    void browserSweepReportsClosedSummaryOverlap1280x800ChromiumRestingOverlappingText() {
        assertTrue(BrowserFixtures.reports(Defects.RUN, CLOSED_SUMMARY.formatted(DESKTOP)), Defects.RUN::toString);
    }

    @Test
    void browserSweepReportsClosedDisclosureBox1280x800ChromiumRestingTouchingBoxes() {
        assertTrue(BrowserFixtures.reports(Defects.RUN, CLOSED_BOX.formatted(DESKTOP)), Defects.RUN::toString);
    }

    private static final class Repaired {

        private static final Consumer FIXTURE = BrowserFixtures.committed(
            BrowserFixtures.generated(BrowserFixtures.prepared("browser-layout"), "create-layout-pages", "repaired"),
            "repaired layout pages"
        );
        private static final Execution RUN = BrowserFixtures.swept(FIXTURE, "browser_layout_valid");
    }

    // Reading the repaired fixture initializes its holder whole, so the repaired pages are swept before the defects
    // replace them.
    private static final class Defects {

        private static final Execution RUN = BrowserFixtures.swept(
            BrowserFixtures.committed(
                BrowserFixtures.generated(Repaired.FIXTURE, "create-layout-pages", "defects"), "planted layout defects"
            ),
            "browser_layout_defects"
        );
    }
}

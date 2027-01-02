package eu.ciechanowiec.airness.it.browser;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

// Each contract script of airness-node runs its contract in every pinned browser engine, through the pinned browser
// server the e2e gate starts, and fails when an engine breaks it.
@Tag("browser")
@ResourceLock("browser")
class BrowserEnginesTest {

    @Test
    void engineWebglPassesInEveryPinnedEngine() {
        Execution run = BrowserFixtures.contract("engine-webgl");
        assertEquals(0, run.status(), run::toString);
    }

    @Test
    void settleFontsPassesInEveryPinnedEngine() {
        Execution run = BrowserFixtures.contract("settle-fonts");
        assertEquals(0, run.status(), run::toString);
    }

    @Test
    void settleImagesPassesInEveryPinnedEngine() {
        Execution run = BrowserFixtures.contract("settle-images");
        assertEquals(0, run.status(), run::toString);
    }

    @Test
    void scanParityPassesInEveryPinnedEngine() {
        Execution run = BrowserFixtures.contract("scan-parity");
        assertEquals(0, run.status(), run::toString);
    }

    @Test
    void outerWidthsPassesInEveryPinnedEngine() {
        Execution run = BrowserFixtures.contract("outer-widths");
        assertEquals(0, run.status(), run::toString);
    }

    @Test
    void wholePagesPassesInEveryPinnedEngine() {
        Execution run = BrowserFixtures.contract("whole-pages");
        assertEquals(0, run.status(), run::toString);
    }

    @Test
    void scrollbarLoopPassesInEveryPinnedEngine() {
        Execution run = BrowserFixtures.contract("scrollbar-loop");
        assertEquals(0, run.status(), run::toString);
    }

    @Test
    void mainPicturePassesInEveryPinnedEngine() {
        Execution run = BrowserFixtures.contract("main-picture");
        assertEquals(0, run.status(), run::toString);
    }

    @Test
    void fragmentRequestsPassesInEveryPinnedEngine() {
        Execution run = BrowserFixtures.contract("fragment-requests");
        assertEquals(0, run.status(), run::toString);
    }

    @Test
    void refusedFormsPassesInEveryPinnedEngine() {
        Execution run = BrowserFixtures.contract("refused-forms");
        assertEquals(0, run.status(), run::toString);
    }

    @Test
    void signedInSessionPassesInEveryPinnedEngine() {
        Execution run = BrowserFixtures.contract("signed-in-session");
        assertEquals(0, run.status(), run::toString);
    }

    @Test
    void hostileInputPassesInEveryPinnedEngine() {
        Execution run = BrowserFixtures.contract("hostile-input");
        assertEquals(0, run.status(), run::toString);
    }

    @Test
    void tableTextPassesInEveryPinnedEngine() {
        Execution run = BrowserFixtures.contract("table-text");
        assertEquals(0, run.status(), run::toString);
    }

    @Test
    void fieldTextPassesInEveryPinnedEngine() {
        Execution run = BrowserFixtures.contract("field-text");
        assertEquals(0, run.status(), run::toString);
    }

    @Test
    void storyLoadsPassesInEveryPinnedEngine() {
        Execution run = BrowserFixtures.contract("story-loads");
        assertEquals(0, run.status(), run::toString);
    }

    @Test
    void serverLifecyclePassesInEveryPinnedEngine() {
        Execution run = BrowserFixtures.contract("server-lifecycle");
        assertEquals(0, run.status(), run::toString);
    }
}

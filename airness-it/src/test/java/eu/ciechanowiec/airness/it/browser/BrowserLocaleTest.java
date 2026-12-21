package eu.ciechanowiec.airness.it.browser;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

// A locale-root layout and a redirected home must still expose their authored missing-page state. Each state is a
// fixture of its own, swept once on first use.
@Tag("browser")
@Tag("browser-evidence")
@ResourceLock("browser")
class BrowserLocaleTest {

    @Test
    void nestedLandmarksFailInEachMissingPageLayout() {
        assertEquals(1, Defects.RUN.status(), Defects.RUN::toString);
    }

    @Test
    void browserSweepReportsLandmarkMainIsTopLevel() {
        assertTrue(BrowserFixtures.reports(Defects.RUN, "landmark-main-is-top-level"), Defects.RUN::toString);
    }

    @Test
    void browserSweepReportsNotFoundEnAirnessMissingPage() {
        assertTrue(
            BrowserFixtures.reports(Defects.RUN, "not-found:/en/__airness_missing_page__"), Defects.RUN::toString
        );
    }

    @Test
    void browserSweepReportsNotFoundFrAirnessMissingPage() {
        assertTrue(
            BrowserFixtures.reports(Defects.RUN, "not-found:/fr/__airness_missing_page__"), Defects.RUN::toString
        );
    }

    @Test
    void redirectedHomesAndValidErrorLayoutsPass() {
        assertEquals(0, Valid.RUN.status(), Valid.RUN::toString);
    }

    private static Consumer recorded(String mode) {
        return BrowserFixtures.committed(
            BrowserFixtures.generated(
                BrowserFixtures.prepared("browser-locale-" + mode), "create-locale-not-found-case", mode
            ),
            mode + " localized missing pages"
        );
    }

    private static final class Defects {

        private static final Execution RUN = BrowserFixtures.swept(recorded("defects"), "browser_locale_defects");
    }

    private static final class Valid {

        private static final Execution RUN = BrowserFixtures.swept(recorded("valid"), "browser_locale_valid");
    }
}

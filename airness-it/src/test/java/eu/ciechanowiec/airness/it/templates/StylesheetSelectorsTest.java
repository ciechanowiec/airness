package eu.ciechanowiec.airness.it.templates;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("stylesheets")
@ResourceLock("stylesheets")
class StylesheetSelectorsTest {

    private static final String THEME = """
        a:not(.button):not(.rail-item) :not(.crumb):not(.tile-name) {
            color: #2453ff;
        }

        .table :is(th, td) {
            padding: 0.5rem;
        }
        """;

    private static final String PUBLISHED = """
        a:not(.one):not(.two) :not(.three) {
            color: #000000;
        }
        """;

    @Test
    void thePackagedGoalRunsReportOnly() {
        assertEquals(0, Run.REPORT_ONLY.status(), Run.REPORT_ONLY::toString);
    }

    @Test
    void aSelectorBrokenAcrossLinesIsVisibleAtItsFixture() {
        assertTrue(Run.REPORT_ONLY.matches("theme[.]css:1.*a space joins two refusals"), Run.REPORT_ONLY::toString);
    }

    @Test
    void aGroupWrittenInsideSomethingIsLeftAlone() {
        assertFalse(Run.REPORT_ONLY.matches("theme[.]css:5"), Run.REPORT_ONLY::toString);
    }

    @Test
    void aVendorDirectoryIsNoEvidenceThatSomebodyElseWroteIt() {
        assertTrue(Run.REPORT_ONLY.matches("published[.]css:1.*a space joins two refusals"), Run.REPORT_ONLY::toString);
    }

    @Test
    void aSelectorMeaningSomethingElseFailsEnforcement() {
        assertEquals(1, Run.ENFORCEMENT.status(), Run.ENFORCEMENT::toString);
    }

    @Test
    void enforcementNamesTheSelectorAndItsRepair() {
        assertTrue(Run.ENFORCEMENT.matches("theme[.]css.*name the parts in one refusal"), Run.ENFORCEMENT::toString);
    }

    /**
     * The builds every test reads, run once, when the first test reaches them.
     */
    private static final class Run {

        private static final Consumer CONSUMER = Consumer.copy("stylesheet-selectors")
            .write("src/main/resources/static/css/theme.css", THEME)
            .write("src/main/resources/static/vendor/published.css", PUBLISHED);
        private static final Execution REPORT_ONLY = CONSUMER.maven(
            "stylesheet_report_only", "airness:stylesheet-selectors", "-Dairness.enforce=false"
        );
        private static final Execution ENFORCEMENT = CONSUMER.maven(
            "stylesheet_enforcement", "airness:stylesheet-selectors"
        );
    }
}

package eu.ciechanowiec.airness.it.node;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.NodeProjectSteps;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("node")
@ResourceLock("node")
class FrontendCoverageTest {

    @Test
    void aJavaModuleWithAuthoredResourcesAndNoManifestFailsEarly() {
        assertEquals(1, Run.UNWIRED.status(), Run.UNWIRED::toString);
    }

    @Test
    void theFailureNamesTheMissingWiring() {
        assertTrue(
            Run.UNWIRED.matches(
                "Frontend resources have no applicable Airness source checks; declare a frontend tooling project"
            ),
            Run.UNWIRED::toString
        );
    }

    @Test
    void theFailureNamesTheUncheckedScript() {
        assertTrue(
            Run.UNWIRED.matches("static/js/browse[.]js lies in no declared node project"), Run.UNWIRED::toString
        );
    }

    @Test
    void theFailureNamesTheUncheckedStylesheet() {
        assertTrue(
            Run.UNWIRED.matches("static/css/theme[.]css lies in no declared node project"), Run.UNWIRED::toString
        );
    }

    @Test
    void aManifestBesideAnUncheckedResourceDoesNotCoverIt() {
        assertEquals(1, Run.ROOTS.status(), Run.ROOTS::toString);
    }

    @Test
    void aResourceOutsideTheCheckedRootsIsNamedWithTheRoots() {
        assertTrue(
            Run.ROOTS.matches(
                "frontend/public/theme[.]css lies in the node project frontend but outside its checked source roots"
            ),
            Run.ROOTS::toString
        );
    }

    @Test
    void aVendorDirectoryAndAMinifiedNameAreNoEvidenceOfOwnership() {
        assertTrue(
            Run.ROOTS.matches(
                "static/vendor/htmx[.]min[.]js lies in no declared node project.*take it from a dependency"
            ),
            Run.ROOTS::toString
        );
    }

    @Test
    void aStylesheetLanguageNoGateReadsIsRefused() {
        assertTrue(
            Run.ROOTS.matches("frontend/src/legacy[.]less is written in less, which no Airness gate reads"),
            Run.ROOTS::toString
        );
    }

    @Test
    void aStylesheetUnderACheckedRootIsCovered() {
        assertFalse(Run.ROOTS.matches("frontend/src/site[.]css"), Run.ROOTS::toString);
    }

    @Test
    void aDeclaredGeneratedFileIsNotTreatedAsAuthored() {
        assertFalse(Run.ROOTS.matches("generated/bundle[.]js"), Run.ROOTS::toString);
    }

    @Test
    void aJavaModuleWhoseToolingProjectChecksItsStaticResourcesPasses() {
        assertEquals(0, Run.STYLESHEETS.status(), Run.STYLESHEETS::toString);
    }

    @Test
    void theInventoryStatesItsReach() {
        assertTrue(Run.STYLESHEETS.matches("1 authored frontend file[(]s[)] found"), Run.STYLESHEETS::toString);
    }

    /**
     * The three Java modules whose frontend inventory validate settles, and their validate runs, run once, when the
     * first test reaches them.
     */
    private static final class Run {

        private static final String STATIC = "src/main/resources/static/";

        private static final String SCRIPT = """
            export const ready = true
            """;

        private static final String STYLESHEET = """
            .pill {
                color: #000000;
            }
            """;

        private static final String ROOTS_MANIFEST = """
            {
              "name": "frontend-roots",
              "private": true,
              "license": "LicenseRef-Proprietary"
            }
            """;

        private static final String LESS = """
            @color: #000000;
            """;

        private static final String VENDOR = """
            var htmx = {};
            """;

        private static final String BUNDLE = """
            export const bundled = true
            """;

        private static final String STYLESHEETS_MANIFEST = """
            {
              "name": "frontend-stylesheets",
              "private": true,
              "license": "LicenseRef-Proprietary",
              "airness": { "sourceRoots": ["src/main/resources/static"] }
            }
            """;

        private static final Execution UNWIRED = Consumer.copy("frontend-unwired")
            .write(STATIC + "js/browse.js", SCRIPT).write(STATIC + "css/theme.css", STYLESHEET).git("add", "--all")
            .maven("frontend_unwired", "validate");
        private static final Execution ROOTS = NodeProjectSteps.declareNodeProjects(
            Consumer.copy("frontend-roots").write("frontend/package.json", ROOTS_MANIFEST)
                .write("frontend/src/site.css", STYLESHEET).write("frontend/public/theme.css", STYLESHEET)
                .write("frontend/src/legacy.less", LESS).write(STATIC + "vendor/htmx.min.js", VENDOR)
                .write(STATIC + "generated/bundle.js", BUNDLE),
            "frontend", ""
        ).git("add", "--all").maven(
            "frontend_roots", "airness:assets-sync", "validate",
            "-Dairness.generated.files=src/main/resources/static/generated/bundle.js"
        );
        private static final Execution STYLESHEETS = NodeProjectSteps.declareNodeProjects(
            Consumer.copy("frontend-stylesheets").write(STATIC + "css/theme.css", STYLESHEET)
                .write("package.json", STYLESHEETS_MANIFEST),
            ".", ""
        ).git("add", "--all").maven("frontend_stylesheets", "airness:assets-sync", "validate");
    }
}

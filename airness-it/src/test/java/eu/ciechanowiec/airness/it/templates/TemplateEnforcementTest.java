package eu.ciechanowiec.airness.it.templates;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("templates")
@ResourceLock("templates")
class TemplateEnforcementTest {

    @Test
    void inlineCodeFailsEnforcement() {
        assertEquals(1, Run.INLINE.status(), Run.INLINE::toString);
    }

    @Test
    void enforcementNamesTheInlineCodeAndItsRepair() {
        assertTrue(
            Run.INLINE.matches("inline[.]html.*Move it into a checked file of the project's frontend tooling project"),
            Run.INLINE::toString
        );
    }

    @Test
    void aRepresentativeInstalledGoalFindingFailsEnforcement() {
        assertEquals(1, Run.FRAGMENTS.status(), Run.FRAGMENTS::toString);
    }

    @Test
    void enforcementNamesTheFragmentFixtureAndOffence() {
        assertTrue(Run.FRAGMENTS.matches("fragments[.]html.*takes 6 arguments"), Run.FRAGMENTS::toString);
    }

    @Test
    void aForbiddenFragmentReachFailsEnforcement() {
        assertEquals(1, Run.LINKS.status(), Run.LINKS::toString);
    }

    @Test
    void enforcementNamesTheFragmentReachAndItsRepair() {
        assertTrue(
            Run.LINKS.matches("page[.]html.*inside a fragment expression.*Ask for it in a th:with beside this"),
            Run.LINKS::toString
        );
    }

    @Test
    void markupNobodyReceivesFailsEnforcement() {
        assertEquals(1, Run.REACH.status(), Run.REACH::toString);
    }

    @Test
    void enforcementNamesTheDiscardedMarkupAndItsRepair() {
        assertTrue(
            Run.REACH.matches(
                "drawn[.]html.*is handed to no fragment expression.*Put it inside one the layout is given"
            ),
            Run.REACH::toString
        );
    }

    @Test
    void aNameBoundAboveAFragmentFailsEnforcement() {
        assertEquals(1, Run.SCOPE.status(), Run.SCOPE::toString);
    }

    @Test
    void enforcementNamesTheUnboundNameAndItsRepair() {
        assertTrue(
            Run.SCOPE.matches("scoped[.]html.*the fragment reads ordered.*Bind it on the fragment as well"),
            Run.SCOPE::toString
        );
    }

    /**
     * The builds every test reads, each goal alone and enforcing, run once, when the first test reaches them.
     */
    private static final class Run {

        private static final Consumer CONSUMER = TemplateFixtures.findings();
        private static final Execution INLINE = CONSUMER.maven(
            "template_inline_enforcement", "airness:template-inline"
        );
        private static final Execution FRAGMENTS = CONSUMER.maven("template_enforcement", "airness:template-fragments");
        private static final Execution LINKS = CONSUMER.maven("template_links_enforcement", "airness:template-links");
        private static final Execution REACH = CONSUMER.maven("template_reach_enforcement", "airness:template-reach");
        private static final Execution SCOPE = CONSUMER.maven("template_scope_enforcement", "airness:template-scope");
    }
}

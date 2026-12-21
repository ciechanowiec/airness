package eu.ciechanowiec.airness.it.templates;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("templates")
@ResourceLock("templates")
class TemplateReportOnlyTest {

    private static final String PACKAGED_GOAL
        = "airness:[^ ]+:template-(parse|fragments|replacements|links|calls|output|inline|expressions|reach|scope)"
            + " \\(default-cli\\)";

    @Test
    void compatiblePackagedGoalsShareOneReportOnlyExecution() {
        assertEquals(0, Run.REPORT_ONLY.status(), Run.REPORT_ONLY::toString);
    }

    @Test
    void everyRequestedPackagedGoalExecutedExactlyOnce() {
        assertEquals(10, Run.REPORT_ONLY.count(PACKAGED_GOAL), Run.REPORT_ONLY::toString);
    }

    @Test
    void fragmentArityIsVisibleAtItsFixture() {
        assertTrue(Run.REPORT_ONLY.matches("fragments[.]html.*takes 6 arguments"), Run.REPORT_ONLY::toString);
    }

    @Test
    void discardedConditionsStayVisibleAtTheirFixture() {
        assertTrue(Run.REPORT_ONLY.matches("page[.]html.*discards th:if"), Run.REPORT_ONLY::toString);
    }

    @Test
    void forbiddenLinkReachStaysVisibleAtItsFixture() {
        assertTrue(Run.REPORT_ONLY.matches("page[.]html.*th:src reaches for a bean"), Run.REPORT_ONLY::toString);
    }

    @Test
    void forbiddenFragmentReachStaysVisibleAtItsFixture() {
        assertTrue(
            Run.REPORT_ONLY.matches("page[.]html.*th:replace reaches for a bean inside a fragment expression"),
            Run.REPORT_ONLY::toString
        );
    }

    @Test
    void missingFragmentCallsStayVisibleAtTheirFixture() {
        assertTrue(Run.REPORT_ONLY.matches("page[.]html.*fragment.*missing"), Run.REPORT_ONLY::toString);
    }

    @Test
    void unescapedOutputStaysVisibleAtItsFixture() {
        assertTrue(
            Run.REPORT_ONLY.matches("page[.]html.*th:utext writes its value as markup"),
            Run.REPORT_ONLY::toString
        );
    }

    @Test
    void expressionPreprocessingStaysVisibleAtItsFixture() {
        assertTrue(Run.REPORT_ONLY.matches("page[.]html.*an expression is preprocessed"), Run.REPORT_ONLY::toString);
    }

    @Test
    void markupTheLayoutDiscardsStaysVisibleAtItsFixture() {
        assertTrue(
            Run.REPORT_ONLY.matches("drawn[.]html.*is handed to no fragment expression"),
            Run.REPORT_ONLY::toString
        );
    }

    @Test
    void markupTheLayoutIsHandedIsNotReported() {
        assertFalse(Run.REPORT_ONLY.matches("drawn[.]html:4"), Run.REPORT_ONLY::toString);
    }

    @Test
    void aCallNothingEvaluatesStaysVisibleAtItsFixture() {
        assertTrue(
            Run.REPORT_ONLY.matches("page[.]html.*words[.]of[(][.][.][.][)] is written where nothing evaluates it"),
            Run.REPORT_ONLY::toString
        );
    }

    @Test
    void aNameBoundAboveAFragmentStaysVisibleAtItsFixture() {
        assertTrue(Run.REPORT_ONLY.matches("scoped[.]html.*the fragment reads ordered"), Run.REPORT_ONLY::toString);
    }

    @Test
    void aStyleBlockIsVisibleAtItsFixture() {
        assertTrue(
            Run.REPORT_ONLY.matches("inline[.]html:4:.*a style block holds a stylesheet"),
            Run.REPORT_ONLY::toString
        );
    }

    @Test
    void anInlineScriptIsVisibleAtItsFixture() {
        assertTrue(Run.REPORT_ONLY.matches("inline[.]html:9:.*a script block holds code"), Run.REPORT_ONLY::toString);
    }

    @Test
    void anEventHandlerAttributeIsVisibleAtItsFixture() {
        assertTrue(
            Run.REPORT_ONLY.matches("inline[.]html:10:.*onclick is an event handler written as an attribute"),
            Run.REPORT_ONLY::toString
        );
    }

    @Test
    void aDataBlockAndAScriptFileAreNotInlineCode() {
        assertFalse(Run.REPORT_ONLY.matches("inline[.]html:[56]:"), Run.REPORT_ONLY::toString);
    }

    @Test
    void alpineHtmxAndThymeleafAttributesAreTemplateSyntax() {
        assertFalse(Run.REPORT_ONLY.matches("inline[.]html:11:"), Run.REPORT_ONLY::toString);
    }

    /**
     * The build every test reads, run once, when the first test reaches it.
     */
    private static final class Run {

        private static final Execution REPORT_ONLY = TemplateFixtures.findings().maven(
            "template_report_only",
            "airness:template-parse",
            "airness:template-fragments",
            "airness:template-replacements",
            "airness:template-links",
            "airness:template-calls",
            "airness:template-output",
            "airness:template-inline",
            "airness:template-expressions",
            "airness:template-reach",
            "airness:template-scope",
            "-Dairness.enforce=false"
        );
    }
}

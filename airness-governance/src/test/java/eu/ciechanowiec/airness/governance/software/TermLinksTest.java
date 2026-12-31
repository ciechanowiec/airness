package eu.ciechanowiec.airness.governance.software;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class TermLinksTest {

    private static final String DEFINITION = "A [[component]]_component_ is software.";

    @Test
    void linksTheFirstMentionInEveryParagraphAndProseCell() {
        assertLinks("One xref:#component[component] and another component.", "One component and another component.");
        assertLinks(
            "| Two components | A xref:#component[component] in a sentence of a cell.",
            "| Two components | A component in a sentence of a cell."
        );
    }

    @Test
    void leavesLinksCodeAnchorsAndLabelsAlone() {
        assertLinks("xref:#x[A component] `component` _Component_", "xref:#x[A component] `component` _Component_");
        assertLinks(". *Component*", ". *Component*");
        assertLinks(".Components of a table", ".Components of a table");
        assertLinks(
            "| [[component-1]]`+a+` | a component that is listed", "| [[component-1]]`+a+` | a component that is listed"
        );
    }

    @Test
    void changesNothingInsideABlock() {
        String block = "....\nThe component is free.\n\nA component.\n....";
        assertLinks(block + "\nA xref:#component[component].", block + "\nA component.");
    }

    @Test
    void linksNoTermNobodyDefinesAndNoneToItsOwnSection() {
        assertEquals("A component.", TermLinks.linked("A component."));
        String section = "[[component]]\n== Component\n\nA component.\n\n[[other]]\n== Other\n\n";
        assertEquals(section + "A xref:#component[component].", TermLinks.linked(section + "A component."));
    }

    private static void assertLinks(String linked, String written) {
        assertEquals(DEFINITION + '\n' + linked, TermLinks.linked(DEFINITION + '\n' + written));
    }
}

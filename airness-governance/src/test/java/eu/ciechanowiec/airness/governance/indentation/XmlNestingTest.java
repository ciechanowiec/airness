package eu.ciechanowiec.airness.governance.indentation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class XmlNestingTest {

    private static final int STEP = 4;

    @Test
    void passesADocumentNestedByTheDeclaredStep() {
        assertEquals(
            Optional.empty(),
            first(
                "<?xml version=\"1.0\"?>", "<project>", "    <build>", "        <plugins/>", "    </build>",
                "</project>"
            )
        );
    }

    @Test
    void reportsAnElementNestedByAnotherStep() {
        Optional<IndentationDeviation> found = first("<project>", "  <modelVersion>4.0.0</modelVersion>", "</project>");
        assertEquals(2, found.map(IndentationDeviation::line).orElse(0), "the line of the element is named");
        assertTrue(
            found.map(IndentationDeviation::explanation).orElse("").contains("<modelVersion> by 2 columns"),
            found::toString
        );
    }

    @Test
    void reportsAnEndTagThatLeavesTheColumnOfItsStartTag() {
        Optional<IndentationDeviation> found = first("<a>", "    <b>", "        text", "      </b>", "</a>");
        assertEquals(4, found.map(IndentationDeviation::line).orElse(0), found::toString);
        assertTrue(found.map(IndentationDeviation::explanation).orElse("").contains("the end tag of <b>"));
    }

    @Test
    void measuresFromTheColumnOfTheOutermostElement() {
        assertEquals(Optional.empty(), first("  <a>", "      <b/>", "  </a>"), "the outermost element sets the base");
    }

    @Test
    void measuresTheChildrenOfAnElementWrittenOnItsParentsLineFromThatLine() {
        assertEquals(Optional.empty(), first("<a><b>", "    <c/>", "</b></a>"));
    }

    @Test
    void passesOverAttributesTextAndCommentsOnLinesOfTheirOwn() {
        assertEquals(
            Optional.empty(),
            first(
                "<a", "        id=\"one\">", "  <!-- a comment at any column -->", "    <b>text", "  continued</b>",
                "</a>"
            )
        );
    }

    @Test
    void reportsAnElementNestedTwoStepsBelowItsParent() {
        Optional<IndentationDeviation> found = first("<a>", "    <b>", "            <c/>", "    </b>", "</a>");
        assertEquals(3, found.map(IndentationDeviation::line).orElse(0), "the child belongs one step below <b>");
    }

    @Test
    void reportsOnlyTheFirstDeparture() {
        Optional<IndentationDeviation> found = first("<a>", "  <b/>", "      <c/>", "</a>");
        assertEquals(2, found.map(IndentationDeviation::line).orElse(0), "a file is reported at its first departure");
    }

    @Test
    void measuresNothingInAFileThatIsNoXml() {
        assertEquals(Optional.empty(), first("<a>", "  <b>", "</a>"), "an unbalanced file has no nesting to measure");
    }

    private static Optional<IndentationDeviation> first(String... lines) {
        return XmlNesting.first(List.of(lines), STEP);
    }
}

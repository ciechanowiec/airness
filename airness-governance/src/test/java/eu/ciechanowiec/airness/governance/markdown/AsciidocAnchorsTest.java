package eu.ciechanowiec.airness.governance.markdown;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.time.Duration;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class AsciidocAnchorsTest {

    @Test
    void readsEverySpellingOfADeclaration() {
        List<String> spellings = List.of(
            "[[x]]", "[[x,Label]]label", "[[x,Label [v2] here]]", "[[[x]]] Book", "|[[x]]Cell",
            "[#x]", "[#x.role]", "[quote#x,Author]", "[.lead%unnumbered#x]", "[#x,title=\"a [b]\"]",
            "[#x]*bold*", "[#x]_italic_", "[#x]`code`", "[.role#x]#marked#",
            "[id=x]", "[id='x']", "[id = \"x\"]", "[quote,id=\"x\"]", "image::x.png[Diagram,id=x]",
            "anchor:x[]", "anchor:x[Label]"
        );
        assertEquals(
            List.of(), spellings.stream().filter(source -> !AsciidocAnchors.of(source).equals(Set.of("x"))).toList(),
            "each spelling declares x alone"
        );
    }

    @Test
    void keepsLettersOutsideAscii() {
        assertEquals(Set.of("zażółć", "łąka"), AsciidocAnchors.of("[#zażółć]\n== A\n\n[[łąka]]\n== B\n"));
    }

    @Test
    void readsAnAnchorBetweenUnderlinedTitles() {
        assertEquals(Set.of("setup"), AsciidocAnchors.of("Usage\n-----\n\n[[setup]]\nSetup\n-----\n"));
    }

    @Test
    void readsNoAnchorInAComment() {
        String source = "// [[line]]\n/////\n[[block]]\n////\n[[inner]]\n/////\n[[kept]]\n";
        assertEquals(Set.of("kept"), AsciidocAnchors.of(source));
    }

    @Test
    void readsALongRunOfUnfinishedDeclarationsQuickly() {
        String unfinished = "anchor:".repeat(150_000);
        assertEquals(
            Set.of("x"),
            assertTimeoutPreemptively(Duration.ofSeconds(20), () -> AsciidocAnchors.of(unfinished + "x[]")),
            "a document of a megabyte without an anchor takes no minutes"
        );
    }

    @Test
    void readsNoAnchorWhereNoneIsDeclared() {
        assertEquals(Set.of(), AsciidocAnchors.of("[[2fa]]\n== Two Factors\n\nSee footnote:[xref:#gone[Gone]].\n"));
    }
}

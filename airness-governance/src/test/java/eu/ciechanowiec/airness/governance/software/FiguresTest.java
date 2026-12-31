package eu.ciechanowiec.airness.governance.software;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.Xml;
import java.util.List;
import org.junit.jupiter.api.Test;

class FiguresTest {

    @Test
    void drawsTheLongestBarOverTheWholeWidthAndTheOthersInProportion() {
        String svg = Figures.bars(List.of(new Bar("Tests & more", 1200, Bar.GREEN), new Bar("b", 600, Bar.BLUE)));
        assertEquals("svg", Xml.parse(svg).getDocumentElement().getTagName());
        assertTrue(svg.contains("width=\"372.00\" height=\"12.00\" fill=\"#5E8FD6\""), svg);
        assertTrue(svg.contains("width=\"186.00\" height=\"12.00\" fill=\"#24508F\""), svg);
        assertTrue(svg.contains(">Tests &amp; more</text>") && svg.contains(">1,200</text>"), svg);
    }

    @Test
    void alarmsOnlyAtNumbersThatAreNotZero() {
        List<Bar> clean = KeyFigures.of(SoftwareReports.library());
        assertEquals(3, clean.size(), "no image, so nothing can wait for an update of one");
        assertTrue(clean.stream().allMatch(bar -> Bar.BLUE.equals(bar.color())));
        List<Bar> troubled = KeyFigures.of(SoftwareReports.troubled());
        assertEquals("component without\nan allowed license", troubled.get(1).label());
        assertEquals(List.of(4, 1, 1, 1), troubled.stream().map(Bar::value).toList());
        assertTrue(Figures.numbers(troubled).contains(">awaiting an update</text>"));
    }
}

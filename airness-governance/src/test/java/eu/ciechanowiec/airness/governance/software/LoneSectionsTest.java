package eu.ciechanowiec.airness.governance.software;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class LoneSectionsTest {

    @Test
    void movesTheOnlySectionIntoItsChapterAndItsLinksWithIt() {
        assertEquals(
            "[[a]]\n== A\n\nText.\n\n[[b]]\n== B\n\nSee xref:#a[this].\n",
            LoneSections.merged("[[a]]\n== A\n\n[[a-one]]\n=== One\n\nText.\n\n[[b]]\n== B\n\nSee xref:#a-one[this].\n")
        );
    }

    @Test
    void keepsSectionsThatDivideAChapter() {
        String document = "[[a]]\n== A\n\n[[a-one]]\n=== One\n\nText.\n\n[[a-two]]\n=== Two\n\nText.\n";
        assertEquals(document, LoneSections.merged(document));
    }
}

package eu.ciechanowiec.airness.governance.notices;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class NoticeLinesTest {

    private static final int COPYRIGHT_SIGN = 0xA9;
    private static final String SENTENCE = "The software is provided as it is, without a warranty";

    @Test
    void startsSomethingNewAtEveryLineThatAnnouncesIt() {
        for (
            String line : List.of(
                "1. Definitions", "(a) the work", "- an item", "Copyright (c) 2020 Ada", Character.toString(
                    COPYRIGHT_SIGN
                ) + " 2020 Ada", "Name: kit",
                "# Heading", "-----"
            )
        ) {
            assertTrue(NoticeLines.starts(SENTENCE, line), line);
        }
        assertFalse(NoticeLines.starts(SENTENCE, "of any kind."));
    }

    @Test
    void continuesNoLineThatStandsAlone() {
        for (String previous : List.of("PREAMBLE", "Name: kit", "## Heading", "*****")) {
            assertTrue(NoticeLines.starts(previous, "of any kind."), previous);
        }
        assertFalse(NoticeLines.starts("(1)", "of any kind."), "a line without a letter is no heading");
        assertFalse(
            NoticeLines.starts("THE SOFTWARE IS PROVIDED AS IT IS, WITHOUT A WARRANTY OF ANY", "KIND."),
            "a sentence in capitals is no heading"
        );
    }

    @Test
    void joinsALineToTheOneItContinues() {
        assertEquals("a perpetual license", NoticeLines.joined("a perpetual", "license"));
        assertEquals("a non-exclusive", NoticeLines.joined("a non-", "exclusive"));
        assertEquals("pages 3- Annex", NoticeLines.joined("pages 3-", "Annex"));
    }

    @Test
    void readsTheMarkerOfAListItem() {
        assertEquals("1. ", NoticeLines.marker("1. Definitions"));
        assertEquals("", NoticeLines.marker(SENTENCE));
    }
}

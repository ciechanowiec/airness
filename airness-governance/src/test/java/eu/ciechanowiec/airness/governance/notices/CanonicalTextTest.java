package eu.ciechanowiec.airness.governance.notices;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/**
 * A canonical text is wrapped at 80 columns only where a paragraph has a line too wide, keeping each unit's
 * indentation and hanging a list item's continuation lines under its text.
 */
class CanonicalTextTest {

    private static final String WORDS = "alpha beta gamma delta epsilon zeta eta theta iota kappa lambda mu nu xi";

    @Test
    void keepsAParagraphWhoseLinesFitExactly() {
        String fitting = "                MIT License\r\n\r\n   centered   title  \n  indented\n\n\nlast";
        assertEquals(
            "                MIT License\n\n   centered   title\n  indented\n\n\nlast", CanonicalText.laidOut(fitting)
        );
    }

    @Test
    void wrapsAParagraphWithAWideLineAndJoinsTheLinesThatContinueIt() {
        String wide = WORDS + ' ' + WORDS + "\ncontinued non-\nexclusive end";
        assertEquals(
            """
                alpha beta gamma delta epsilon zeta eta theta iota kappa lambda mu nu xi alpha
                beta gamma delta epsilon zeta eta theta iota kappa lambda mu nu xi continued
                non-exclusive end""",
            CanonicalText.laidOut(wide)
        );
    }

    @Test
    void hangsTheContinuationOfEachListItemUnderItsTextAndKeepsItsIndentation() {
        String items = "1. " + WORDS + ' ' + WORDS + "\n     (a) " + WORDS + "\n   ii) short\n- " + WORDS + ' '
            + WORDS + "\nCopyright 2020 Holder";
        assertAll(
            () -> assertEquals(
                """
                    1. alpha beta gamma delta epsilon zeta eta theta iota kappa lambda mu nu xi
                       alpha beta gamma delta epsilon zeta eta theta iota kappa lambda mu nu xi
                         (a) alpha beta gamma delta epsilon zeta eta theta iota kappa lambda mu nu
                             xi
                       ii) short
                    - alpha beta gamma delta epsilon zeta eta theta iota kappa lambda mu nu xi alpha
                      beta gamma delta epsilon zeta eta theta iota kappa lambda mu nu xi
                    Copyright 2020 Holder""",
                CanonicalText.laidOut(items)
            ),
            () -> assertEquals("", CanonicalText.laidOut(""))
        );
    }
}

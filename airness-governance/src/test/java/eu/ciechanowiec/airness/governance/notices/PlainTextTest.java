package eu.ciechanowiec.airness.governance.notices;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Prose is wrapped at 80 columns without breaking a kept phrase, leaders end at their column, and verbatim text is
 * only normalized.
 */
class PlainTextTest {

    @Test
    void wrapsProseUnderItsLabelAndKeepsAPhraseAndALongWordWhole() {
        String address = "https://example.com/" + "a".repeat(80);
        assertAll(
            () -> assertEquals(
                List.of(
                    "  Label:  one two three four five six seven eight nine ten eleven twelve",
                    "          \"LICENSE TEXT: Apache-2.0\" thirteen"
                ),
                PlainText.wrap(
                    "  Label:  ",
                    "one two three four five six seven eight nine ten eleven twelve "
                        + PlainText.kept("\"LICENSE TEXT: Apache-2.0\"") + " thirteen"
                )
            ),
            () -> assertEquals(
                List.of("  see", "  " + address, "  here"), PlainText.wrap(
                    "  ", "see " + address
                        + " here"
                )
            )
        );
    }

    @Test
    void endsALeaderAtItsColumnOrMovesItBelowALabelTooLong() {
        assertAll(
            () -> assertEquals(List.of("  [1]  name ......"), PlainText.leader("  [1]  ", "name", 18)),
            () -> assertEquals(
                List.of("  [1]  a-much-longer-name", "       ..........."),
                PlainText.leader("  [1]  ", "a-much-longer-name", 18)
            ),
            () -> assertEquals(List.of("x", "..."), PlainText.leader("", "x", 2))
        );
    }

    @Test
    void listsItemsAsProseDoesAndCentersATitleThatFits() {
        String wide = "w".repeat(90);
        assertAll(
            () -> assertEquals("a", PlainText.listed(List.of("a"))),
            () -> assertEquals("a and b", PlainText.listed(List.of("a", "b"))),
            () -> assertEquals("a, b and c", PlainText.listed(List.of("a", "b", "c"))),
            () -> assertEquals(
                PlainText.HEAVY_RULE + '\n' + " ".repeat(39) + "ab\n" + wide + '\n' + PlainText.HEAVY_RULE + '\n',
                new PlainText().title(List.of("ab", wide)).text()
            )
        );
    }

    @Test
    void normalizesVerbatimTextWithoutReflowingIt() {
        assertAll(
            () -> assertEquals(
                "first    line\n  indented\n\nlast",
                PlainText.normalized("\r\n\nfirst    line  \r\n  indented\r\rlast \n\n")
            ),
            () -> assertEquals(
                "one\n\ntwo\n", new PlainText().line("one   ").blank().line("two").blank().blank().text()
            )
        );
    }
}

package eu.ciechanowiec.airness.governance.software;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.List;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class AsciiDocTextTest {

    private static final AsciiDocText TEXT = new AsciiDocText();
    private static final Pattern NUMBER = Pattern.compile("&#(\\d+);");
    private static final Pattern PIECE = Pattern.compile("pass:\\[([^\\]]*)]");
    private static final int LONG = 4000;
    private static final int NO_BREAK_SPACE = 0xA0;
    private static final int LINE_SEPARATOR = 0x2028;

    @Test
    void writesCodeThatNoTableAndNoFormattingBreaks() {
        assertEquals("`+@scope/kit+`", TEXT.code("@scope/kit"));
        assertEquals("`+Apache-2.0+`", TEXT.code("Apache-2.0"));
        assertEquals("pass:[<code>a&#124;b</code>]", TEXT.code("a|b"));
        assertEquals("pass:[<code>1.0&#43;2&#93;</code>]", TEXT.code("1.0+2]"));
        assertEquals("`+MIT ifdef::x+`", TEXT.code("MIT\r\nifdef::x"));
    }

    @Test
    void leavesNoCharacterOfAValueToTheRenderer() {
        for (
            String value : List.of(
                "a\\", "a\\]", "a]", "[[b]]", "`x`", "a|b", "2+|", "{user-home}", "pass:q[*x*]", "+++x+++", "<b>x</b>",
                "&#65;", "https://e.org/x[y^]", "<<a,b>>", "*b* _i_ #m#", "image:x[]", "~z~ ^y^", "a\"b'c",
                "%hardbreaks"
            )
        ) {
            assertInert(value);
        }
    }

    private static void assertInert(String value) {
        String markup = TEXT.code(value);
        String content = markup.substring("pass:[<code>".length(), markup.length() - "</code>]".length());
        assertTrue(markup.matches("pass:\\[<code>(?:[\\p{L}\\p{N} .-]|&#\\d+;)*+</code>]"), markup);
        assertEquals(value, NUMBER.matcher(content).replaceAll(AsciiDocTextTest::character));
    }

    private static String character(MatchResult number) {
        return Matcher.quoteReplacement(Character.toString(Integer.parseInt(number.group(1))));
    }

    @Test
    void keepsEveryValueOnItsLine() {
        for (
            String value : List.of(
                "\n", "\r\n", "\r", "\t", " \u0001", "\u001B"
            )
        ) {
            assertOneLine(value);
        }
    }

    private static void assertOneLine(String gap) {
        String value = "MIT" + gap + "endif";
        assertEquals("`+MIT endif+`", TEXT.code(value));
        assertEquals("`+MIT endif+`", TEXT.licenses(value));
        assertEquals("MIT endif", TEXT.words(value));
        assertEquals("+MIT endif+", TEXT.name(value));
        assertEquals("{empty}MIT endif", TEXT.verbatim(value));
    }

    @Test
    void dividesALongValueBecauseAdocentOverflowsOnALongPassthrough() {
        String value = "a+b ".repeat(LONG).strip();
        String markup = TEXT.code(value);
        List<String> pieces = PIECE.matcher(markup).results().map(piece -> piece.group(1)).toList();
        assertTrue(pieces.stream().allMatch(piece -> piece.length() < LONG), "a piece is too long");
        assertEquals(
            "<code>" + value + "</code>",
            NUMBER.matcher(String.join("", pieces)).replaceAll(AsciiDocTextTest::character)
        );
    }

    @Test
    void writesEverySpaceOfAnotherAlphabetAsAnOrdinaryOne() {
        String spaces = "a" + Character.toString(NO_BREAK_SPACE) + "b" + Character.toString(LINE_SEPARATOR) + "c";
        assertEquals("{empty}a b c", TEXT.verbatim(spaces));
        assertEquals("`+a b c+`", TEXT.code(spaces));
    }

    @Test
    void endsAnAddressBeforeTheMarkThatClosesIt() {
        for (
            String mark : List.of("\"", "'", "`", "<", ">", "\\", "]", ")", ";", ":", "!", "?", ".", "*", "\");", "'.")
        ) {
            String markup = TEXT.verbatim("https://e.org/a" + mark + " b");
            assertTrue(markup.startsWith("{empty}https://e.org/a[e.org^]"), markup);
        }
    }

    @Test
    void linksNoAddressThatStartsWithinAWord() {
        assertEquals("{empty}xhttps&#58;&#47;&#47;e.org", TEXT.verbatim("xhttps://e.org"));
    }

    @Test
    void linksAnAddressWithoutReadingItsMarkup() {
        assertEquals(
            "{empty}https://e.org/&#123;docdir&#125;/&#95;a&#95;/&#42;b&#42;/c[e.org^]",
            TEXT.verbatim("https://e.org/{docdir}/_a_/*b*/c")
        );
        assertEquals(
            "{empty}https://e.org?q&#61;&#123;docdir&#125;[e.org?q&#61;&#123;docdir&#125;^]",
            TEXT.verbatim("https://e.org?q={docdir}")
        );
    }

    @Test
    void writesTheOperatorsOfALicenseAsWords() {
        assertEquals("`+MIT+`", TEXT.licenses("MIT"));
        assertEquals("`+MIT+` or `+EPL-2.0+` and `+0BSD+`", TEXT.licenses("MIT OR EPL-2.0 AND 0BSD"));
    }

    @Test
    void quotesTheWordsOfOthersOnOneLineWithoutTheirMarkup() {
        assertEquals("{empty}&#40;C) 2026, (c), &#40;TM)", TEXT.verbatim("(C) 2026, (c), (TM)"));
        assertEquals("{empty}One two.", TEXT.verbatim(" One\n\ttwo.\u200B"));
        assertEquals("{empty}&#42;a&#42; &#95;b&#95; c -&#45; d.&#46;", TEXT.verbatim("*a* _b_ c -- d.."));
        assertEquals(
            "{empty}See https://example.org/a&#95;b?c&#61;1[example.org^], or (http://host[host^]).",
            TEXT.verbatim("See https://example.org/a_b?c=1, or (http://host).")
        );
    }

    @Test
    void fencesALicenseTextWithMoreDotsThanItHolds() {
        assertEquals("....", TEXT.fence("no dots\n..."));
        assertEquals("......", TEXT.fence("a\n.....\nb"));
        assertEquals("a\n\\include::b[]\nx include::c[]", TEXT.literal("a\ninclude::b[]\nx include::c[]"));
    }

    @Test
    void writesDaysAndMomentsInUtc() {
        Instant moment = Instant.parse("2027-01-03T23:05:59Z");
        assertEquals("3 January 2027", TEXT.day(moment));
        assertEquals("3 January 2027, 23:05 UTC", TEXT.stamp(moment));
    }

    @Test
    void keepsAnAttributeAndAYamlBlockInTheirPlace() {
        assertEquals("Sample GmbH", TEXT.plain(" Sample\nGmbH "));
        assertEquals("    a\n\n    b", TEXT.indented("a\n\nb\n"));
    }
}

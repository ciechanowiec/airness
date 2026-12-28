package eu.ciechanowiec.airness.errorprone.regex;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class RegexRecursionTest {

    // Long enough to overflow the small frames of compiled code too.
    private static final String LONG_TEXT = "a".repeat(1_000_000);

    @ParameterizedTest
    @ValueSource(
        strings = {
            "(?:[a-z0-9]|%[0-9a-f]{2})*", "(?:a|bc)+", "(?:a|bc)*?", "(?:a|bc)+?", "(?:a|bc){3,}", "(a|bc)*",
            "(?<name>a|bc)*", "(?i:a|bc)*", "(?>(?:a|bc)*)", "(?:,(?:a|bc))*", "x(?:a|bc)*y", "(?=(?:a|bc)*)",
            "z|(?:a|bc)*",
            "(?:(?:a|bc)*y)*+"
        }
    )
    void reportsAnAlternationRepeatedWithoutBound(String regex) {
        assertEquals(1, RegexRecursion.findings(regex, 0).size(), regex);
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
            "(?:a|bc)*+", "(?:a|bc)++", "(?:a|bc){3,}+", "(?:a|bc){0,50}", "(?:a|bc){3}", "(?:a|bc)?", "(?:a|bc)",
            "(?:ab)*", "[ab]*", "\\(a|bc\\)*", "[(?:a|bc)]*", "\\Q(a|bc)*\\E", "(?:,(?:a|bc))*+", "a|b*",
            "(?x)(?:a|bc)*",
            "(?:a|bc", "(?s)(?:(?!</script|</style).)*", "(?:x(?<!ax|bx))*"
        }
    )
    void acceptsWhatDoesNotRecurseOrCannotBeRead(String regex) {
        assertEquals(List.of(), RegexRecursion.findings(regex, 0), regex);
    }

    @ParameterizedTest
    @ValueSource(ints = {Pattern.COMMENTS, Pattern.LITERAL})
    void leavesAnExpressionReadLiterallyOrWithCommentsAlone(int flags) {
        assertEquals(List.of(), RegexRecursion.findings("(?:a|bc)*", flags));
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
            "(?:[a-z0-9]|%[0-9a-f]{2})*", "(?:a|bc){3,}", "(?>(?:a|bc)*)", "(?:(?:a|bc))*?"
        }
    )
    void reportsWhatOverflowsOnALongText(String regex) {
        Matcher matcher = Pattern.compile(regex).matcher(LONG_TEXT);
        assertThrows(StackOverflowError.class, matcher::matches, regex);
        assertEquals(1, RegexRecursion.findings(regex, 0).size(), regex);
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
            "(?:[a-z0-9]|%[0-9a-f]{2})*+", "(?:a|bc){3,}+", "(?:(?!-->|]]>).)*", "(?:a(?<!ba|ca))*"
        }
    )
    void acceptsWhatReadsALongText(String regex) {
        assertTrue(Pattern.compile(regex).matcher(LONG_TEXT).matches(), regex);
        assertEquals(List.of(), RegexRecursion.findings(regex, 0), regex);
    }
}

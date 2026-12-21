package eu.ciechanowiec.airness.errorprone.regex;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class RegexShapeTest {

    @ParameterizedTest
    @ValueSource(
        strings = {
            "a\\-b", "a\\:b", "a\\/b", "a\\}", "a\\]", "\\\"quoted\\\"", "\\<tag>", "a\\=b", "a\\!",
            "[\\.]x", "[\\$x]", "[\\(]x", "[a\\{]", "[\\/:]", "[\\*+]", "[\\|]x"
        }
    )
    void reportsAnEscapeTheCharacterDoesNotNeed(String regex) {
        assertEquals(1, RegexShape.findings(regex, 0).stream().distinct().count(), regex);
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
            "\\.", "\\d+", "\\\\", "\\Q.:/\\E", "[\\]]", "[\\-]", "[a\\-z]", "[\\^]", "[\\[]", "[\\&]", "\\{1}",
            "\\(\\)", "\\$", "a\\|b", "\\*\\+\\?", "\\#", "[\\#]", "\\^", "\\p{Lu}", "\\x41", "\\u0041", "\\t",
            "\\0101", "\\cA", "(a)\\1", "(?<name>a)\\k<name>", "\\b{g}", "\\N{LATIN SMALL LETTER A}", "\\R"
        }
    )
    void acceptsAnEscapeTheCharacterNeeds(String regex) {
        assertEquals(List.of(), RegexShape.findings(regex, 0), regex);
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
            "[aab]", "[a-za-z]", "[\\d\\d]", "[\\p{L}\\p{L}x]", "[ab[cc]]", "[^xyx]", "[a]", "[7]x", "[\\d]",
            "[\\p{javaJavaIdentifierStart}][\\p{javaJavaIdentifierPart}]*"
        }
    )
    void reportsARedundantCharacterClass(String regex) {
        assertEquals(regex.endsWith("*") ? 2 : 1, RegexShape.findings(regex, 0).size(), regex);
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
            "[ab]", "[^a]", "[.]", "[ ]", "[$]", "[a-z]", "[a-z&&[^e]]", "[aa&&a]", "[\\x00-\\x1F\\x7F-\\x9F]",
            "[a-cd-f]", "[-a]", "[a-]", "[\\Qab\\E]", "[\\uD83D\\uDE00\\uD83D\\uDE03]", "[ab][ba]"
        }
    )
    void acceptsACharacterClassThatSaysSomething(String regex) {
        assertEquals(List.of(), RegexShape.findings(regex, 0), regex);
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
            "a|b|c", "(a|b)", "x(?:\\d|y)z", "\\.|,", "a||b", "(a||b)", "(|a|)", "(?:a)", "(?:ab)c", "x(?:ab)",
            "(?:a)+", "(?:[ab])*", "(?:(ab|c))", "(?:a|bc)", "(?:\\Qab\\E)", "(?=(?:ab))"
        }
    )
    void reportsAnAlternationOrGroupThatSaysNothing(String regex) {
        assertEquals(1, RegexShape.findings(regex, 0).size(), regex);
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
            "ab|cd", "a|.", "a|b+", "(|a)", "(a|)", "(?:ab)+", "(?:a|bc)d", "(?:a+)*", "(?:\\Qab\\E)?", "(?i)abc",
            "(?:(?i)a)b", "(?=a)", "(?<name>a)", "(?>ab)", "(?i:ab)", "(?:)", "\\p{javaJavaIdentifierStart}\\p{Alpha}*",
            "\\x41|\\x42", "a{2}|b", "(?:a|bc){2}"
        }
    )
    void acceptsAnAlternationOrGroupThatSaysSomething(String regex) {
        assertEquals(List.of(), RegexShape.findings(regex, 0), regex);
    }

    @ParameterizedTest
    @ValueSource(strings = {"(?x)a \\- b", "[a", "a)", "x{", "(?-x:a\\-)", "[]a\\-]", "[\\w-a]\\-", "[a-[b]]\\-"})
    void leavesAnExpressionItCannotJudgeAlone(String regex) {
        assertEquals(List.of(), RegexShape.findings(regex, 0), regex);
    }

    @ParameterizedTest
    @ValueSource(ints = {Pattern.COMMENTS, Pattern.LITERAL, Pattern.COMMENTS | Pattern.CASE_INSENSITIVE})
    void leavesAnExpressionReadLiterallyOrWithCommentsAlone(int flags) {
        assertEquals(List.of(), RegexShape.findings("a\\-b|c", flags));
    }
}

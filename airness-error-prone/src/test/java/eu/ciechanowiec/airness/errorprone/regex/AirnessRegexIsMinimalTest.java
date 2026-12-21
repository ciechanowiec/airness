package eu.ciechanowiec.airness.errorprone.regex;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.errorprone.ErrorProneRule;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AirnessRegexIsMinimalTest {

    private static final String CHECK = AirnessRegexIsMinimal.class.getSimpleName();

    @Test
    void reportsAConstantExpressionInEveryMethodThatReadsOne(@TempDir Path directory) {
        String source = """
            package example;

            import static java.util.regex.Pattern.compile;

            import java.util.Scanner;
            import java.util.regex.Pattern;

            final class Expressions {
                private static final String DASH = "\\\\-";

                Object read(String text) {
                    Pattern.compile("a\\\\-b").hashCode(); /* reported */
                    Pattern.compile("[a]", Pattern.CASE_INSENSITIVE).hashCode(); /* reported */
                    compile("a|b").hashCode(); /* reported */
                    boolean matched = Pattern.matches("(?:a)", text); /* reported */
                    matched &= text.matches("[aa]"); /* reported */
                    String[] parts = text.split("\\\\:"); /* reported */
                    parts = text.split("x" + DASH, 2); /* reported */
                    parts = text.splitWithDelimiters("\\\\/", 0); /* reported */
                    String replaced = text.replaceAll("a||b", "-"); /* reported */
                    replaced = replaced.replaceFirst(DASH, "-"); /* reported */
                    new Scanner(text).useDelimiter("\\\\,").close(); /* reported */
                    return matched ? parts : replaced;
                }
            }
            """;
        assertEquals(ErrorProneRule.marked(source), ErrorProneRule.findings(directory, CHECK, source));
    }

    @Test
    void reportsEachProblemOfAnExpression(@TempDir Path directory) {
        String source = """
            package example;

            import java.util.regex.Pattern;

            final class Expressions {
                Object read() {
                    return Pattern.compile("[a]\\\\-(?:b)"); /* reported */ /* reported */ /* reported */
                }
            }
            """;
        assertEquals(ErrorProneRule.marked(source), ErrorProneRule.findings(directory, CHECK, source));
    }

    @Test
    void leavesExpressionsItCannotReadOrDoesNotJudgeAlone(@TempDir Path directory) {
        String source = """
            package example;

            import java.util.regex.Pattern;

            final class Expressions {
                Object read(String text, String regex, int flags) {
                    Pattern.compile("a\\\\-b", Pattern.COMMENTS).hashCode();
                    Pattern.compile("a\\\\-b", Pattern.LITERAL | Pattern.CASE_INSENSITIVE).hashCode();
                    Pattern.compile("a\\\\-b", flags).hashCode();
                    Pattern.compile(regex + "\\\\-").hashCode();
                    String replaced = text.replaceAll("a", "\\\\-");
                    replaced = replaced.replace("a|b", "\\\\-");
                    return replaced.matches("\\\\.\\\\d[\\\\]]");
                }
            }
            """;
        assertEquals(List.of(), ErrorProneRule.findings(directory, CHECK, source));
    }
}

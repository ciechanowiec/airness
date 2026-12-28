package eu.ciechanowiec.airness.errorprone.regex;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.errorprone.ErrorProneRule;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AirnessRegexRepeatsWithoutRecursionTest {

    private static final String CHECK = AirnessRegexRepeatsWithoutRecursion.class.getSimpleName();

    @Test
    void reportsARepeatedAlternationInEveryMethodThatReadsAConstantExpression(@TempDir Path directory) {
        String source = """
            package example;

            import java.util.Scanner;
            import java.util.regex.Pattern;

            final class Expressions {
                private static final String WORDS = "(?:a|bc)*";
                private static final Pattern SAFE = Pattern.compile("(?:a|bc)*+");

                Object read(String text, String regex) {
                    Pattern.compile(WORDS).hashCode(); /* reported */
                    Pattern.compile("(?:a|bc)+", Pattern.CASE_INSENSITIVE).hashCode(); /* reported */
                    boolean matched = Pattern.matches("(?:a|bc)*", text); /* reported */
                    matched &= text.matches(WORDS + "x"); /* reported */
                    String[] parts = text.split("(a|bc)+"); /* reported */
                    String replaced = text.replaceAll("(a|bc)+", "-"); /* reported */
                    replaced = replaced.replaceFirst("(a|bc)+", "-"); /* reported */
                    new Scanner(text).useDelimiter("(a|bc)+").close(); /* reported */
                    Pattern.compile("(?:a|bc)*", Pattern.LITERAL).hashCode();
                    Pattern.compile(regex + "(?:a|bc)*").hashCode();
                    replaced = replaced.replace("(?:a|bc)*", "-");
                    return SAFE.matcher(replaced).matches() && matched ? parts : replaced;
                }
            }
            """;
        assertEquals(ErrorProneRule.marked(source), ErrorProneRule.findings(directory, CHECK, source));
    }
}

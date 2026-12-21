package eu.ciechanowiec.airness.errorprone.correctness;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.errorprone.ErrorProneRule;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AirnessFormatStringIsNotConcatenatedTest {

    private static final String CHECK = AirnessFormatStringIsNotConcatenated.class.getSimpleName();

    @Test
    void reportsDataConcatenatedIntoAFormatStringInEachSpelling(@TempDir Path directory) {
        String source = """
            package example;

            import java.io.Console;
            import java.io.PrintStream;
            import java.io.PrintWriter;
            import java.text.MessageFormat;
            import java.util.Formatter;
            import java.util.Locale;

            class Messages {
                void write(
                    String name, int count, PrintStream out, PrintWriter writer, Formatter formatter, Console console
                ) {
                    String.format("Hello " + name + ", you have %d items", count); /* reported */
                    String.format(Locale.ROOT, "Hello " + name, count); /* reported */
                    String.format(("Hello " + name)); /* reported */
                    ("Hello " + name + " %d").formatted(count); /* reported */
                    out.printf("Hello " + name + "%n"); /* reported */
                    out.format(Locale.ROOT, name + " %d%n", count); /* reported */
                    writer.printf(name + " %d%n", count); /* reported */
                    formatter.format(name + " %d", count); /* reported */
                    console.printf(name + " %d%n", count); /* reported */
                    console.format(name + " %d%n", count); /* reported */
                    MessageFormat.format("Hello " + name + " {0}", count); /* reported */
                }
            }
            """;
        assertEquals(ErrorProneRule.marked(source), ErrorProneRule.findings(directory, CHECK, source));
    }

    @Test
    void passesAConstantFormatStringAndDataPassedAsAnArgument(@TempDir Path directory) {
        String source = """
            package example;

            import java.io.PrintStream;
            import java.text.MessageFormat;
            import java.util.Locale;

            class Messages {
                private static final String PREFIX = "Hello ";

                void write(String name, String pattern, int count, PrintStream out) {
                    String.format("Hello %s, you have %d items", name, count);
                    String.format(PREFIX + "%s", name);
                    String.format("Hello " + "%s", name);
                    String.format(Locale.ROOT, "%s", "Hello " + name);
                    String.format(pattern, name);
                    (PREFIX + "%s").formatted(name);
                    out.printf("%s%n", PREFIX + name);
                    out.println("Hello " + name);
                    MessageFormat.format(PREFIX + "{0}", name);
                    String.valueOf("Hello " + name);
                }
            }
            """;
        assertEquals(List.of(), ErrorProneRule.findings(directory, CHECK, source));
    }
}

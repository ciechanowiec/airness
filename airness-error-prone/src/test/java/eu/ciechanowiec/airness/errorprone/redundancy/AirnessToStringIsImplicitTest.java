package eu.ciechanowiec.airness.errorprone.redundancy;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.errorprone.ErrorProneRule;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AirnessToStringIsImplicitTest {

    private static final String CHECK = AirnessToStringIsImplicit.class.getSimpleName();

    @Test
    void reportsAnExplicitCallWhereTheValueIsConvertedAnyway(@TempDir Path directory) {
        String source = """
            package example;

            import java.io.PrintStream;
            import java.io.PrintWriter;
            import java.util.Formatter;
            import java.util.Locale;

            final class Texts {
                String convert(Object value, StringBuilder builder, StringBuffer buffer, PrintStream out,
                               PrintWriter writer, Formatter formatter, String name) {
                    String text = "value " + value.toString(); /* reported */
                    text = value.toString() + " value"; /* reported */
                    text = name + value.toString() + 1; /* reported */
                    text += value.toString(); /* reported */
                    text = "(" + (value.toString()) + ")"; /* reported */
                    text = String.valueOf(value.toString()); /* reported */
                    builder.append(value.toString()); /* reported */
                    buffer.append(value.toString()); /* reported */
                    out.println(value.toString()); /* reported */
                    out.print(value.toString()); /* reported */
                    writer.println(value.toString()); /* reported */
                    text = String.format("%s and %d", value.toString(), 1); /* reported */
                    text = String.format(Locale.ROOT, "%d and %S", 1, value.toString()); /* reported */
                    text = "%2$s %1$s".formatted(name, value.toString()); /* reported */
                    text = "%s %<-8s".formatted(value.toString()); /* reported */
                    out.printf("%-10.3s%n", value.toString()); /* reported */
                    writer.format("%s", value.toString()); /* reported */
                    formatter.format("%s", value.toString()); /* reported */
                    text = name + this.name().toString(); /* reported */
                    return text;
                }

                String name() {
                    return "name";
                }
            }
            """;
        assertEquals(ErrorProneRule.marked(source), ErrorProneRule.findings(directory, CHECK, source));
    }

    @Test
    void acceptsACallNoConversionMakesRedundant(@TempDir Path directory) {
        String source = """
            package example;

            import java.util.Formattable;
            import java.util.Formatter;

            class Texts {
                String keep(Object value, Object other, char[] letters, StringBuilder builder, String format,
                            Formattable formattable) {
                    this.consume(value.toString());
                    String text = 1 + value.toString();
                    text = value.toString() + other.toString();
                    text = "letters " + letters.toString();
                    text = "self " + toString();
                    text = "parent " + super.toString();
                    text = String.format(format, value.toString());
                    text = String.format("%d %s", value.toString().length(), other);
                    text = String.format("%s", formattable.toString());
                    builder.append(value.toString(), 0, 1);
                    boolean same = "value".equals(value.toString());
                    return same ? text : value.toString();
                }

                void consume(String text) {
                    text.hashCode();
                }

                static final class Shown implements Formattable {
                    @Override
                    public void formatTo(Formatter formatter, int flags, int width, int precision) {
                        formatter.format("shown");
                    }
                }
            }
            """;
        assertEquals(List.of(), ErrorProneRule.findings(directory, CHECK, source));
    }

    @Test
    void acceptsTheTextOfAParsedIdentifierOrNumberWrittenOut(@TempDir Path directory) {
        String source = """
            package example;

            import java.util.UUID;

            final class Texts {
                String name(UUID id, Integer page) {
                    String text = id.toString() + ".pdf";
                    text = "/orders/%s".formatted(id.toString());
                    return text + page.toString();
                }
            }
            """;
        assertEquals(List.of(), ErrorProneRule.findings(directory, CHECK, source));
    }

    @Test
    void readsTheConversionsOfAFormat() {
        assertAll(
            () -> assertTrue(AirnessToStringIsImplicit.onlyAsString("%s", 0)),
            () -> assertTrue(AirnessToStringIsImplicit.onlyAsString("%d %s", 1)),
            () -> assertTrue(AirnessToStringIsImplicit.onlyAsString("%%s %n%s", 0)),
            () -> assertTrue(AirnessToStringIsImplicit.onlyAsString("%2$s %1$d", 1)),
            () -> assertTrue(AirnessToStringIsImplicit.onlyAsString("%s %<S", 0)),
            () -> assertFalse(AirnessToStringIsImplicit.onlyAsString("%s %<d", 0)),
            () -> assertFalse(AirnessToStringIsImplicit.onlyAsString("%#s", 0)),
            () -> assertFalse(AirnessToStringIsImplicit.onlyAsString("%tY", 0)),
            () -> assertFalse(AirnessToStringIsImplicit.onlyAsString("%s", 1)),
            () -> assertFalse(AirnessToStringIsImplicit.onlyAsString("%1$s %1$x", 0))
        );
    }
}

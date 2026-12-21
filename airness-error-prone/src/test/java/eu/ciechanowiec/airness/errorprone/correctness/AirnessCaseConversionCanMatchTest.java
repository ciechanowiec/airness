package eu.ciechanowiec.airness.errorprone.correctness;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.errorprone.ErrorProneRule;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AirnessCaseConversionCanMatchTest {

    private static final String CHECK = AirnessCaseConversionCanMatch.class.getSimpleName();

    @Test
    void reportsAComparisonThatCanNeverMatchInEachSpelling(@TempDir Path directory) {
        String source = """
            package example;

            import java.util.Locale;
            import java.util.Objects;

            class Commands {
                private static final String QUIT = "Quit";

                boolean known(String text) {
                    return text.toUpperCase(Locale.ROOT).equals("Start") /* reported */
                        || "stop".equals(text.toUpperCase()) /* reported */
                        || text.toLowerCase(Locale.ROOT).equals(QUIT) /* reported */
                        || Objects.equals(text.toLowerCase(Locale.ROOT), "PAUSE") /* reported */
                        || Objects.equals("pause", text.toUpperCase(Locale.ROOT)) /* reported */
                        || text.toUpperCase(Locale.ROOT).trim().startsWith("re") /* reported */
                        || (text.toLowerCase(Locale.ROOT).strip()).endsWith("X") /* reported */
                        || text.toUpperCase(Locale.ROOT).substring(1).contains("ab") /* reported */
                        || text.toUpperCase(Locale.ROOT).contentEquals("ab"); /* reported */
                }

                int code(String text) {
                    switch (text.toLowerCase(Locale.ROOT)) {
                        case "start":
                            return 1;
                        case "Stop": /* reported */
                            return 2;
                        default:
                            return 0;
                    }
                }

                int arrow(String text) {
                    return switch (text.toUpperCase(Locale.ROOT)) {
                        case "START" -> 1;
                        case "stop", "PAUSE" -> 2; /* reported */
                        default -> 0;
                    };
                }
            }
            """;
        assertEquals(ErrorProneRule.marked(source), ErrorProneRule.findings(directory, CHECK, source));
    }

    @Test
    void passesAComparisonTheConversionCanMatch(@TempDir Path directory) {
        String source = """
            package example;

            import java.util.Locale;
            import java.util.Objects;

            class Commands {
                boolean known(String text, String other) {
                    return text.toUpperCase(Locale.ROOT).equals("START")
                        || text.toLowerCase(Locale.ROOT).equals("stop")
                        || text.toUpperCase(Locale.ROOT).equals("ß")
                        || text.toUpperCase(Locale.ROOT).equals("42-?")
                        || text.toUpperCase(Locale.ROOT).equals(other)
                        || text.toUpperCase(Locale.ROOT).equalsIgnoreCase("start")
                        || text.equals("Start")
                        || text.trim().startsWith("re")
                        || text.toUpperCase(Locale.ROOT).concat("x").endsWith("x")
                        || Objects.equals(text.toLowerCase(Locale.ROOT), "pause");
                }

                int code(String text) {
                    return switch (text.toLowerCase(Locale.ROOT)) {
                        case "start" -> 1;
                        default -> 0;
                    };
                }
            }
            """;
        assertEquals(List.of(), ErrorProneRule.findings(directory, CHECK, source));
    }
}

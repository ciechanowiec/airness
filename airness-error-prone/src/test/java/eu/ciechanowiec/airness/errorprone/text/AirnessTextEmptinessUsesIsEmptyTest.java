package eu.ciechanowiec.airness.errorprone.text;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.errorprone.ErrorProneRule;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class AirnessTextEmptinessUsesIsEmptyTest {

    private static final String CHECK = AirnessTextEmptinessUsesIsEmpty.class.getSimpleName();

    @ParameterizedTest
    @ValueSource(
        strings = {
            "text.length() == 0", "text.length() != 0", "text.length() > 0", "text.length() < 1",
            "text.length() >= 1", "text.length() <= 0", "0 == text.length()", "0 != text.length()",
            "0 < text.length()", "1 > text.length()", "1 <= text.length()", "0 >= text.length()",
            "(text.length()) == 0", "text.length() == NONE", "builder.length() > 0", "sequence.length() == 0",
            "text.strip().length() == 0", "text.length() == 0L", "0L < text.length()"
        }
    )
    void reportsALengthComparedForEmptiness(String comparison, @TempDir Path directory) {
        String source = """
            package example;

            class Texts {
                private static final int NONE = 0;

                boolean judge(String text, StringBuilder builder, CharSequence sequence) {
                    return %s;
                }
            }
            """.formatted(comparison);
        assertEquals(List.of(7L), ErrorProneRule.findings(directory, CHECK, source));
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
            "text.isEmpty()", "text.length() > 1", "text.length() == 1", "text.length() < 0",
            "text.length() >= 0", "text.length() <= 1", "0 > text.length()", "1 < text.length()",
            "text.length() == limit", "text.length() + 0 == 0", "values.length == 0", "measured.length() == 0",
            "text.length() == 0.0", "text.length() != 1L"
        }
    )
    void acceptsAComparisonThatIsNotAboutEmptiness(String comparison, @TempDir Path directory) {
        String source = """
            package example;

            class Texts {
                boolean judge(String text, int limit, int[] values, Measured measured) {
                    return %s;
                }

                interface Measured {
                    int length();
                }
            }
            """.formatted(comparison);
        assertEquals(List.of(), ErrorProneRule.findings(directory, CHECK, source));
    }

    @Test
    void reportsEveryComparisonInACondition(@TempDir Path directory) {
        String source = """
            package example;

            class Texts {
                String join(String first, StringBuilder second) {
                    if (first.length() == 0 && second.length() != 0) { /* reported */ /* reported */
                        return second.toString();
                    }
                    return first;
                }
            }
            """;
        assertEquals(ErrorProneRule.marked(source), ErrorProneRule.findings(directory, CHECK, source));
    }
}

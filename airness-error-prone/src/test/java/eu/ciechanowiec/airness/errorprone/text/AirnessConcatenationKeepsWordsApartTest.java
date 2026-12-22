package eu.ciechanowiec.airness.errorprone.text;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.errorprone.ErrorProneRule;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class AirnessConcatenationKeepsWordsApartTest {

    private static final String CHECK = AirnessConcatenationKeepsWordsApart.class.getSimpleName();

    private static final int LONG = 30_000;

    @ParameterizedTest
    @ValueSource(
        strings = {
            "\"Found\" + \"items\"", "\"Found\" + count", "count + \"Items\"", "\"Found\" + value",
            "\"Found\" + boxed", "PREFIX + \"items\"", "\"Version\" + 2", "\"Found\" + 'x'", "(\"Found\") + count",
            "\"Found\" + (count)", "\"Ünder\" + \"ß\"", "\"Total\" + ratio", "\"Found\" + (count + 1)"
        }
    )
    void reportsWordsThatRunTogether(String concatenation, @TempDir Path directory) {
        String source = """
            package example;

            class Messages {
                private static final String PREFIX = "Found";

                String describe(int count, Object value, Integer boxed, double ratio) {
                    return %s;
                }
            }
            """.formatted(concatenation);
        assertEquals(List.of(7L), ErrorProneRule.findings(directory, CHECK, source));
    }

    @Test
    void reportsEachBoundaryOfAChain(@TempDir Path directory) {
        String source = """
            package example;

            class Messages {
                String describe(int count, String name) {
                    String first = "Found" + count + "items"; /* reported */
                    String second = ("Found" + count) + ("items" + name); /* reported */
                    String third = name + "Found" + count + " items"; /* reported */
                    String fourth = "SELECT column" /* reported */
                        + "FROM table";
                    String fifth = "SELECT column " + "FROM table" + "WHERE" + " id = 1"; /* reported */
                    String sixth = "Found" + "items" + count; /* reported */ /* reported */
                    String seventh = "path/" + "name" + "-" + "suffix" + "" + "end";
                    String eighth = "Found" /* "quoted */ + "items"; /* reported */
                    String ninth = "Found\\n" + "items " + "Found\\\\" + "items " + "Found\\u0020" + "items";
                    String tenth = "Found\\u0041" + "items"; /* reported */
                    String eleventh = /* reported */ \"""
                        Found\""" + "items";
                    String twelfth = "Found " + \"""
                        items
                        \""" + "Found\\s" + "items" + " a+b";
                    return first + second + third + fourth + fifth + sixth + seventh + eighth + ninth + tenth + eleventh
                        + twelfth;
                }
            }
            """;
        assertEquals(ErrorProneRule.marked(source), ErrorProneRule.findings(directory, CHECK, source));
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
            "\"Found \" + count + \" items\"", "\"path/\" + count", "\"key=\" + count", "\"name.\" + count",
            "\"name-\" + count", "\"name_\" + count", "\"name:\" + count", "\"Found\" + name", "name + \"items\"",
            "\"Found\" + builder", "\"Found\" + letter", "\"Found\" + boxedLetter", "\"Line%n\" + count",
            "\"\" + count", "count + \"\"", "\"Found\\n\" + count", "count + \"\\titems\"", "\"Found\" + \" items\"",
            "\"(\" + count + \")\"", "String.valueOf(count + other)", "name + other",
            "count > other ? name : \"\"", "\"item\" + count", "count + \"items\"", "\"use\" + \"case\""
        }
    )
    void acceptsABoundaryWithASeparatorOrAText(String concatenation, @TempDir Path directory) {
        String source = """
            package example;

            class Messages {
                Object describe(
                    int count, int other, String name, StringBuilder builder, char letter, Character boxedLetter
                ) {
                    return %s;
                }
            }
            """.formatted(concatenation);
        assertEquals(List.of(), ErrorProneRule.findings(directory, CHECK, source));
    }

    /**
     * A constant holds up to 65535 bytes, and the reading of its source must not take a stack frame for each of
     * its characters, or a long literal ends the compilation.
     */
    @ParameterizedTest
    @ValueSource(strings = {"\"%s\"", "\"\"\"\n%s\"\"\"", "\"\"\"\na \"\"%s\"\"\""})
    void readsALiteralOfAnyLength(String literal, @TempDir Path directory) {
        String source = """
            package example;

            class Messages {
                static final String LONG = "Found" + %s;
            }
            """.formatted(literal.formatted("a\\t".repeat(LONG)));
        assertEquals(List.of(4L), ErrorProneRule.findings(directory, CHECK, source));
    }
}

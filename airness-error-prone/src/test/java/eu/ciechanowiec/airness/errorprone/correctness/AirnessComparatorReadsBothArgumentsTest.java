package eu.ciechanowiec.airness.errorprone.correctness;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.errorprone.ErrorProneRule;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AirnessComparatorReadsBothArgumentsTest {

    private static final String CHECK = AirnessComparatorReadsBothArguments.class.getSimpleName();

    @Test
    void reportsAComparatorThatIgnoresAnArgumentInEachSpelling(@TempDir Path directory) {
        String source = """
            package example;

            import java.util.Comparator;

            class Orders {
                static final Comparator<String> FIRST = (left, right) -> left.length(); /* reported */
                static final Comparator<String> COPIED = (left, right) -> right.compareTo(right); /* reported */
                static final Comparator<String> UNNAMED = (left, _) -> left.length(); /* reported */
                static final Comparator<String> TYPED = (String left, String right) -> right.length(); /* reported */
                static final Comparator<String> BLOCK = (left, right) -> { /* reported */
                    return left.length();
                };

                static final Comparator<String> ANONYMOUS = new Comparator<>() {
                    @Override
                    public int compare(String left, String right) { /* reported */
                        return left.length();
                    }
                };

                static final class ByLength implements Comparator<String> {
                    @Override
                    public int compare(String left, String right) { /* reported */
                        return Integer.compare(right.length(), 0);
                    }
                }
            }
            """;
        assertEquals(ErrorProneRule.marked(source), ErrorProneRule.findings(directory, CHECK, source));
    }

    @Test
    void passesAComparatorThatReadsBothOrNeither(@TempDir Path directory) {
        String source = """
            package example;

            import java.util.Comparator;
            import java.util.function.BiFunction;
            import java.util.function.ToIntFunction;

            abstract class Orders implements Comparator<String> {
                static final Comparator<String> BOTH = (left, right) -> Integer.compare(left.length(), right.length());
                static final Comparator<String> NEITHER = (left, right) -> 0;
                static final Comparator<String> REFERENCE = String::compareTo;
                static final Comparator<String> NATURAL = Comparator.comparing(text -> text.length());
                static final ToIntFunction<String> KEY = text -> 0;
                static final BiFunction<String, String, Integer> OTHER = (left, right) -> left.length();

                static final class ByLength implements Comparator<String> {
                    @Override
                    public int compare(String left, String right) {
                        Comparator<String> inner = (first, second) -> Integer.compare(first.length(), second.length());
                        return inner.compare(left, right);
                    }
                }

                int compare(String only) {
                    return only.length();
                }
            }
            """;
        assertEquals(List.of(), ErrorProneRule.findings(directory, CHECK, source));
    }
}

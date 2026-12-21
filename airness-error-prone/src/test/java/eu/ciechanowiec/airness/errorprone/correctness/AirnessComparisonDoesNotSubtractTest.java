package eu.ciechanowiec.airness.errorprone.correctness;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.errorprone.ErrorProneRule;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AirnessComparisonDoesNotSubtractTest {

    private static final String CHECK = AirnessComparisonDoesNotSubtract.class.getSimpleName();

    @Test
    void reportsADifferenceANaturalOrderingReturnsInEachSpelling(@TempDir Path directory) {
        String source = """
            package example;

            class Version implements Comparable<Version> {
                private final int major;
                private final long build;

                Version(int major, long build) {
                    this.major = major;
                    this.build = build;
                }

                @Override
                public int compareTo(Version other) {
                    if (this.major != other.major) {
                        return this.major - other.major; /* reported */
                    }
                    if (major > 0) {
                        return (major - other.major); /* reported */
                    }
                    if (this.build > 0) {
                        return Long.signum(this.build - other.build); /* reported */
                    }
                    return (int) (this.build - other.build); /* reported */
                }
            }
            """;
        assertEquals(ErrorProneRule.marked(source), ErrorProneRule.findings(directory, CHECK, source));
    }

    @Test
    void reportsADifferenceAComparatorReturnsInEachSpelling(@TempDir Path directory) {
        String source = """
            package example;

            import java.util.Comparator;

            class Orders {
                static final Comparator<Integer> BOXED = (left, right) -> left - right; /* reported */
                static final Comparator<int[]> BLOCK = (left, right) -> {
                    return left[0] - right[0]; /* reported */
                };
                static final Comparator<Double> TRUNCATED = (left, right) -> (int) (left - right); /* reported */
                static final Comparator<Integer> SIGNED = (left, right) -> Integer.signum(left - right); /* reported */

                static final Comparator<String> ANONYMOUS = new Comparator<>() {
                    @Override
                    public int compare(String left, String right) {
                        return left.hashCode() - right.hashCode(); /* reported */
                    }
                };

                static final class ByHash implements Comparator<Object> {
                    @Override
                    public int compare(Object left, Object right) {
                        return left.hashCode() - right.hashCode(); /* reported */
                    }
                }
            }
            """;
        assertEquals(ErrorProneRule.marked(source), ErrorProneRule.findings(directory, CHECK, source));
    }

    @Test
    void passesADifferenceThatCannotOverflowOrIsNoOrdering(@TempDir Path directory) {
        String source = """
            package example;

            import java.util.Collection;
            import java.util.Comparator;
            import java.util.Map;
            import java.util.function.IntBinaryOperator;
            import java.util.function.Supplier;

            class Safe {
                static final Comparator<Integer> COMPARED = Integer::compare;
                static final Comparator<Character> CHARACTERS = (left, right) -> left - right;
                static final Comparator<byte[]> BYTES = (left, right) -> left[0] - right[0];
                static final Comparator<short[]> SHORTS = (left, right) -> left[0] - right[0];
                static final Comparator<String> LENGTHS = (left, right) -> left.length() - right.length();
                static final Comparator<Collection<?>> SIZES = (left, right) -> left.size() - right.size();
                static final Comparator<Map<?, ?>> ENTRIES = (left, right) -> left.size() - right.size();
                static final Comparator<int[]> ARRAYS = (left, right) -> left.length - right.length;
                static final Comparator<Object> CONSTANT = (left, right) -> 2 - 1;
                static final Comparator<Double> SIGNUM = (left, right) -> (int) Math.signum(left - right);
                static final Comparator<Integer> DELEGATED = (left, right) -> Integer.compare(left - 1, right);
                static final IntBinaryOperator MINUS = (left, right) -> left - right;

                static final Comparator<Integer> NESTED = (left, right) -> {
                    Supplier<Integer> difference = () -> left - right;
                    return Integer.compare(difference.get(), 0);
                };

                int distance(int left, int right) {
                    return left - right;
                }
            }
            """;
        assertEquals(List.of(), ErrorProneRule.findings(directory, CHECK, source));
    }
}

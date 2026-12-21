package eu.ciechanowiec.airness.errorprone.inference;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.errorprone.ErrorProneRule;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AirnessTypeArgumentsAreInferredTest {

    private static final String CHECK = AirnessTypeArgumentsAreInferred.class.getSimpleName();

    private static final String SIZES = """
        package example;

        import java.util.List;

        final class Sizes {
            static int of(List<String> values) {
                return values.size();
            }

            static <T> T same(T value) {
                return value;
            }
        }
        """;

    @Test
    void reportsTypeArgumentsATargetSupplies(@TempDir Path directory) {
        String source = """
            package example;

            import java.util.Collections;
            import java.util.List;

            final class Calls {
                private List<String> held = List.of();

                List<String> returned() {
                    return Collections.<String>emptyList(); /* reported */
                }

                void stored() {
                    List<String> local = Collections.<String>emptyList(); /* reported */
                    this.held = Collections.<String>emptyList(); /* reported */
                    local.addAll(this.held);
                }
            }
            """;
        assertEquals(ErrorProneRule.marked(source), ErrorProneRule.findings(directory, CHECK, source));
    }

    @Test
    void reportsTypeArgumentsInferenceArrivesAtElsewhere(@TempDir Path directory) {
        String source = """
            package example;

            import java.util.ArrayList;
            import java.util.Collections;
            import java.util.List;
            import java.util.function.Supplier;
            import java.util.stream.Stream;

            final class Calls {
                int argument() {
                    return Sizes.of(Collections.<String>emptyList()); /* reported */
                }

                int receiver() {
                    return Sizes.<String>same("x").length(); /* reported */
                }

                Supplier<List<String>> lambdaBody() {
                    return () -> Collections.<String>emptyList(); /* reported */
                }

                Stream<String> conditional(boolean some) {
                    return Stream.concat(Stream.of("a"), some ? Stream.of("b") : Stream.<String>empty()); /* reported */
                }

                int constructed() {
                    return new ArrayList<String>(Collections.<String>emptyList()).size(); /* reported */
                }
            }
            """;
        assertEquals(
            ErrorProneRule.marked(source), ErrorProneRule.findingsInFirst(directory, CHECK, "main", source, SIZES)
        );
    }

    @Test
    void reportsTypeArgumentsInferredBesideInferredTypes(@TempDir Path directory) {
        String source = """
            package example;

            import java.util.Collections;
            import java.util.List;
            import java.util.Scanner;
            import java.util.function.Supplier;

            final class Calls {
                void implicitParameters(List<String> names) {
                    String first = names.getFirst();
                    names.forEach(name -> Sizes.of(Collections.<String>emptyList())); /* reported */
                    var size = Sizes.of((Collections.<String>emptyList())); /* reported */
                    names.add(String.valueOf(size) + first);
                    if (names.isEmpty()) {
                        return;
                    }
                    for (var name : names) {
                        name.hashCode();
                    }
                    for (var index = 0; index < size; index++) {
                        names.add(first);
                    }
                    try (var scanner = new Scanner(first)) {
                        Object read = scanner.next();
                        names.add(read instanceof String text ? text : first);
                    }
                }

                Supplier<Integer> blockLambda() {
                    return () -> {
                        return Sizes.of(Collections.<String>emptyList()); /* reported */
                    };
                }

                long primitive() {
                    return Sizes.of(Collections.<String>emptyList()); /* reported */
                }
            }
            """;
        assertEquals(
            ErrorProneRule.marked(source), ErrorProneRule.findingsInFirst(directory, CHECK, "main", source, SIZES)
        );
    }

    @Test
    void reportsAWitnessALambdaTargetMakesRedundant(@TempDir Path directory) {
        String source = """
            package example;

            import static org.junit.jupiter.api.Assertions.assertAll;
            import static org.junit.jupiter.api.Assertions.assertEquals;

            import java.util.List;
            import org.junit.jupiter.api.function.Executable;

            final class Checks {
                void check(List<String> names) {
                    assertAll(names.stream().<Executable>map(name -> () -> assertEquals(name, name))); /* reported */
                }
            }
            """;
        assertEquals(ErrorProneRule.marked(source), ErrorProneRule.findingsIn(directory, CHECK, "test", source));
    }

    @Test
    void acceptsTypeArgumentsThatChangeWhatIsInferred(@TempDir Path directory) {
        String source = """
            package example;

            import java.util.Collections;
            import java.util.List;
            import java.util.Objects;
            import java.util.stream.Stream;

            final class Calls {
                private final int field = Sizes.of(Collections.<String>emptyList());

                int receiver() {
                    return Collections.<String>emptyList().size() + Objects.<Object>requireNonNull("x").hashCode();
                }

                String implicit() {
                    var values = Collections.<String>emptyList();
                    return values.toString() + this.field;
                }

                String overloaded() {
                    return this.describe(Collections.<Object>emptyList());
                }

                long needed() {
                    return Stream.<Number>of(1, 2.0).count();
                }

                String describe(List<String> values) {
                    return "strings " + values;
                }

                String describe(Object value) {
                    return "object " + value;
                }
            }
            """;
        assertEquals(List.of(), ErrorProneRule.findingsInFirst(directory, CHECK, "main", source, SIZES));
    }

    @Test
    void leavesTheTypeArgumentsInABodyDeclaringAClassAlone(@TempDir Path directory) {
        String source = """
            package example;

            import java.util.stream.Stream;

            final class Calls {
                Object anonymous() {
                    Runnable task = new Runnable() {
                        @Override
                        public void run() {
                            Runtime.getRuntime().gc();
                        }
                    };
                    return Stream.concat(Stream.of(task), Stream.<Object>empty());
                }
            }
            """;
        assertEquals(List.of(), ErrorProneRule.findings(directory, CHECK, source));
    }
}

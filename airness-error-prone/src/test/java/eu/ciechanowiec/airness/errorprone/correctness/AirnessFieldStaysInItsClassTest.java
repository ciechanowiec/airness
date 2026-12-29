package eu.ciechanowiec.airness.errorprone.correctness;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.errorprone.ErrorProneRule;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AirnessFieldStaysInItsClassTest {

    private static final String CHECK = AirnessFieldStaysInItsClass.class.getSimpleName();

    private static final String BASE = """
        package example;

        public class Base {
            protected int shared;
            protected static int counted;
            int packaged;
            public int open;
        }
        """;

    @Test
    void reportsAnOuterClassThatReadsAFieldOfANestedOne(@TempDir Path directory) {
        String source = """
            package example;

            import java.util.function.Supplier;

            class Outer {
                int read(Reader reader) {
                    return reader.judged; /* reported */
                }

                int parenthesized(Reader reader) {
                    return (reader).judged; /* reported */
                }

                int created() {
                    return new Reader().judged; /* reported */
                }

                int called(Supplier<Reader> readers) {
                    return readers.get().judged; /* reported */
                }

                int cast(Object reader) {
                    return ((Reader) reader).judged; /* reported */
                }

                int chained(Reader reader) {
                    return reader.next.judged; /* reported */ /* reported */
                }

                Supplier<String> referenced(Reader reader) {
                    return reader.name::trim; /* reported */
                }

                Supplier<Integer> deferred(Reader reader) {
                    return () -> reader.judged; /* reported */
                }

                private static final class Reader {
                    private int judged;
                    private String name = "";
                    private Reader next;
                }
            }
            """;
        assertEquals(ErrorProneRule.marked(source), ErrorProneRule.findings(directory, CHECK, source));
    }

    @Test
    void reportsEachFormOfAssigningAFieldOfANestedClass(@TempDir Path directory) {
        String source = """
            package example;

            class Outer {
                void assigned(Reader reader) {
                    reader.judged = 1; /* reported */
                    reader.judged += 1; /* reported */
                    reader.judged++; /* reported */
                }

                private static final class Reader {
                    private int judged;
                }
            }
            """;
        assertEquals(ErrorProneRule.marked(source), ErrorProneRule.findings(directory, CHECK, source));
    }

    @Test
    void reportsANestedClassThatReadsAnotherInstanceOfTheOuterOne(@TempDir Path directory) {
        String source = """
            package example;

            class Outer {
                private int state;

                static final class Nested {
                    int read(Outer outer) {
                        return outer.state; /* reported */
                    }
                }

                Object anonymous(Outer other) {
                    return new Object() {
                        @Override
                        public int hashCode() {
                            return other.state; /* reported */
                        }
                    };
                }
            }
            """;
        assertEquals(ErrorProneRule.marked(source), ErrorProneRule.findings(directory, CHECK, source));
    }

    @Test
    void reportsTheFieldBehindTheAccessorOfARecord(@TempDir Path directory) {
        String source = """
            package example;

            class Outer {
                int read(Entry entry) {
                    return entry.value + entry.value(); /* reported */
                }

                private record Entry(int value) {
                }
            }
            """;
        assertEquals(ErrorProneRule.marked(source), ErrorProneRule.findings(directory, CHECK, source));
    }

    @Test
    void reportsAProtectedFieldOfAnotherObject(@TempDir Path directory) {
        String source = """
            package example;

            class Neighbour {
                int read(Base base) {
                    return base.shared; /* reported */
                }
            }
            """;
        String inherited = """
            package example;

            class Child %s Base {
                int read(Child other) {
                    return other.shared; /* reported */
                }
            }
            """.formatted(ErrorProneRule.EXTENDS);
        assertEquals(
            ErrorProneRule.marked(source), ErrorProneRule.findingsInFirst(directory, CHECK, "main", source, BASE)
        );
        assertEquals(
            ErrorProneRule.marked(inherited), ErrorProneRule.findingsInFirst(directory, CHECK, "main", inherited, BASE)
        );
    }

    @Test
    void passesAnotherInstanceOfTheSameClass(@TempDir Path directory) {
        String source = """
            package example;

            import java.util.List;

            class Money<T> {
                private final int amount;

                Money(int amount) {
                    this.amount = amount;
                }

                Money(Money<T> other) {
                    this.amount = other.amount;
                }

                @Override
                public boolean equals(Object other) {
                    return other instanceof Money<?> money && money.amount == this.amount;
                }

                @Override
                public int hashCode() {
                    return this.amount;
                }

                static int total(List<Money<String>> all) {
                    return all.stream().mapToInt(money -> money.amount).sum();
                }
            }
            """;
        assertEquals(List.of(), ErrorProneRule.findings(directory, CHECK, source));
    }

    @Test
    void passesTheObjectsOwnFieldHoweverItNamesItself(@TempDir Path directory) {
        String source = """
            package example;

            class Child %s Base {
                private int own;

                int read() {
                    return this.own + (this).shared + super.shared + ((Base) this).shared + shared;
                }

                class Inner {
                    int read() {
                        return own + Child.this.own + Child.super.shared + ((Base) Child.this).shared;
                    }
                }
            }
            """.formatted(ErrorProneRule.EXTENDS);
        assertEquals(List.of(), ErrorProneRule.findingsInFirst(directory, CHECK, "main", source, BASE));
    }

    @Test
    void passesAFieldThatIsStaticOrNeitherPrivateNorProtected(@TempDir Path directory) {
        String source = """
            package example;

            import static example.Base.counted;
            import static java.lang.Math.max;

            class Neighbour {
                int read(Base base, int[] numbers) {
                    return base.packaged + max(base.open, counted) + Base.counted + Constants.LIMIT + numbers.length;
                }

                private static final class Constants {
                    private static final int LIMIT = 1;
                }
            }
            """;
        assertEquals(List.of(), ErrorProneRule.findingsInFirst(directory, CHECK, "main", source, BASE));
    }
}

package eu.ciechanowiec.airness.errorprone.correctness;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.errorprone.ErrorProneRule;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AirnessSignatureTypeIsVisibleTest {

    private static final String CHECK = AirnessSignatureTypeIsVisible.class.getSimpleName();

    private static final String HIDDEN = """
        package example;

        class Hidden extends Exception {
        }
        """;

    @Test
    void reportsAWiderMemberThatNamesANarrowerTypeInEachPosition(@TempDir Path directory) {
        String source = """
            package example;

            import java.util.List;

            public class Catalog {
                public Hidden field; /* reported */
                protected List<Hidden> listed; /* reported */

                public Catalog(Hidden seed) { /* reported */
                }

                public Hidden returned() { /* reported */
                    return null;
                }

                protected void taken(Hidden[] items) { /* reported */
                }

                public void thrown() throws Hidden { /* reported */
                }

                public List<? extends Hidden> bounded() { /* reported */
                    return List.of();
                }

                public <T extends Hidden> void typed(T item) { /* reported */
                }
            }
            """;
        assertEquals(
            ErrorProneRule.marked(source), ErrorProneRule.findingsInFirst(directory, CHECK, "main", source, HIDDEN)
        );
    }

    @Test
    void reportsATypeHiddenByItsOwnOrItsEnclosingVisibility(@TempDir Path directory) {
        String source = """
            package example;

            import java.util.function.Supplier;

            public class Catalog {
                public Supplier<Secret> secret() { /* reported */
                    return null;
                }

                public Inner.Deep deep() { /* reported */
                    return null;
                }

                private static final class Secret {
                }

                static class Inner {
                    public static final class Deep {
                    }
                }

                public interface Port {
                    Hidden fetch(); /* reported */
                }
            }
            """;
        assertEquals(
            ErrorProneRule.marked(source), ErrorProneRule.findingsInFirst(directory, CHECK, "main", source, HIDDEN)
        );
    }

    @Test
    void passesAMemberNoWiderThanTheTypesItNames(@TempDir Path directory) {
        String source = """
            package example;

            import java.util.List;

            public class Catalog {
                Hidden field;
                private Hidden kept;
                public String name;

                Hidden packaged() {
                    return null;
                }

                private Hidden owned() {
                    return null;
                }

                public <T> T typed(T item) {
                    return item;
                }

                public record Entry(Hidden value) {
                }

                private static final class Secret {
                    public Hidden exposed() {
                        return null;
                    }
                }

                static class Packaged {
                    public Hidden exposed() {
                        return null;
                    }

                    public List<Packaged> siblings() {
                        return List.of();
                    }
                }
            }
            """;
        assertEquals(List.of(), ErrorProneRule.findingsInFirst(directory, CHECK, "main", source, HIDDEN));
    }

    @Test
    void passesTheMembersOfAnAnonymousOrLocalClass(@TempDir Path directory) {
        String source = """
            package example;

            import java.util.function.Supplier;

            public class Catalog {
                public final Supplier<String> field = new Supplier<String>() {
                    @Override
                    public String get() {
                        return "";
                    }

                    public Hidden unused() {
                        return null;
                    }
                };

                public Supplier<String> anonymous() {
                    return new Supplier<String>() {
                        @Override
                        public String get() {
                            return Hidden.class.getName();
                        }

                        public Hidden unused() {
                            return null;
                        }
                    };
                }

                public void local() {
                    class Local {
                        public Hidden made() {
                            return null;
                        }
                    }
                    new Local().made();
                }
            }
            """;
        assertEquals(List.of(), ErrorProneRule.findingsInFirst(directory, CHECK, "main", source, HIDDEN));
    }
}

package eu.ciechanowiec.airness.errorprone.collection;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.errorprone.ErrorProneRule;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class AirnessIndexedLoopKeepsItsListTest {

    private static final String CHECK = AirnessIndexedLoopKeepsItsList.class.getSimpleName();

    @ParameterizedTest
    @ValueSource(
        strings = {
            "for (int i = 0; i < items.size(); i++)", "for (int i = 0; i < items.size(); ++i)",
            "for (int i = 0; i < items.size(); i += 1)", "for (int i = 0; i < items.size(); i = i + 1)",
            "for (int i = 0; i < items.size(); i = 1 + i)", "for (int i = 0; items.size() > i; i++)",
            "for (int i = 0; i <= items.size() - 1; i++)", "for (int i = 0; items.size() - 1 >= i; i++)",
            "for (int i = 0; (i < (items.size())); i++)", "for (int i = 2; i < this.items.size(); i++)"
        }
    )
    void reportsARemovalAtTheIndexOfALoopOverTheSize(String loop, @TempDir Path directory) {
        String source = """
            package example;

            import java.util.List;

            class Cleanup {
                private final List<String> items;

                Cleanup(List<String> items) {
                    this.items = items;
                }

                void clean() {
                    %s {
                        if (items.get(i).isBlank()) {
                            items.remove(i);
                        }
                    }
                }
            }
            """.formatted(loop);
        assertEquals(List.of(15L), ErrorProneRule.findings(directory, CHECK, source));
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
            "for (int i = 0, n = items.size(); i < n; i++)", "for (int n = items.size(), i = 0; i < n; i++)",
            "for (int i = 0, n = items.size(); n > i; i++)", "for (int i = 0, last = items.size() - 1; i <= last; i++)"
        }
    )
    void reportsAnyRemovalInALoopWhoseBoundWasReadBefore(String loop, @TempDir Path directory) {
        String source = """
            package example;

            import java.util.List;

            class Cleanup {
                void clean(List<String> items) {
                    %s {
                        if (items.get(i).isBlank()) {
                            items.remove(items.get(i));
                        }
                    }
                }
            }
            """.formatted(loop);
        assertEquals(List.of(9L), ErrorProneRule.findings(directory, CHECK, source));
    }

    @Test
    void reportsALoopWhoseBoundIsALocalDeclaredBeforeIt(@TempDir Path directory) {
        String source = """
            package example;

            import java.util.ArrayList;
            import java.util.List;

            class Cleanup {
                void clean(ArrayList<String> items, List<String> others) {
                    final int count = items.size();
                    int unrelated = others.size();
                    for (int i = 0; i < count; i++) {
                        items.remove(0); /* reported */
                        others.remove(0);
                    }
                    for (int i = 0; i < unrelated; i++) {
                        items.remove(0);
                    }
                    for (int i = 0; i < items.size(); i++) {
                        for (int j = 0; j < 2; j++) {
                            items.remove(i); /* reported */
                        }
                    }
                    if (!items.isEmpty()) {
                        for (int i = 0; i < count; i++) {
                            items.remove(0); /* reported */
                        }
                    }
                }
            }
            """;
        assertEquals(ErrorProneRule.marked(source), ErrorProneRule.findings(directory, CHECK, source));
    }

    @Test
    void reportsALoopWhoseBodyWritesOnlyOtherVariables(@TempDir Path directory) {
        String source = """
            package example;

            import java.util.List;

            class Cleanup {
                int clean(List<String> items, boolean verbose) {
                    int seen = 0;
                    for (int i = 0; i < items.size(); i++) {
                        seen++;
                        seen += 1;
                        seen = seen + i;
                        boolean quiet = !verbose;
                        seen = quiet ? -seen : seen;
                        items.remove(i); /* reported */
                    }
                    return seen;
                }
            }
            """;
        assertEquals(ErrorProneRule.marked(source), ErrorProneRule.findings(directory, CHECK, source));
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
            "for (int i = 0; i < items.size(); i--)", "for (int i = 0, j = 0; i < items.size(); j++)",
            "for (int i = 0; i < items.size(); i -= 1)", "for (int i = 0, j = 0; i < items.size(); j += 1)",
            "for (int i = 0, j = 0; i < items.size(); j = i + 1)", "for (int i = 0; i < items.size(); i = i * 1)",
            "for (int i = 0; i < items.size(); i = 2 + i)", "for (int i = 0, j = 0; i < items.size(); i = j + 1)",
            "for (int i = 0; i < items.size(); i = next(i))", "for (int i = 0; i < items.size(); next(i))",
            "for (int i = 0; i <= items.size() - 2; i++)", "for (int i = 0; i <= items.size() + 1; i++)",
            "for (int i = 0; i <= items.size(); i++)", "for (int i = 0; i < limit; i++)"
        }
    )
    void acceptsALoopThatDoesNotCountUpToTheSize(String loop, @TempDir Path directory) {
        String source = """
            package example;

            import java.util.List;

            class Cleanup {
                void clean(List<String> items, int limit) {
                    %s {
                        items.remove(i);
                    }
                }

                int next(int index) {
                    return index + 1;
                }
            }
            """.formatted(loop);
        assertEquals(List.of(), ErrorProneRule.findings(directory, CHECK, source));
    }

    @Test
    void acceptsARemovalInAnInitializerOfALocalClass(@TempDir Path directory) {
        String source = """
            package example;

            import java.util.List;

            class Cleanup {
                void clean(List<String> items) {
                    for (int i = 0; i < items.size(); i++) {
                        new Object() {
                            {
                                items.remove(0);
                            }
                        }.hashCode();
                    }
                }
            }
            """;
        assertEquals(List.of(), ErrorProneRule.findings(directory, CHECK, source));
    }

    @Test
    void acceptsARemovalThatEndsTheLoop(@TempDir Path directory) {
        String source = """
            package example;

            import java.util.List;

            class Cleanup {
                String clean(List<String> items, List<String> others) {
                    for (int i = 0; i < items.size(); i++) {
                        if (items.get(i).isBlank()) {
                            items.remove(i);
                            break;
                        }
                    }
                    for (int i = 0; i < items.size(); i++) {
                        if (items.get(i).isEmpty()) {
                            return items.remove(i);
                        }
                    }
                    for (int i = 0; i < items.size(); i++) {
                        if (items.get(i).isEmpty()) {
                            items.remove(i);
                            throw new IllegalStateException();
                        }
                    }
                    for (int i = 0; ; i++) {
                        if (i > items.size()) {
                            return "";
                        }
                    }
                }
            }
            """;
        assertEquals(List.of(), ErrorProneRule.findings(directory, CHECK, source));
    }

    @Test
    void acceptsALoopThatAdjustsItsIndexOrItsBound(@TempDir Path directory) {
        String source = """
            package example;

            import java.util.List;

            class Cleanup {
                void clean(List<String> items, List<String> others) {
                    for (int i = 0; i < items.size(); i++) {
                        if (items.get(i).isBlank()) {
                            items.remove(i);
                            i--;
                        }
                    }
                    for (int i = 0; i < items.size(); i++) {
                        if (items.get(i).isBlank()) {
                            items.remove(i--);
                        }
                    }
                    for (int i = 0, n = items.size(); i < n; i++) {
                        if (items.get(i).isBlank()) {
                            items.remove(i);
                            n -= 1;
                            i = i - 1;
                        }
                    }
                }
            }
            """;
        assertEquals(List.of(), ErrorProneRule.findings(directory, CHECK, source));
    }

    @Test
    void acceptsALoopThatDoesNotStepUpOverTheList(@TempDir Path directory) {
        String source = """
            package example;

            import java.util.List;

            class Cleanup {
                void clean(List<String> items, List<String> others) {
                    for (int i = items.size() - 1; i >= 0; i--) {
                        items.remove(i);
                    }
                    for (int i = 0; i < items.size(); i++) {
                        items.remove(items.get(i));
                        others.remove(i);
                    }
                    for (int i = 0; i < others.size(); i++) {
                        items.remove(i);
                    }
                    for (int i = 0; i < items.size(); i += 2) {
                        items.remove(i);
                    }
                    for (int i = 0; i < items.size(); i = i + 2) {
                        items.remove(i);
                    }
                    for (int i = 0; i < items.size(); i++, i++) {
                        items.remove(i);
                    }
                    for (int i = 0; i < items.size();) {
                        items.remove(i);
                    }
                    for (int i = 0; i != items.size(); i++) {
                        items.remove(0);
                    }
                    for (int i = 0; items.isEmpty(); i++) {
                        items.remove(0);
                    }
                }
            }
            """;
        assertEquals(List.of(), ErrorProneRule.findings(directory, CHECK, source));
    }

    @Test
    void acceptsARemovalOutsideTheBodyOrInsideALambda(@TempDir Path directory) {
        String source = """
            package example;

            import java.util.List;

            class Cleanup {
                void clean(List<String> items, List<Runnable> tasks) {
                    for (int i = 0; i < items.size(); items.remove(i)) {
                        int index = i;
                        tasks.add(() -> items.remove(index));
                        tasks.add(() -> {
                            for (int j = 0; j < 1; j++) {
                                items.remove(j);
                            }
                        });
                    }
                    for (int i = 0, n = items.size(); i < n; i++) {
                        new Object() {
                            void drop() {
                                items.remove(0);
                            }
                        }.drop();
                    }
                    for (int i = 0, n = 3; i < n; i++) {
                        items.remove(0);
                    }
                    int declared;
                    for (declared = 0; declared < items.size(); declared++) {
                        items.remove(declared); /* reported */
                    }
                }
            }
            """;
        assertEquals(ErrorProneRule.marked(source), ErrorProneRule.findings(directory, CHECK, source));
    }
}

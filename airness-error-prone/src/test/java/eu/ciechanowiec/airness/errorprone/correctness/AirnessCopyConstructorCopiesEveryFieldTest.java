package eu.ciechanowiec.airness.errorprone.correctness;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.errorprone.ErrorProneRule;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AirnessCopyConstructorCopiesEveryFieldTest {

    private static final String CHECK = AirnessCopyConstructorCopiesEveryField.class.getSimpleName();

    @Test
    void reportsACopyThatLeavesAFieldOutInEachSpelling(@TempDir Path directory) {
        String source = """
            package example;

            import java.util.ArrayList;
            import java.util.List;

            class Draft {
                private String title;
                private int revision;
                private List<String> tags = new ArrayList<>();

                Draft(String title) {
                    this.title = title;
                }

                Draft(Draft source) { /* reported */
                    this.title = source.title;
                }

                Draft(Draft source, int revision) {
                    this.title = source.title;
                }

                static final class Box<T> {
                    private T value;
                    private int count;

                    Box(Box<T> source) { /* reported */
                        value = source.value;
                    }
                }
            }
            """;
        assertEquals(ErrorProneRule.marked(source), ErrorProneRule.findings(directory, CHECK, source));
    }

    @Test
    void reportsACopyThatTouchesOnlyWhatItDoesNotOwn(@TempDir Path directory) {
        String source = """
            package example;

            class Counter {
                private int count;
                private int total;

                Counter(Counter source) { /* reported */
                    this.count += source.count;
                }

                static final class Labelled {
                    private String label;
                    private int size;

                    Labelled(Labelled source) { /* reported */
                        int length = source.label.length();
                        length += 1;
                        (this.label) = normalized(source.label);
                        Integer.valueOf(length).hashCode();
                        new StringBuilder().append(source.label);
                    }

                    private static String normalized(String label) {
                        return label.strip();
                    }
                }
            }
            """;
        assertEquals(ErrorProneRule.marked(source), ErrorProneRule.findings(directory, CHECK, source));
    }

    @Test
    void passesACompleteCopy(@TempDir Path directory) {
        String source = """
            package example;

            import java.util.ArrayList;
            import java.util.List;

            class Draft {
                private static int drafts;
                private final String kind = "draft";
                private transient int views;
                private String title;
                private int revision;
                private final List<String> tags = new ArrayList<>();

                Draft(String title, int revision) {
                    this.title = title;
                    this.revision = revision;
                }

                Draft(Draft source) {
                    this.title = source.title;
                    revision = source.revision;
                    this.tags.addAll(source.tags);
                }
            }
            """;
        assertEquals(List.of(), ErrorProneRule.findings(directory, CHECK, source));
    }

    @Test
    void passesACopyMadeThroughAnotherConstructorOrMethod(@TempDir Path directory) {
        String source = """
            package example;

            class Delegating {
                private final String title;
                private int revision;

                Delegating(String title, int revision) {
                    this.title = title;
                    this.revision = revision;
                }

                Delegating(Delegating source) {
                    this(source.title, source.revision);
                }

                static final class Assigning {
                    private String title;

                    Assigning(Assigning source) {
                        this.copy(source);
                    }

                    private void copy(Assigning source) {
                        this.title = source.title;
                    }
                }

                static final class Inherited {
                    private String title;

                    Inherited(Inherited source) {
                        super.hashCode();
                    }
                }
            }
            """;
        assertEquals(List.of(), ErrorProneRule.findings(directory, CHECK, source));
    }

    @Test
    void passesAConstructorThatLinksRatherThanCopies(@TempDir Path directory) {
        String source = """
            package example;

            class Node {
                private final Node parent;
                private String name = "";

                Node(Node parent) {
                    this.parent = parent;
                }

                Node(Node parent, String name) {
                    this.parent = parent;
                    this.name = name;
                }

                record Pair(String left, String right) {
                    Pair(Pair source) {
                        this(source.left, source.right);
                    }
                }

                static final class Bare {
                    private String title;

                    Bare(Bare source) {
                        copy(source);
                    }

                    private void copy(Bare source) {
                        this.title = source.title;
                    }
                }
            }
            """;
        assertEquals(List.of(), ErrorProneRule.findings(directory, CHECK, source));
    }
}

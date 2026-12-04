package eu.ciechanowiec.airness.governance.java;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.GitFixture;
import eu.ciechanowiec.airness.governance.Verdicts;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The Javadoc-link check reports a neighbouring type named in prose and accepts the same name once it is
 * linked, so what decides the verdict is resolvability rather than the spelling of the name.
 */
class JavadocLinkCheckTest {

    private static final List<Path> MAIN = List.of(Path.of("src/main/java"));
    private static final String NEIGHBOUR = "src/main/java/sample/Neighbour.java";
    private static final String SUBJECT = "src/main/java/sample/Subject.java";

    private static final String NEIGHBOUR_SOURCE = """
        package sample;

        class Neighbour {
        }
        """;

    private static final String NAMED_IN_PROSE = """
        package sample;

        /**
         * Hands its work to Neighbour.
         */
        class Subject {
        }
        """;

    private static final String LINKED = """
        package sample;

        /**
         * Hands its work to {@link Neighbour}.
         */
        class Subject {
        }
        """;

    private static final String OPENS_ON_ENDING = """
        package sample;

        /**
         * Ending one that already ended does nothing.
         */
        class Subject {
        }
        """;

    private static final String NESTED_ENDING = """
            private record Ending(Thread awaited) implements ForkJoinPool.ManagedBlocker {

                @Override
                public boolean block() throws InterruptedException {
                    this.awaited.join();
                    return true;
                }

                @Override
                public boolean isReleasable() {
                    return !this.awaited.isAlive();
                }
            }
        """;

    @Test
    void reportsANeighbouringTypeNamedInProse() {
        Path root = new GitFixture("javadoc-link-broken")
            .write(NEIGHBOUR, NEIGHBOUR_SOURCE)
            .write(SUBJECT, NAMED_IN_PROSE)
            .root();
        List<String> offences = Verdicts.offences(new JavadocLinkCheck(root, MAIN).findings(), "Javadoc names");
        assertEquals(1, offences.size(), "one file names one resolvable type unlinked");
        assertTrue(offences.getFirst().contains("Neighbour"), "and the offence names it: " + offences);
    }

    @Test
    void acceptsTheSameNameOnceItIsLinked() {
        Path root = new GitFixture("javadoc-link-clean")
            .write(NEIGHBOUR, NEIGHBOUR_SOURCE)
            .write(SUBJECT, LINKED)
            .root();
        assertTrue(
            Verdicts.clean(new JavadocLinkCheck(root, MAIN).findings()), "a linked name is what the rule asks for"
        );
    }

    @Test
    void readsAJavaLangNameOpeningASentenceAsAWordAndOneInsideItAsAType() {
        Path root = new GitFixture("javadoc-link-java-lang")
            .write(
                SUBJECT, """
                    package sample;

                    /**
                     * Long names are cut short. Error codes are kept, and the result is a String.
                     */
                    class Subject {
                    }
                    """
            ).root();
        assertEquals(
            List.of(Path.of(SUBJECT) + ": String"),
            Verdicts.offences(new JavadocLinkCheck(root, MAIN).findings(), "Javadoc names"),
            "the words opening a sentence are words, and the type inside one is a type"
        );
    }

    @Test
    void reportsAnEmptyScopeRatherThanACleanTree() {
        Path root = new GitFixture("javadoc-link-empty")
            .write(NEIGHBOUR, NEIGHBOUR_SOURCE)
            .write(SUBJECT, NAMED_IN_PROSE)
            .root();
        JavadocLinkCheck check = new JavadocLinkCheck(root, List.of(Path.of("src/main/kotlin")));
        assertEquals(0, check.scanned(), "a root that names nothing read nothing");
        assertTrue(
            Verdicts.clean(check.findings()), "so the caller refuses a zero scope rather than trusting the verdict"
        );
    }

    @Test
    void acceptsASiblingsNestedTypeNamedInProse() {
        Path root = new GitFixture("javadoc-link-sibling-nested")
            .write(
                "src/main/java/sample/Gathered.java", """
                    package sample;

                    import java.util.concurrent.ForkJoinPool;

                    class Gathered {
                    """ + NESTED_ENDING + "}\n"
            ).write(SUBJECT, OPENS_ON_ENDING)
            .root();
        assertTrue(
            Verdicts.clean(new JavadocLinkCheck(root, MAIN).findings()),
            "a type nested in a neighbouring file does not resolve by its simple name, so it is a word here"
        );
    }

    @Test
    void reportsTheSameFilesNestedTypeNamedInProse() {
        Path root = new GitFixture("javadoc-link-own-nested")
            .write(
                SUBJECT, """
                    package sample;

                    import java.util.concurrent.ForkJoinPool;

                    /**
                     * Ending one that already ended does nothing.
                     */
                    class Subject {
                    """ + NESTED_ENDING + "}\n"
            ).root();
        assertEquals(
            List.of(Path.of(SUBJECT) + ": Ending"),
            Verdicts.offences(new JavadocLinkCheck(root, MAIN).findings(), "Javadoc names"),
            "a type the file nests itself resolves inside it, even where it opens a sentence"
        );
    }

    @Test
    void reportsASiblingsTopLevelTypeNamedInProse() {
        Path root = new GitFixture("javadoc-link-sibling-top-level")
            .write("src/main/java/sample/Ending.java", "package sample;\n\nclass Ending {\n}\n")
            .write(SUBJECT, OPENS_ON_ENDING)
            .root();
        assertEquals(
            List.of(Path.of(SUBJECT) + ": Ending"),
            Verdicts.offences(new JavadocLinkCheck(root, MAIN).findings(), "Javadoc names"),
            "a neighbouring top-level type resolves by its simple name, even where it opens a sentence"
        );
    }
}

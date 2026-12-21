package eu.ciechanowiec.airness.errorprone.exceptions;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.errorprone.ErrorProneRule;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AirnessCheckedExceptionIsPreciseTest {

    private static final String CHECK = AirnessCheckedExceptionIsPrecise.class.getSimpleName();

    private static final String THROWERS = """
        package example;

        import java.io.FileNotFoundException;
        import java.nio.file.NoSuchFileException;

        final class Throwers {
            static void missing() throws NoSuchFileException {
                throw new NoSuchFileException("missing");
            }

            static void absent() throws FileNotFoundException {
                throw new FileNotFoundException("absent");
            }
        }
        """;

    @Test
    void reportsACatchOfASupertypeOfWhatTheBlockThrows(@TempDir Path directory) {
        String source = """
            package example;

            import java.io.FileNotFoundException;
            import java.io.FileReader;
            import java.io.IOException;
            import java.io.Reader;

            final class Reading {
                Reader byConstructor(String name) {
                    try {
                        return new FileReader(name);
                    } catch (IOException exception) { /* reported */
                        throw new IllegalStateException(exception);
                    }
                }

                void byMethod() {
                    try {
                        Throwers.missing();
                    } catch (IOException exception) { /* reported */
                        throw new IllegalStateException(exception);
                    }
                }

                void byThrow() {
                    try {
                        throw new FileNotFoundException("absent");
                    } catch (IOException exception) { /* reported */
                        throw new IllegalStateException(exception);
                    }
                }

                void inAUnion() {
                    try {
                        Throwers.missing();
                    } catch (IllegalStateException | IOException exception) { /* reported */
                        throw new IllegalStateException(exception);
                    }
                }
            }
            """;
        assertEquals(
            ErrorProneRule.marked(source), ErrorProneRule.findingsInFirst(directory, CHECK, "main", source, THROWERS)
        );
    }

    @Test
    void reportsACatchOfWhatReachesItPastNestedHandlers(@TempDir Path directory) {
        String source = """
            package example;

            import java.io.FileNotFoundException;
            import java.io.IOException;
            import java.nio.file.NoSuchFileException;

            final class Reading {
                void pastAnEarlierCatch() {
                    try {
                        Throwers.missing();
                        Throwers.absent();
                    } catch (FileNotFoundException exception) {
                        throw new IllegalStateException(exception);
                    } catch (IOException exception) { /* reported */
                        throw new IllegalStateException(exception);
                    }
                }

                void throughANestedTry() {
                    try {
                        try {
                            Throwers.absent();
                        } catch (FileNotFoundException exception) {
                            throw new NoSuchFileException(exception.getMessage());
                        }
                    } catch (IOException exception) { /* reported */
                        throw new IllegalStateException(exception);
                    }
                }
            }
            """;
        assertEquals(
            ErrorProneRule.marked(source), ErrorProneRule.findingsInFirst(directory, CHECK, "main", source, THROWERS)
        );
    }

    @Test
    void reportsACatchBesideALambdaWhoseExceptionsStayInside(@TempDir Path directory) {
        String source = """
            package example;

            import java.io.IOException;
            import java.util.concurrent.Callable;

            final class Reading {
                void besideALambda() {
                    try {
                        Callable<Object> deferred = () -> {
                            throw new IOException("later");
                        };
                        Throwers.missing();
                        deferred.hashCode();
                    } catch (IOException exception) { /* reported */
                        throw new IllegalStateException(exception);
                    }
                }
            }
            """;
        assertEquals(
            ErrorProneRule.marked(source), ErrorProneRule.findingsInFirst(directory, CHECK, "main", source, THROWERS)
        );
    }

    @Test
    void acceptsACatchThatNamesWhatTheBlockThrows(@TempDir Path directory) {
        String source = """
            package example;

            import java.io.FileNotFoundException;
            import java.io.FileReader;
            import java.io.IOException;
            import java.io.Reader;

            final class Reading {
                int closing(String name) {
                    try (Reader reader = new FileReader(name)) {
                        return reader.read();
                    } catch (IOException exception) {
                        throw new IllegalStateException(exception);
                    }
                }

                void exact(String name) {
                    try {
                        new FileReader(name).close();
                    } catch (IOException exception) {
                        throw new IllegalArgumentException(exception);
                    }
                }

                void narrower(String name) {
                    try {
                        new FileReader(name).close();
                    } catch (FileNotFoundException exception) {
                        throw new IllegalStateException(exception);
                    } catch (IOException exception) {
                        throw new IllegalArgumentException(exception);
                    }
                }
            }
            """;
        assertEquals(List.of(), ErrorProneRule.findings(directory, CHECK, source));
    }

    @Test
    void acceptsACatchOfTheBroadestTypesAndOfUncheckedOnes(@TempDir Path directory) {
        String source = """
            package example;

            import java.io.FileReader;
            import java.io.IOException;

            final class Reading {
                void broadestOnes(String name) {
                    try {
                        new FileReader(name).close();
                    } catch (Exception exception) {
                        throw new IllegalStateException(exception);
                    }
                    try {
                        new FileReader(name).close();
                    } catch (Throwable throwable) {
                        throw new IllegalStateException(throwable);
                    }
                }

                void unchecked() {
                    try {
                        this.hashCode();
                    } catch (IllegalStateException exception) {
                        throw new IllegalArgumentException(exception);
                    }
                }

                void throughAGenericCall(Action<IOException> action) {
                    try {
                        action.run();
                    } catch (IOException exception) {
                        throw new IllegalStateException(exception);
                    }
                }

                interface Action<E extends Exception> {
                    void run() throws E;
                }
            }
            """;
        assertEquals(List.of(), ErrorProneRule.findings(directory, CHECK, source));
    }

    @Test
    void reportsAThrowsClauseBroaderThanTheBody(@TempDir Path directory) {
        String source = """
            package example;

            import java.io.FileReader;
            import java.io.IOException;
            import java.io.Reader;

            final class Reading {
                Reader declared(String name) throws Exception { /* reported */
                    return new FileReader(name);
                }

                private Reader privately(String name) throws IOException { /* reported */
                    return new FileReader(name);
                }

                static Reader statically(String name) throws IOException { /* reported */
                    return new FileReader(name);
                }

                Reader rethrown(String name) throws IOException { /* reported */
                    try {
                        return new FileReader(name);
                    } catch (Exception exception) {
                        throw exception;
                    }
                }
            }
            """;
        assertEquals(ErrorProneRule.marked(source), ErrorProneRule.findings(directory, CHECK, source));
    }

    @Test
    void acceptsAThrowsClauseTheBodyNeeds(@TempDir Path directory) {
        String source = """
            package example;

            import java.io.FileNotFoundException;
            import java.io.FileReader;
            import java.io.IOException;
            import java.io.Reader;

            final class Reading {
                int exact(String name) throws IOException {
                    try (Reader reader = new FileReader(name)) {
                        return reader.read();
                    }
                }

                Reader narrower(String name) throws FileNotFoundException {
                    return new FileReader(name);
                }

                Reader related(String name) throws FileNotFoundException, IOException {
                    return new FileReader(name);
                }

                void nothingChecked() throws IOException {
                    this.hashCode();
                }

                <E extends Exception> void generic(Action<E> action) throws E {
                    action.run();
                }

                <E extends IOException> void bounded(Action<E> action) throws IOException {
                    action.run();
                }

                interface Action<E extends Exception> {
                    void run() throws E;
                }
            }
            """;
        assertEquals(List.of(), ErrorProneRule.findings(directory, CHECK, source));
    }

    @Test
    void leavesAThrowsClauseAnOverrideMayNeedAlone(@TempDir Path directory) {
        String source = """
            package example;

            import java.io.FileReader;
            import java.io.IOException;
            import java.io.Reader;
            import java.util.concurrent.Callable;

            class Reading {
                Reading() throws Exception {
                    new FileReader("x").close();
                }

                public Reader overridable(String name) throws IOException {
                    return new FileReader(name);
                }

                static final class Task implements Callable<Reader> {
                    @Override
                    public Reader call() throws Exception {
                        return new FileReader("x");
                    }
                }
            }
            """;
        assertEquals(List.of(), ErrorProneRule.findings(directory, CHECK, source));
    }

    @Test
    void leavesTheThrowsClauseOfATestAlone(@TempDir Path directory) {
        String source = """
            package example;

            import java.io.FileReader;
            import org.junit.jupiter.api.Test;

            final class ReadingTest {
                @Test
                void reads() throws Exception {
                    new FileReader("x").hashCode();
                }
            }
            """;
        assertEquals(List.of(), ErrorProneRule.findingsIn(directory, CHECK, "test", source));
    }
}

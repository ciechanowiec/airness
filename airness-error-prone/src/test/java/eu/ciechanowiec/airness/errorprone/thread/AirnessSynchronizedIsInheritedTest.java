package eu.ciechanowiec.airness.errorprone.thread;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.errorprone.ErrorProneRule;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AirnessSynchronizedIsInheritedTest {

    private static final String CHECK = AirnessSynchronizedIsInherited.class.getSimpleName();

    @Test
    void reportsAnOverrideThatAddsTheLock(@TempDir Path directory) {
        String source = """
            package example;

            import java.io.OutputStream;

            class Sink extends OutputStream implements Runnable {
                @Override public synchronized void write(int octet) { } /* reported */
                @Override public synchronized void run() { } /* reported */
                public synchronized String toString() { return ""; } /* reported */
            }
            """;
        assertEquals(ErrorProneRule.marked(source), ErrorProneRule.findings(directory, CHECK, source));
    }

    @Test
    void acceptsAnInheritedLockAndLeavesAMethodThatOverridesNothingToTheSyntaxRules(@TempDir Path directory) {
        String source = """
            package example;

            class Quiet extends RuntimeException {
                @Override public synchronized Throwable fillInStackTrace() { return this; }
                @Override public String getMessage() { return ""; }
                synchronized void drain() { }

                Quiet nested() {
                    return new Quiet() {
                        @Override public synchronized Throwable fillInStackTrace() { return this; }
                    };
                }
            }
            """;
        assertEquals(List.of(), ErrorProneRule.findings(directory, CHECK, source));
    }
}

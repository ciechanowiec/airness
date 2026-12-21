package eu.ciechanowiec.airness.errorprone.thread;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.errorprone.ErrorProneRule;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AirnessThreadLocalIsRemovedTest {

    private static final String CHECK = AirnessThreadLocalIsRemoved.class.getSimpleName();

    @Test
    void reportsANullSetInEachSpelling(@TempDir Path directory) {
        String source = """
            package example;

            class Context {
                private static final ThreadLocal<String> USER = new ThreadLocal<>();
                private final InheritableThreadLocal<Integer> depth = new InheritableThreadLocal<>();

                void clear() {
                    USER.set(null); /* reported */
                    Context.USER.set((null)); /* reported */
                    USER.set((String) null); /* reported */
                    this.depth.set(((Integer) (null))); /* reported */
                    ThreadLocal.withInitial(() -> "anonymous").set(null); /* reported */
                }
            }
            """;
        assertEquals(ErrorProneRule.marked(source), ErrorProneRule.findings(directory, CHECK, source));
    }

    @Test
    void acceptsRemovalAndAValueThatIsNotTheNullLiteral(@TempDir Path directory) {
        String source = """
            package example;

            import java.util.concurrent.atomic.AtomicReference;

            class Context {
                private static final ThreadLocal<String> USER = new ThreadLocal<>();

                void reset(String user, AtomicReference<String> held) {
                    USER.remove();
                    USER.set(user);
                    USER.set("");
                    held.set(null);
                    String nothing = null;
                    USER.set(nothing);
                }
            }
            """;
        assertEquals(List.of(), ErrorProneRule.findings(directory, CHECK, source));
    }

    @Test
    void reportsTestSourcesAlike(@TempDir Path directory) {
        String source = """
            package example;

            class ContextTest {
                private static final ThreadLocal<String> USER = new ThreadLocal<>();

                void tearDown() {
                    USER.set(null);
                }
            }
            """;
        assertEquals(List.of(7L), ErrorProneRule.findingsIn(directory, CHECK, "test", source));
    }
}

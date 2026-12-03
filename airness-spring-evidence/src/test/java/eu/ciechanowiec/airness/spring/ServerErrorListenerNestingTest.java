package eu.ciechanowiec.airness.spring;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Optional;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.test.context.TestContext;
import org.springframework.test.context.TestContextManager;

/**
 * A {@code @Nested} test class, which JUnit runs between the enclosing class's own class callbacks, so the listener
 * sees the nested class start and end while the enclosing class runs.
 */
class ServerErrorListenerNestingTest {

    private static final Logger LOG = LoggerFactory.getLogger(ServerErrorListenerNestingTest.class);

    @SneakyThrows
    private static TestContext context(String method) {
        TestContext context = new TestContextManager(Provocations.class).getTestContext();
        context.updateState(null, Provocations.class.getDeclaredMethod(method), null);
        return context;
    }

    // The listener's calls as JUnit makes them around a nested class whose one test declares the error it logs.
    private static void runAnEnclosingAndANestedClass(ServerErrorListener listener) {
        listener.beforeTestClass(context("undeclared"));
        listener.beforeTestClass(context("declaredNested"));
        TestContext nested = context("declaredNested");
        listener.beforeTestMethod(nested);
        LOG.error("{}", "nested failure");
        assertDoesNotThrow(() -> listener.afterTestMethod(nested), "the nested test declared the error");
        assertDoesNotThrow(() -> listener.afterTestClass(context("declaredNested")));
        assertDoesNotThrow(
            () -> listener.afterTestClass(context("undeclared")), "the enclosing class never saw the nested error"
        );
    }

    @Test
    void passesAnEnclosingClassOnTheErrorsItsNestedClassDeclared() {
        Optional<ServerErrorRecord> before = ServerErrorRecord.current();
        runAnEnclosingAndANestedClass(new ServerErrorListener());
        assertEquals(before, ServerErrorRecord.current(), "both records handed the slot back");
    }
}

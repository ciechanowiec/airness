package eu.ciechanowiec.airness.it.analysis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("analysis")
@ResourceLock("analysis")
class CheckstyleOrderLifecycleTest {

    @Test
    void checkstyleOrderFailsEnforcement() {
        assertEquals(1, Run.EXTENDED.status(), Run.EXTENDED::toString);
    }

    @Test
    void checkstyleOrderReportsItsIntendedSourceViolation() {
        assertTrue(
            Run.EXTENDED.matches("Empty lines before a closing brace are not allowed"),
            Run.EXTENDED::toString
        );
    }

    @Test
    void checkstyleOrderStopsBeforeQodanaStarts() {
        assertFalse(Run.EXTENDED.matches("airness:[^ ]+:qodana [(]airness-qodana[)]"), Run.EXTENDED::toString);
    }

    @Test
    void aCheckstyleFindingStopsTheBuildBeforeTheTestsRun() {
        assertFalse(Run.EXTENDED.matches("surefire:[^ ]+:test "), Run.EXTENDED::toString);
    }

    /**
     * The Extended build every test reads, run once, when the first test reaches it.
     */
    private static final class Run {

        private static final Consumer CONSUMER = Consumer.copy("lifecycle-checkstyle").edit(
            "src/test/java/org/sample/ExampleTest.java", test -> test.replaceFirst("\n}\n$", "\n\n}\n")
        );
        private static final Execution EXTENDED = CONSUMER.maven("checkstyle_order", "clean", "verify", "-Pextended");
    }
}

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
class CpdOrderLifecycleTest {

    private static final String EXAMPLE_TEST = """
        package org.sample;

        import static org.junit.jupiter.api.Assertions.assertEquals;
        import static org.junit.jupiter.api.Assertions.assertTrue;

        import java.util.List;
        import org.junit.jupiter.api.Test;

        class ExampleTest {

            @Test
            void buildsTheFirstSequence() {
                Example example = new Example();
                int first = example.value();
                List<Integer> actual = List.of(first, first + 1, first + 2, first + 3, first + 4);
                assertEquals(List.of(1, 2, 3, 4, 5), actual);
                assertEquals(5, actual.size());
                assertEquals(1, actual.getFirst());
                assertEquals(5, actual.getLast());
                assertTrue(actual.contains(3));
            }

            @Test
            void buildsTheSecondSequence() {
                Example example = new Example();
                int first = example.value();
                List<Integer> actual = List.of(first, first + 1, first + 2, first + 3, first + 4);
                assertEquals(List.of(1, 2, 3, 4, 5), actual);
                assertEquals(5, actual.size());
                assertEquals(1, actual.getFirst());
                assertEquals(5, actual.getLast());
                assertTrue(actual.contains(3));
            }
        }
        """;

    @Test
    void cpdOrderFailsEnforcement() {
        assertEquals(1, Run.EXTENDED.status(), Run.EXTENDED::toString);
    }

    @Test
    void cpdOrderReportsItsIntendedSourceViolation() {
        assertTrue(Run.EXTENDED.matches("has found [0-9]+ duplication"), Run.EXTENDED::toString);
    }

    @Test
    void cpdOrderStopsBeforeQodanaStarts() {
        assertFalse(Run.EXTENDED.matches("airness:[^ ]+:qodana [(]airness-qodana[)]"), Run.EXTENDED::toString);
    }

    /**
     * The Extended build every test reads, run once, when the first test reaches it.
     */
    private static final class Run {

        private static final Consumer CONSUMER = Consumer.copy("lifecycle-cpd")
            .write("src/test/java/org/sample/ExampleTest.java", EXAMPLE_TEST)
            .prepare("setup_lifecycle_cpd", "--quiet", "process-resources", "-Pformat");
        private static final Execution EXTENDED = CONSUMER.maven("cpd_order", "clean", "verify", "-Pextended");
    }
}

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
class PmdOrderLifecycleTest {

    private static final String EXAMPLE_TEST = """
        package org.sample;

        import static org.junit.jupiter.api.Assertions.assertEquals;

        import org.junit.jupiter.api.Test;

        class ExampleTest {

            @Test
            void readsTheProductionValue() {
                String value = Integer.toString(new Example().value());
                if ("1".equals(value)) {
                    assertEquals(1, value.length());
                }
            }
        }
        """;

    @Test
    void pmdOrderFailsEnforcement() {
        assertEquals(1, Run.EXTENDED.status(), Run.EXTENDED::toString);
    }

    @Test
    void pmdOrderReportsItsIntendedSourceViolation() {
        assertTrue(Run.EXTENDED.matches("Rule:AvoidLiteralsInIfCondition"), Run.EXTENDED::toString);
    }

    @Test
    void pmdOrderStopsBeforeQodanaStarts() {
        assertFalse(Run.EXTENDED.matches("airness:[^ ]+:qodana [(]airness-qodana[)]"), Run.EXTENDED::toString);
    }

    /**
     * The Extended build every test reads, run once, when the first test reaches it.
     */
    private static final class Run {

        private static final Consumer CONSUMER = Consumer.copy("lifecycle-pmd")
            .write("src/test/java/org/sample/ExampleTest.java", EXAMPLE_TEST)
            .prepare("setup_lifecycle_pmd", "--quiet", "process-resources", "-Pformat");
        private static final Execution EXTENDED = CONSUMER.maven("pmd_order", "clean", "verify", "-Pextended");
    }
}

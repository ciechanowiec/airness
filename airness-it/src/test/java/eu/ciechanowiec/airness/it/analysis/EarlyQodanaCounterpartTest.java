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
class EarlyQodanaCounterpartTest {

    private static final String IDENTITY = """
        package org.sample;

        final class Identity {

            int value(int foo) {
                return foo;
            }
        }
        """;

    @Test
    void earlyQodanaFailsEnforcement() {
        assertEquals(1, Run.EXTENDED.status(), Run.EXTENDED::toString);
    }

    @Test
    void earlyQodanaReportsItsIntendedSourceViolation() {
        assertTrue(Run.EXTENDED.matches("QuestionableName"), Run.EXTENDED::toString);
    }

    @Test
    void earlyQodanaStopsBeforeQodanaStarts() {
        assertFalse(Run.EXTENDED.matches("airness:[^ ]+:qodana [(]airness-qodana[)]"), Run.EXTENDED::toString);
    }

    @Test
    void aQodanaCounterpartFailsBeforeTheTestsRun() {
        assertFalse(Run.EXTENDED.matches("surefire:[^ ]+:test "), Run.EXTENDED::toString);
    }

    /**
     * The Extended build every test reads, run once, when the first test reaches it.
     */
    private static final class Run {

        private static final Consumer CONSUMER = Consumer.copy("early-qodana")
            .write("src/main/java/org/sample/Identity.java", IDENTITY);
        private static final Execution EXTENDED = CONSUMER.maven("early_qodana", "clean", "verify", "-Pextended");
    }
}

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
class EarlyPmdCounterpartTest {

    private static final String EXPLAINED = """
        package org.sample;

        import eu.ciechanowiec.airness.Justification;

        @Justification(" ")
        @SuppressWarnings("PMD.AvoidDuplicateLiterals")
        final class Explained {
        }
        """;

    @Test
    void earlyPmdFailsEnforcement() {
        assertEquals(1, Run.EXTENDED.status(), Run.EXTENDED::toString);
    }

    @Test
    void earlyPmdReportsItsIntendedSourceViolation() {
        assertTrue(Run.EXTENDED.matches("PMD.JustificationNeedsText"), Run.EXTENDED::toString);
    }

    @Test
    void earlyPmdStopsBeforeQodanaStarts() {
        assertFalse(Run.EXTENDED.matches("airness:[^ ]+:qodana [(]airness-qodana[)]"), Run.EXTENDED::toString);
    }

    @Test
    void aPmdCounterpartFailsBeforeTheTestsRun() {
        assertFalse(Run.EXTENDED.matches("surefire:[^ ]+:test "), Run.EXTENDED::toString);
    }

    @Test
    void theOriginalPmdCheckRemainsEnforcing() {
        assertEquals(1, Run.ORIGINAL.status(), Run.ORIGINAL::toString);
    }

    @Test
    void theOriginalPmdRuleStillReportsTheViolation() {
        assertTrue(Run.ORIGINAL.matches("Rule:JustificationNeedsText"), Run.ORIGINAL::toString);
    }

    /**
     * The builds every test reads, the Extended build and then the original PMD check alone, run once, when the
     * first test reaches them.
     */
    private static final class Run {

        private static final Consumer CONSUMER = Consumer.copy("early-pmd")
            .write("src/main/java/org/sample/Explained.java", EXPLAINED);
        private static final Execution EXTENDED = CONSUMER.maven("early_pmd", "clean", "verify", "-Pextended");
        private static final Execution ORIGINAL = CONSUMER.maven("early_original_pmd", "pmd:check");
    }
}

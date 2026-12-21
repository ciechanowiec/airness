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
class NullnessAnnotationLocationTest {

    private static final String NULLNESS_SOURCE = "src/main/java/org/sample/Nullness.java";

    private static final String NULLNESS = """
        package org.sample;

        import org.jspecify.annotations.Nullable;

        public final class Nullness {

            private Nullness() {
            }

            public static @Nullable int value() {
                return 1;
            }

            public static String @Nullable [] values() {
                return new String[] {"value"};
            }
        }
        """;

    @Test
    void anAnnotationOnAPrimitiveFailsCompilation() {
        assertEquals(1, Run.INVALID.status(), Run.INVALID::toString);
    }

    @Test
    void theNewCheckerNamesTheMeaninglessAnnotation() {
        assertTrue(
            Run.INVALID.matches("JSpecifyUnrecognizedAnnotationLocation.*|nullness annotation on a primitive type"),
            Run.INVALID::toString
        );
    }

    @Test
    void theCompilerLocatesTheInvalidReturnAnnotation() {
        assertTrue(Run.INVALID.matches("Nullness[.]java:.*10"), Run.INVALID::toString);
    }

    @Test
    void reportOnlyCompilationPreservesItsEstablishedBehavior() {
        assertEquals(0, Run.REPORT_ONLY.status(), Run.REPORT_ONLY::toString);
    }

    @Test
    void reportOnlyStillReportsTheNewChecker() {
        assertTrue(Run.REPORT_ONLY.matches("JSpecifyUnrecognizedAnnotationLocation"), Run.REPORT_ONLY::toString);
    }

    @Test
    void aValidArrayAnnotationAndRepairedPrimitiveCompile() {
        assertEquals(0, Run.REPAIRED.status(), Run.REPAIRED::toString);
    }

    @Test
    void theRepairedSourceCarriesNoAnnotationLocationFinding() {
        assertFalse(Run.REPAIRED.matches("\\[JSpecifyUnrecognizedAnnotationLocation\\]"), Run.REPAIRED::toString);
    }

    /**
     * The builds every test reads, enforcing, report-only and then enforcing again once the primitive is repaired,
     * run once, when the first test reaches them.
     */
    private static final class Run {

        private static final Consumer CONSUMER = Consumer.copy("jspecify-locations").write(NULLNESS_SOURCE, NULLNESS);
        private static final Execution INVALID = CONSUMER.maven("jspecify_invalid", "clean", "compiler:compile");
        private static final Execution REPORT_ONLY = CONSUMER.maven(
            "jspecify_report", "clean", "compiler:compile", "-Dairness.enforce=false"
        );
        private static final Execution REPAIRED = CONSUMER.edit(
            NULLNESS_SOURCE, source -> source.replaceFirst("@Nullable int", "int")
        ).maven("jspecify_repaired", "clean", "compiler:compile");
    }
}

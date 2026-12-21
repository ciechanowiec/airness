package eu.ciechanowiec.airness.it.spring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("spring")
@ResourceLock("spring")
class StreamingTimeoutsTest {

    @Test
    void streamingRequiresAProductionTimeoutPolicy() {
        assertEquals(1, Run.MISSING.status(), Run.MISSING::toString);
    }

    @Test
    void missingStreamingPolicyIdentifiesTheEndpoint() {
        assertTrue(Run.MISSING.matches("Streams#direct"), Run.MISSING::toString);
    }

    @Test
    void anInheritedContainerTimeoutIsDiagnosed() {
        assertTrue(
            Run.MISSING.matches("Streaming endpoints inheriting the servlet container timeout"), Run.MISSING::toString
        );
    }

    @Test
    void theMissingProductionPolicyHasItsOwnOffenceTitle() {
        assertTrue(
            Run.MISSING.matches("Streaming endpoints without a production timeout policy"), Run.MISSING::toString
        );
    }

    @Test
    void missingStreamingPolicyStopsBeforeQodana() {
        assertFalse(Run.MISSING.matches("qodana:.*:scan"), Run.MISSING::toString);
    }

    @Test
    void aProductionPlaceholderSuppliesAnExplicitFiniteTimeout() {
        assertEquals(0, Run.PROPERTY.status(), Run.PROPERTY::toString);
    }

    @Test
    void realHttpExercisesBothStreamingReturnTypes() {
        assertTrue(
            Run.PROPERTY.matches("Tests run: 3, Failures: 0, Errors: 0, Skipped: 0.*StreamsTest"),
            Run.PROPERTY::toString
        );
    }

    @Test
    void aNewMavenRunCannotReuseOldStreamingEvidence() {
        assertEquals(1, Run.STALE.status(), Run.STALE::toString);
    }

    @Test
    void staleEvidenceRequiresACurrentAssessment() {
        assertTrue(Run.STALE.matches("Streaming timeouts without a current runtime assessment"), Run.STALE::toString);
    }

    @Test
    void aLoadedProductionProfileMayExplicitlyDisableTheDeadline() {
        assertEquals(0, Run.PROFILE.status(), Run.PROFILE::toString);
    }

    @Test
    void anActiveProductionCallbackMayExplicitlyDisableTheDeadline() {
        assertEquals(0, Run.JAVA.status(), Run.JAVA::toString);
    }

    /**
     * The streaming timeout builds of the streaming consumer every test reads, run once, in order, when the first
     * test reaches them.
     */
    private static final class Run {

        private static final Execution MISSING = StreamingFixtures.execution("streaming_missing");
        private static final Execution PROPERTY = StreamingFixtures.execution("streaming_property");
        private static final Execution STALE = StreamingFixtures.execution("streaming_stale");
        private static final Execution PROFILE = StreamingFixtures.execution("streaming_profile");
        private static final Execution JAVA = StreamingFixtures.execution("streaming_java");
    }
}

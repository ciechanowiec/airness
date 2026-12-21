package eu.ciechanowiec.airness.it.spring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("spring")
@ResourceLock("spring")
class StreamingExtendedTest {

    private static final String CHECKSTYLE = "--- checkstyle:[^ ]+:check ";
    private static final String PMD = "--- pmd:[^ ]+:check ";
    private static final String CPD = "--- pmd:[^ ]+:cpd-check ";

    @Test
    void streamingPassesTheCompleteExtendedConsumerLifecycle() {
        assertEquals(0, Run.EXTENDED.status(), Run.EXTENDED::toString);
    }

    @Test
    void streamingExtendedInspectsTheFinalPackagedArtifact() {
        assertTrue(Run.EXTENDED.matches("airness:.*:artifact-content"), Run.EXTENDED::toString);
    }

    @Test
    void checkstylePrecedesPmdInStreamingExtended() {
        assertTrue(Run.EXTENDED.before(CHECKSTYLE, PMD), Run.EXTENDED::toString);
    }

    @Test
    void pmdPrecedesCpdInStreamingExtended() {
        assertTrue(Run.EXTENDED.before(PMD, CPD), Run.EXTENDED::toString);
    }

    @Test
    void finalArchiveInspectionFollowsRepackaging() {
        assertTrue(
            Run.EXTENDED.before("--- spring-boot:[^ ]+:repackage", "--- airness:[^ ]+:artifact-content"),
            Run.EXTENDED::toString
        );
    }

    /**
     * The Extended build of the streaming consumer every test reads, run once, after every earlier build of that
     * consumer, when the first test reaches it.
     */
    private static final class Run {

        private static final Execution EXTENDED = StreamingFixtures.execution("streaming_extended");
    }
}

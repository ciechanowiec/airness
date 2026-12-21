package eu.ciechanowiec.airness.it.spring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("spring")
@ResourceLock("spring")
class StreamingExtendedTest {

    private static final String QODANA = "--- airness:[^ ]+:qodana [(]airness-qodana[)]";
    private static final String CHECKSTYLE = "--- checkstyle:[^ ]+:check ";
    private static final String PMD = "--- pmd:[^ ]+:check ";
    private static final String CPD = "--- pmd:[^ ]+:cpd-check ";
    private static final String SARIF = "target/qodana/qodana.sarif.json";

    @Test
    void streamingPassesTheCompleteExtendedConsumerLifecycle() {
        assertEquals(0, Run.EXTENDED.status(), Run.EXTENDED::toString);
    }

    @Test
    void streamingExtendedExecutesQodana() {
        assertTrue(Run.EXTENDED.matches("Analysis results: 0 problem detected"), Run.EXTENDED::toString);
    }

    @Test
    void streamingExtendedInspectsTheFinalPackagedArtifact() {
        assertTrue(Run.EXTENDED.matches("airness:.*:artifact-content"), Run.EXTENDED::toString);
    }

    @Test
    void shellcheckPrecedesQodanaInStreamingExtended() {
        assertTrue(Run.EXTENDED.before("--- airness:[^ ]+:shellcheck ", QODANA), Run.EXTENDED::toString);
    }

    @Test
    void checkovPrecedesQodanaInStreamingExtended() {
        assertTrue(Run.EXTENDED.before("--- airness:[^ ]+:checkov ", QODANA), Run.EXTENDED::toString);
    }

    @Test
    void opentofuPrecedesQodanaInStreamingExtended() {
        assertTrue(Run.EXTENDED.before("--- airness:[^ ]+:opentofu ", QODANA), Run.EXTENDED::toString);
    }

    @Test
    void dockerPrecedesQodanaInStreamingExtended() {
        assertTrue(Run.EXTENDED.before("--- airness:[^ ]+:docker ", QODANA), Run.EXTENDED::toString);
    }

    @Test
    void actionsPrecedesQodanaInStreamingExtended() {
        assertTrue(Run.EXTENDED.before("--- airness:[^ ]+:actions ", QODANA), Run.EXTENDED::toString);
    }

    @Test
    void checkstyleCheckPrecedesQodanaInStreamingExtended() {
        assertTrue(Run.EXTENDED.before(CHECKSTYLE, QODANA), Run.EXTENDED::toString);
    }

    @Test
    void pmdCheckPrecedesQodanaInStreamingExtended() {
        assertTrue(Run.EXTENDED.before(PMD, QODANA), Run.EXTENDED::toString);
    }

    @Test
    void pmdCpdCheckPrecedesQodanaInStreamingExtended() {
        assertTrue(Run.EXTENDED.before(CPD, QODANA), Run.EXTENDED::toString);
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

    @Test
    void thePackagePrivateBootEntryPointIsNotReadAsAUtilityClass() {
        assertTrue(
            Run.CONSUMER.read(SARIF).isPresent()
                && !Run.CONSUMER.fileMatches(SARIF, "\"ruleId\": \"UtilityClassWithoutPrivateConstructor\""),
            SARIF + " is missing or reads the package-private entry point as a utility class"
        );
    }

    /**
     * The Extended build of the streaming consumer every test reads, run once, after every earlier build of that
     * consumer, when the first test reaches it.
     */
    private static final class Run {

        private static final Execution EXTENDED = StreamingFixtures.execution("streaming_extended");
        private static final Consumer CONSUMER = StreamingFixtures.consumer();
    }
}

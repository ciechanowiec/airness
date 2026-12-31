package eu.ciechanowiec.airness.it.maven;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import java.util.Map;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("maven")
@ResourceLock("maven")
class StandaloneComplianceReportTest {

    @Test
    void thePublicCommandRegeneratesItsPrerequisiteEvidence() {
        assertEquals(0, Run.STANDALONE.status(), Run.STANDALONE::toString);
    }

    @Test
    void standaloneOutputHoldsTheReportAndItsSbom() {
        Run.PUBLISHED.assertPairOfItsCommit();
    }

    /**
     * The build every test reads and the report it wrote, run once, when the first test reaches them.
     */
    private static final class Run {

        private static final Consumer CONSUMER = Consumer.copy("compliance-standalone");
        // The harness gives a test the Git identity of its own configuration, and a CI machine has none.
        private static final Execution STANDALONE = CONSUMER.maven(
            "compliance_standalone", Map.of("GIT_CONFIG_GLOBAL", "/dev/null", "GIT_CONFIG_NOSYSTEM", "1"), "-Pextended",
            "-Dairness.enforce=false", "airness:compliance-report"
        );
        private static final ComplianceReport PUBLISHED = ComplianceReport.of(CONSUMER, "compliance-standalone-report");
    }
}

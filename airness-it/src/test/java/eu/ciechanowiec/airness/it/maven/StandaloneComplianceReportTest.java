package eu.ciechanowiec.airness.it.maven;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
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
    void standaloneOutputIdentifiesTheInvocationAsADraft() {
        assertEquals(0, Run.CHECK.status(), Run.CHECK::toString);
    }

    /**
     * The build every test reads and the check of the report it wrote, run once, when the first test reaches them.
     */
    private static final class Run {

        private static final Consumer CONSUMER = Consumer.copy("compliance-standalone");
        private static final Execution STANDALONE = CONSUMER.maven(
            "compliance_standalone", "-Pextended", "-Dairness.enforce=false", "airness:compliance-report"
        );
        private static final Execution CHECK = CONSUMER.check(
            "compliance_check_standalone", "compliance-report-check.py", CONSUMER.directory().toString(), "standalone"
        );
    }
}

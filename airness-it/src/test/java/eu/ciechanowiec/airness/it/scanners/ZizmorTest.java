package eu.ciechanowiec.airness.it.scanners;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Execution;
import java.util.stream.Stream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("scanners")
@ResourceLock("scanners")
class ZizmorTest {

    @Test
    void theWorkflowIsHeldToEveryEnforcedAudit() {
        assertAll(
            Stream.of(
                "8 [\\[]artipacked[]]", "5 [\\[]bot-conditions[]]", "2 [\\[]dangerous-triggers[]]",
                "4 [\\[]excessive-permissions[]]", "10 [\\[]secrets-inherit[]]"
            ).map(
                finding -> () -> assertTrue(
                    Run.BATCH.matches("[.]github/workflows/label[.]yml:" + finding), Run.BATCH::toString
                )
            )
        );
    }

    @Test
    void theAuditNamesTheBroadPermissionsOfAWorkflowWithASingleJob() {
        assertTrue(
            Run.BATCH.matches("[.]github/workflows/read[.]yml:3 [\\[]excessive-permissions[]]"), Run.BATCH::toString
        );
    }

    @Test
    void theCompositeActionIsAudited() {
        assertTrue(
            Run.BATCH.matches("[.]github/actions/checkout/action[.]yml:6 [\\[]artipacked[]]"), Run.BATCH::toString
        );
    }

    @Test
    void theAuditPassesTheWorkflowThatDeclaresItsPermissions() {
        assertFalse(
            Run.BATCH.matches("[.]github/workflows/ci[.]yml:[0-9]+ [\\[]excessive-permissions[]]"), Run.BATCH::toString
        );
    }

    /**
     * The report-only build of the consumer that carries every planted defect.
     */
    private static final class Run {

        private static final Execution BATCH = GenericRuleFixtures.batch();
    }
}

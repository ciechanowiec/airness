package eu.ciechanowiec.airness.it.payload;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Execution;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.parallel.ResourceLock;

// Each Payload gate fails on the defect planted for it in the report-only build, and one enforcing build of the
// defective tree proves the findings fail it: it stops at the first, preflight. That a post-integration-test gate's
// finding fails an enforcing build is node-gate's generic proof.
@Tag("payload")
@ResourceLock("payload")
@Timeout(value = PayloadFixtures.SETUP_MINUTES, unit = TimeUnit.MINUTES)
class PayloadGateFailuresTest {

    @Test
    void preflightFailsOnItsPlantedDefect() {
        Execution run = PayloadFixtures.report();
        assertTrue(run.matches("Node gate preflight in [.] failed"), run::toString);
    }

    @Test
    void payloadBlocklistFailsOnItsPlantedDefect() {
        Execution run = PayloadFixtures.report();
        assertTrue(run.matches("Node gate payload-blocklist in [.] failed"), run::toString);
    }

    @Test
    void payloadSourceRulesFailsOnItsPlantedDefect() {
        Execution run = PayloadFixtures.report();
        assertTrue(run.matches("Node gate payload-source-rules in [.] failed"), run::toString);
    }

    @Test
    void adminViewsFailsOnItsPlantedDefect() {
        Execution run = PayloadFixtures.report();
        assertTrue(run.matches("Node gate admin-views in [.] failed"), run::toString);
    }

    @Test
    void payloadEnvironmentFailsOnItsPlantedDefect() {
        Execution run = PayloadFixtures.report();
        assertTrue(run.matches("Node gate payload-environment in [.] failed"), run::toString);
    }

    @Test
    void payloadGeneratedFailsOnItsPlantedDefect() {
        Execution run = PayloadFixtures.report();
        assertTrue(run.matches("Node gate payload-generated in [.] failed"), run::toString);
    }

    @Test
    void payloadDefaultsFailsOnItsPlantedDefect() {
        Execution run = PayloadFixtures.report();
        assertTrue(run.matches("Node gate payload-defaults in [.] failed"), run::toString);
    }

    @Test
    void payloadMigrationsFailsOnItsPlantedDefect() {
        Execution run = PayloadFixtures.report();
        assertTrue(run.matches("Node gate payload-migrations in [.] failed"), run::toString);
    }

    @Test
    void aPlantedPayloadFindingFailsAnEnforcingBuild() {
        Execution run = PayloadFixtures.enforced();
        assertEquals(1, run.status(), run::toString);
    }

    @Test
    void preflightTheFirstPayloadGateStopsTheEnforcingBuild() {
        Execution run = PayloadFixtures.enforced();
        assertTrue(run.matches("Node gate preflight in [.] failed"), run::toString);
    }
}

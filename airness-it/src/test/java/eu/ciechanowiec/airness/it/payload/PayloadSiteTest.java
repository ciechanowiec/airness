package eu.ciechanowiec.airness.it.payload;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.ConsumerSteps;
import eu.ciechanowiec.airness.it.Execution;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.parallel.ResourceLock;

// The conforming Payload application passes every gate, each bound in the installed parent and run through
// airness:node-gate, and a copy of it on an isolated PostgreSQL passes the real custom admin view scan and the shipped
// access-boundary specification.
@Tag("payload")
@ResourceLock("payload")
@Timeout(value = PayloadFixtures.SETUP_MINUTES, unit = TimeUnit.MINUTES)
class PayloadSiteTest {

    @Test
    void theConformingApplicationPassesMvnCleanVerify() {
        Execution run = PayloadFixtures.conforming();
        assertEquals(0, run.status(), run::toString);
    }

    @Test
    void preflightRunsThroughNodeGateAndPasses() {
        Execution run = PayloadFixtures.conforming();
        assertTrue(run.matches("Node gate preflight in [.] passed"), run::toString);
    }

    @Test
    void payloadBlocklistRunsThroughNodeGateAndPasses() {
        Execution run = PayloadFixtures.conforming();
        assertTrue(run.matches("Node gate payload-blocklist in [.] passed"), run::toString);
    }

    @Test
    void payloadSourceRulesRunsThroughNodeGateAndPasses() {
        Execution run = PayloadFixtures.conforming();
        assertTrue(run.matches("Node gate payload-source-rules in [.] passed"), run::toString);
    }

    @Test
    void adminViewsRunsThroughNodeGateAndPasses() {
        Execution run = PayloadFixtures.conforming();
        assertTrue(run.matches("Node gate admin-views in [.] passed"), run::toString);
    }

    @Test
    void payloadEnvironmentRunsThroughNodeGateAndPasses() {
        Execution run = PayloadFixtures.conforming();
        assertTrue(run.matches("Node gate payload-environment in [.] passed"), run::toString);
    }

    @Test
    void payloadGeneratedRunsThroughNodeGateAndPasses() {
        Execution run = PayloadFixtures.conforming();
        assertTrue(run.matches("Node gate payload-generated in [.] passed"), run::toString);
    }

    @Test
    void payloadDefaultsRunsThroughNodeGateAndPasses() {
        Execution run = PayloadFixtures.conforming();
        assertTrue(run.matches("Node gate payload-defaults in [.] passed"), run::toString);
    }

    @Test
    void payloadMigrationsRunsThroughNodeGateAndPasses() {
        Execution run = PayloadFixtures.conforming();
        assertTrue(run.matches("Node gate payload-migrations in [.] passed"), run::toString);
    }

    @Test
    void theNodeGatesRunOnThePayloadApplication() {
        Execution run = PayloadFixtures.conforming();
        assertTrue(run.matches("Node gate eslint in [.] passed"), run::toString);
    }

    // The collections are reached only through the Payload configuration, which the Payload layer makes a production
    // entry point of knip's production run.
    @Test
    void knipCountsWhatOnlyThePayloadConfigurationReachesAsProductionCode() {
        Execution run = PayloadFixtures.conforming();
        assertTrue(run.matches("Node gate knip in [.] passed"), run::toString);
    }

    @Test
    void thePayloadLayerOverridesTheNodeEslintConfigurationWithTheLayeredOne() {
        assertTrue(
            ConsumerSteps.anyLineMatches(PayloadFixtures.eslintConfiguration(), "@airness/node/eslint-layered"),
            "eslint.config.mjs did not match"
        );
    }

    @Test
    void generatedDenialReadsThePayloadGeneratedFiles() {
        Execution run = PayloadFixtures.conforming();
        assertTrue(run.matches("Generated-file denial read [0-9]+ generated and pinned file"), run::toString);
    }

    @Test
    void agentsAreDeniedTheGeneratedPayloadTypes() {
        assertTrue(
            ConsumerSteps.anyLineMatches(PayloadFixtures.agentSettings(), "Edit[(]src/payload-types[.]ts[)]"),
            ".claude/settings.json did not match"
        );
    }

    @Test
    void theRealAdminViewAndTheShippedAccessBoundarySpecPass() {
        Execution check = PayloadBrowser.result();
        assertEquals(0, check.status(), check::toString);
    }
}

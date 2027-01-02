package eu.ciechanowiec.airness.it.payload;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.ConsumerSteps;
import eu.ciechanowiec.airness.it.Execution;
import java.util.Optional;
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

    private static final String ACCOUNT_CASE
        = "Access boundary of a signed-in account . the account that may do least receives only the access the project";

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
    void theOwnedFileDenialCheckRunsInAPayloadProject() {
        Execution run = PayloadFixtures.conforming();
        assertTrue(run.matches("Agent settings read [0-9]+ deny rule[(]s[)] against [0-9]+ file"), run::toString);
    }

    @Test
    void assetsSyncRemovesTheEditDenialOfTheGeneratedPayloadTypes() {
        Optional<String> settings = PayloadFixtures.agentSettings();
        assertTrue(
            settings.filter(
                text -> !text.contains("Edit(src/payload-types.ts)") && text.contains("Edit(notes.txt)")
            ).isPresent(), settings::toString
        );
    }

    @Test
    void theRealAdminViewAndTheShippedAccessBoundarySpecPass() {
        Execution check = PayloadBrowser.result();
        assertEquals(0, check.status(), check::toString);
    }

    @Test
    void theAccessBoundarySpecAsksAsTheAccountSignedInByTheAuthorizationHeader() {
        Execution check = PayloadBrowser.result();
        assertTrue(check.matches(ACCOUNT_CASE), check::toString);
    }

    @Test
    void theAccessBoundarySpecPrintsTheFieldsASubtreeDeclarationCovers() {
        Execution check = PayloadBrowser.result();
        assertEquals(
            2, check.count("publicAccess entry \"posts[.]read[.]title[.][*][*]\" covers the granted title$"),
            check::toString
        );
    }

    @Test
    void aWriteAnySignedInAccountMayMakeFailsTheBuildUntilItIsDeclared() {
        Execution check = PayloadBrowser.undeclaredGrant();
        assertEquals(1, check.status(), check::toString);
        assertTrue(check.matches("^[-+ ]*\"posts[.]update\",?$"), check::toString);
        assertTrue(check.matches("record the grant under airnessPayload[.]signedInAccess"), check::toString);
    }

    @Test
    void aDeclaredFieldItsLabelKeepsForEditorsFailsTheBuild() {
        Execution check = PayloadBrowser.undeclaredGrant();
        assertTrue(
            check.matches("opens the field .*title.*, which the admin panel describes as .*Title [(]for editors[)]"),
            check::toString
        );
    }

    @Test
    void aSignInThatSignsNobodyInFailsTheBuildInsteadOfPassingWithoutPermissions() {
        Execution check = PayloadBrowser.brokenSignIn();
        assertEquals(1, check.status(), check::toString);
        assertTrue(
            check.matches("Payload answered the session .* saved as it answers a stranger"), check::toString
        );
        assertTrue(check.matches("^ *1 failed$"), check::toString);
    }
}

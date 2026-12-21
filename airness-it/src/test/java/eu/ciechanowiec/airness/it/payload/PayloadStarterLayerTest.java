package eu.ciechanowiec.airness.it.payload;

import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.Harness;
import eu.ciechanowiec.airness.it.StarterApplication;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.parallel.ResourceLock;

// What the Payload layer adds to the application made from the payload-cms starter: its first lockfile also resolves
// the installed @airness/payload, assets-init writes the Payload layer's guide, and every Payload gate passes in the
// same Extended build. The files are read once the verification is over, as the shell read them.
@Tag("payload")
@ResourceLock("payload")
@Timeout(value = StarterApplication.VERIFICATION_MINUTES, unit = TimeUnit.MINUTES)
class PayloadStarterLayerTest {

    @Test
    void theFirstLockfileOfThePayloadCmsApplicationResolvesTheInstalledPayloadPackage() {
        assertTrue(
            PayloadStarterFixtures.verified().fileMatches(
                "pnpm-lock.yaml", "'@airness/payload@" + Harness.version() + "'"
            ),
            "pnpm-lock.yaml did not match"
        );
    }

    @Test
    void assetsInitWritesThePayloadLayerGuideIntoThePayloadCmsApplication() {
        assertTrue(
            PayloadStarterFixtures.verified().fileMatches(".airness/agent-guide-payload.md", "Payload"),
            ".airness/agent-guide-payload.md did not match"
        );
    }

    @Test
    void preflightPassesOnThePayloadCmsApplication() {
        Execution verified = PayloadStarterFixtures.verification();
        assertTrue(verified.matches("Node gate preflight in [.] passed"), verified::toString);
    }

    @Test
    void payloadBlocklistPassesOnThePayloadCmsApplication() {
        Execution verified = PayloadStarterFixtures.verification();
        assertTrue(verified.matches("Node gate payload-blocklist in [.] passed"), verified::toString);
    }

    @Test
    void payloadSourceRulesPassesOnThePayloadCmsApplication() {
        Execution verified = PayloadStarterFixtures.verification();
        assertTrue(verified.matches("Node gate payload-source-rules in [.] passed"), verified::toString);
    }

    @Test
    void adminViewsPassesOnThePayloadCmsApplication() {
        Execution verified = PayloadStarterFixtures.verification();
        assertTrue(verified.matches("Node gate admin-views in [.] passed"), verified::toString);
    }

    @Test
    void payloadEnvironmentPassesOnThePayloadCmsApplication() {
        Execution verified = PayloadStarterFixtures.verification();
        assertTrue(verified.matches("Node gate payload-environment in [.] passed"), verified::toString);
    }

    @Test
    void payloadGeneratedPassesOnThePayloadCmsApplication() {
        Execution verified = PayloadStarterFixtures.verification();
        assertTrue(verified.matches("Node gate payload-generated in [.] passed"), verified::toString);
    }

    @Test
    void payloadDefaultsPassesOnThePayloadCmsApplication() {
        Execution verified = PayloadStarterFixtures.verification();
        assertTrue(verified.matches("Node gate payload-defaults in [.] passed"), verified::toString);
    }

    @Test
    void payloadMigrationsPassesOnThePayloadCmsApplication() {
        Execution verified = PayloadStarterFixtures.verification();
        assertTrue(verified.matches("Node gate payload-migrations in [.] passed"), verified::toString);
    }
}

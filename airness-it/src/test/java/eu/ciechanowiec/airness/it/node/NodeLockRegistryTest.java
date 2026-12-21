package eu.ciechanowiec.airness.it.node;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Harness;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("node")
@ResourceLock("node")
class NodeLockRegistryTest {

    private static final String SERVED = "served";
    private static final String REFUSED = "refused";
    private static final String LOCK_VERSION = Harness.version().replace(".", "[.]");

    @Test
    void theRegistryRefusesALockfileThatRecordsAnotherAirnessNodeIntegrity() {
        assertEquals(REFUSED, NodeLockFixtures.outcome("stale"), "although the lockfile records another integrity");
    }

    @Test
    void theRefusalNamesThePackageAndBothIntegrities() {
        assertTrue(
            NodeLockFixtures.lockCase().fileMatches(
                "stale.log",
                "@airness/node@" + LOCK_VERSION + ": the lockfile records sha512-z4PhNX7vuL3x.*, but .* has sha512-"
            ),
            () -> logOf("stale")
        );
    }

    @Test
    void theRefusalPrintsTheLockfileOnlyInstallThatRefreshesTheLock() {
        assertTrue(
            NodeLockFixtures.lockCase().fileMatches(
                "stale.log",
                "pnpm_config_cache_dir=\"[$][(]mktemp -d[)]\" pnpm install --lockfile-only --fix-lockfile"
                    + " --ignore-scripts"
            ),
            () -> logOf("stale")
        );
    }

    @Test
    void thePrintedRefreshRecordsTheServedIntegrityWithThePinnedPnpm() {
        assertTrue(
            NodeLockFixtures.printedRefreshRecordsTheServedIntegrity(), NodeLockFixtures.printedRefresh()::toString
        );
    }

    @Test
    void theRegistryStartsAgainstALockfileThatRecordsTheServedIntegrity() {
        assertEquals(SERVED, NodeLockFixtures.outcome("current"), () -> logOf("current"));
    }

    @Test
    void theRegistryStartsAgainstALockfileWithoutTheServedAirnessNodeVersion() {
        assertEquals(SERVED, NodeLockFixtures.outcome("other-version"), () -> logOf("other-version"));
    }

    @Test
    void theRegistryStartsAgainstALockfileNotWrittenYet() {
        assertEquals(SERVED, NodeLockFixtures.outcome("missing"), () -> logOf("missing"));
    }

    @Test
    void theRegistryRefusesALockfileThatRecordsAnEarlierAirnessNodeVersion() {
        assertEquals(REFUSED, NodeLockFixtures.outcome("bumped"), "although package.json asks for the served version");
    }

    @Test
    void theVersionRefusalNamesTheImporterAndTheSpecifierTheLockfileRecords() {
        assertTrue(
            NodeLockFixtures.lockCase().fileMatches(
                "bumped.log",
                "@airness/node in importer [.]: its package[.]json asks for " + LOCK_VERSION
                    + ", .* specifier 0[.]0[.]1-earlier"
            ),
            () -> logOf("bumped")
        );
    }

    @Test
    void theRegistryServesTheTarballsOfEveryFreshFlag() {
        assertTrue(NodeLockFixtures.servesEveryFresh(), () -> logOf("repeated/registry"));
    }

    private static String logOf(String start) {
        return NodeLockFixtures.lockCase().read(start + ".log").orElse("no log of " + start);
    }
}

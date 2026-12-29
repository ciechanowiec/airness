package eu.ciechanowiec.airness.it.node;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Harness;
import eu.ciechanowiec.airness.it.NpmRegistry;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("node")
@ResourceLock("node")
class NodeLibraryInstallTest {

    private static final String LOCK = "pnpm-lock.yaml";

    @Test
    void theFixtureInstallUsesThePnpmCacheAndStoreOfTheRun() {
        Consumer installed = NodeLibraryFixtures.library();
        assertTrue(NpmRegistry.cacheAndStoreOfTheRunHold(), installed.directory()::toString);
    }

    @Test
    void aConformingPureTypeScriptModulePasses() {
        assertEquals(0, NodeLibraryFixtures.clean().status(), NodeLibraryFixtures.clean()::toString);
    }

    @Test
    void theNodeProjectCarriesTheManagedEslintConfiguration() {
        assertTrue(
            NodeLibraryFixtures.cleanFiles().fileMatches("eslint.config.mjs", "@airness/node/eslint"),
            "eslint.config.mjs names no @airness/node/eslint"
        );
    }

    @Test
    void theNodeProjectCarriesTheManagedVitestConfiguration() {
        assertTrue(
            NodeLibraryFixtures.cleanFiles().fileMatches("vitest.config.mts", "@airness/node/vitest"),
            "vitest.config.mts names no @airness/node/vitest"
        );
    }

    @Test
    void theLockfileResolvesAirnessNodeByItsVersion() {
        assertTrue(
            NodeLibraryFixtures.cleanFiles().fileMatches(
                LOCK, "'@airness/node@" + Harness.version().replace(".", "[.]") + "':"
            ),
            "the lockfile resolves no @airness/node at the version of the harness under test"
        );
    }

    @Test
    void theFixtureInstallsTheAirnessNodeThisBuildPackedByItsIntegrity() {
        assertTrue(
            AirnessNodePackage.locksIntegrityOf(
                AirnessNodePackage.packed(), NodeLibraryFixtures.cleanFiles().directory().resolve(LOCK)
            ),
            "the lockfile integrity differs from airness-node/target, so a cached older build was installed"
        );
    }

    @Test
    void npmInventoryListsItsEvidenceInTheResult() {
        assertTrue(
            NodeLibraryFixtures.cleanFiles().fileMatches(
                "target/airness/node/module/npm-inventory.json", "\"dependencies[.]json\""
            ),
            "npm-inventory.json lists no dependencies.json"
        );
    }

    @Test
    void npmInventoryRecordsTheInstalledHarnessWithItsLicense() {
        assertTrue(
            NodeLibraryFixtures.cleanFiles().fileMatches(
                "target/airness/node/module/dependencies.json", "\"name\": \"@airness/node\""
            ),
            "dependencies.json records no @airness/node"
        );
    }

    @Test
    void theLicenseAllowlistAndTheFreshnessBoundReadTheInventory() {
        assertTrue(
            NodeLibraryFixtures.clean().matches(
                "Version checking asked npm registries about [1-9][0-9]* package[(]s[)]"
            ),
            NodeLibraryFixtures.clean()::toString
        );
    }

    @Test
    void theReleaseAgeFloorReadsTheInventory() {
        assertTrue(
            NodeLibraryFixtures.clean().matches(
                "Release-age checking asked npm registries about [1-9][0-9]* release[(]s[)]"
            ),
            NodeLibraryFixtures.clean()::toString
        );
    }

    @Test
    void theToolchainOnlyAirnessCanMoveIsNotHeldToTheFreshnessBound() {
        assertFalse(
            NodeLibraryFixtures.clean().matches(
                "Version checking asked the publishers of the pinned toolchain about its releases"
            ),
            NodeLibraryFixtures.clean()::toString
        );
    }

    @Test
    void closingWeighsTheNodeSourcesAgainstTheSuppressionCeiling() {
        assertTrue(
            NodeLibraryFixtures.clean().matches("Node suppressions in force: 0 of 2 allowed"),
            NodeLibraryFixtures.clean()::toString
        );
    }
}

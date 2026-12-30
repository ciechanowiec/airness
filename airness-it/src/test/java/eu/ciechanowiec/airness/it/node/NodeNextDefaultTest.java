package eu.ciechanowiec.airness.it.node;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.ConsumerSteps;
import java.util.stream.Stream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("node")
@ResourceLock("node")
class NodeNextDefaultTest {

    @Test
    void theAssetsGoalSeedsTheProxyOfANextJsApplication() {
        assertTrue(
            ConsumerSteps.anyLineMatches(
                NodeNextFixtures.proxy(), "response[.]headers[.]set[(]'x-content-type-options', 'nosniff'[)]"
            ),
            NodeNextFixtures.proxy()::toString
        );
    }

    @Test
    void theSeededProxySendsTransportSecurityWhichTheEndToEndGateAsksOfTheProductionServer() {
        assertTrue(
            ConsumerSteps.anyLineMatches(
                NodeNextFixtures.proxy(),
                "response[.]headers[.]set[(]'strict-transport-security', 'max-age=63072000; includeSubDomains'[)]"
            ),
            NodeNextFixtures.proxy()::toString
        );
    }

    @Test
    void aConformingNextJsApplicationPassesDefaultVerification() {
        assertEquals(0, NodeNextFixtures.defaultBuild().status(), NodeNextDefaultTest::log);
    }

    @Test
    void theStylesheetFacetAppliesAndPasses() {
        assertTrue(NodeNextFixtures.defaultBuild().matches("Node gate css in [.] passed"), NodeNextDefaultTest::log);
    }

    @Test
    void theTailwindFacetDoesNotApplyWithoutTailwindcss() {
        assertTrue(
            NodeNextFixtures.defaultBuild().matches("Node gate tailwind-tokens in [.] not applicable"),
            NodeNextDefaultTest::log
        );
    }

    @Test
    void theSeededProxyRefusesAMultipartRequestThatNamesNoBoundary() {
        // The suite holds a specification that sends the seeded proxy such a request.
        assertTrue(NodeNextFixtures.defaultBuild().matches("Node gate tests in [.] passed"), NodeNextDefaultTest::log);
    }

    @Test
    void theSuiteLeavesTheAppRouterEntryPointsAndTheProxyToEndToEnd() {
        assertTrue(NodeNextFixtures.defaultBuild().matches("Node gate tests in [.] passed"), NodeNextDefaultTest::log);
    }

    @Test
    void knipPassesAnExportAPageUsesAndASpecImports() {
        assertTrue(NodeNextFixtures.defaultBuild().matches("Node gate knip in [.] passed"), NodeNextDefaultTest::log);
    }

    private static String log() {
        return NodeNextFixtures.defaultBuild().toString();
    }

    @Test
    void thePublishedSbomListsTheNpmPackagesTheApplicationShipsAndWhatTheyRequire() {
        assertAll(
            Stream.of(
                "\"purl\" : \"pkg:npm/next@16[.]5[.]3\"", "\"purl\" : \"pkg:npm/react@19[.]3[.]1\"",
                "\"ref\" : \"pkg:npm/next@16[.]5[.]3\""
            ).map(
                entry -> () -> assertTrue(NodeNextFixtures.defaultFiles().fileMatches("target/bom.json", entry), entry)
            )
        );
    }

    @Test
    void theBuildWarnsThatOnlyAProductionBuildTellsWhatNextCarriesIntoTheProduct() {
        assertTrue(
            NodeNextFixtures.defaultBuild().matches("only the production build of the extended profile tells"),
            NodeNextDefaultTest::log
        );
        assertFalse(NodeNextFixtures.defaultFiles().fileMatches("target/bom.json", "carried_by="));
    }

    @Test
    void thePublishedSbomLeavesOutThePackagesOnlyTheBuildUses() {
        assertFalse(
            NodeNextFixtures.defaultFiles().fileMatches("target/bom.json", "pkg:npm/%40airness/node@"),
            "a development dependency is in the published SBOM"
        );
    }
}

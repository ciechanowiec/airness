package eu.ciechanowiec.airness.it.node;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("node")
@ResourceLock("node")
class NodeGatePassesTest {

    @Test
    void wiringRunsThroughNodeGateAndPasses() {
        assertTrue(reported("Node gate wiring in [.] passed"), NodeGatePassesTest::log);
    }

    @Test
    void typesRunsThroughNodeGateAndPasses() {
        assertTrue(reported("Node gate types in [.] passed"), NodeGatePassesTest::log);
    }

    @Test
    void biomeRunsThroughNodeGateAndPasses() {
        assertTrue(reported("Node gate biome in [.] passed"), NodeGatePassesTest::log);
    }

    @Test
    void oxlintRunsThroughNodeGateAndPasses() {
        assertTrue(reported("Node gate oxlint in [.] passed"), NodeGatePassesTest::log);
    }

    @Test
    void eslintRunsThroughNodeGateAndPasses() {
        assertTrue(reported("Node gate eslint in [.] passed"), NodeGatePassesTest::log);
    }

    @Test
    void sourceRulesRunsThroughNodeGateAndPasses() {
        assertTrue(reported("Node gate source-rules in [.] passed"), NodeGatePassesTest::log);
    }

    @Test
    void configReferencesRunsThroughNodeGateAndPasses() {
        assertTrue(reported("Node gate config-refs in [.] passed"), NodeGatePassesTest::log);
    }

    @Test
    void javascriptAllowlistRunsThroughNodeGateAndPasses() {
        assertTrue(reported("Node gate javascript-allowlist in [.] passed"), NodeGatePassesTest::log);
    }

    @Test
    void archRunsThroughNodeGateAndPasses() {
        assertTrue(reported("Node gate arch in [.] passed"), NodeGatePassesTest::log);
    }

    @Test
    void typeCoverageRunsThroughNodeGateAndPasses() {
        assertTrue(reported("Node gate type-coverage in [.] passed"), NodeGatePassesTest::log);
    }

    @Test
    void knipRunsThroughNodeGateAndPasses() {
        assertTrue(reported("Node gate knip in [.] passed"), NodeGatePassesTest::log);
    }

    @Test
    void testsRunsThroughNodeGateAndPasses() {
        assertTrue(reported("Node gate tests in [.] passed"), NodeGatePassesTest::log);
    }

    @Test
    void installScriptsRunsThroughNodeGateAndPasses() {
        assertTrue(reported("Node gate install-scripts in [.] passed"), NodeGatePassesTest::log);
    }

    @Test
    void releaseAgeRunsThroughNodeGateAndPasses() {
        assertTrue(reported("Node gate release-age in [.] passed"), NodeGatePassesTest::log);
    }

    @Test
    void npmInventoryRunsThroughNodeGateAndPasses() {
        assertTrue(reported("Node gate npm-inventory in [.] passed"), NodeGatePassesTest::log);
    }

    // The facets the library does not have read as not applicable, never as a pass.
    @Test
    void cssRunsThroughNodeGateAndHasNothingToJudge() {
        assertTrue(reported("Node gate css in [.] not applicable"), NodeGatePassesTest::log);
    }

    @Test
    void tailwindTokensRunsThroughNodeGateAndHasNothingToJudge() {
        assertTrue(reported("Node gate tailwind-tokens in [.] not applicable"), NodeGatePassesTest::log);
    }

    @Test
    void generatedRunsThroughNodeGateAndHasNothingToJudge() {
        assertTrue(reported("Node gate generated in [.] not applicable"), NodeGatePassesTest::log);
    }

    private static boolean reported(String pattern) {
        return NodeLibraryFixtures.clean().matches(pattern);
    }

    private static String log() {
        return NodeLibraryFixtures.clean().toString();
    }
}

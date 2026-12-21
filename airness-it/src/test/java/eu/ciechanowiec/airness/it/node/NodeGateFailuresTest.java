package eu.ciechanowiec.airness.it.node;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("node")
@ResourceLock("node")
class NodeGateFailuresTest {

    @Test
    void wiringFailsOnItsPlantedDefect() {
        assertTrue(reported("Node gate wiring in [.] failed"), NodeGateFailuresTest::log);
    }

    @Test
    void typesFailsOnItsPlantedDefect() {
        assertTrue(reported("Node gate types in [.] failed"), NodeGateFailuresTest::log);
    }

    @Test
    void biomeFailsOnItsPlantedDefect() {
        assertTrue(reported("Node gate biome in [.] failed"), NodeGateFailuresTest::log);
    }

    @Test
    void oxlintFailsOnItsPlantedDefect() {
        assertTrue(reported("Node gate oxlint in [.] failed"), NodeGateFailuresTest::log);
    }

    @Test
    void eslintFailsOnItsPlantedDefect() {
        assertTrue(reported("Node gate eslint in [.] failed"), NodeGateFailuresTest::log);
    }

    @Test
    void sourceRulesFailsOnItsPlantedDefect() {
        assertTrue(reported("Node gate source-rules in [.] failed"), NodeGateFailuresTest::log);
    }

    @Test
    void configReferencesFailsOnItsPlantedDefect() {
        assertTrue(reported("Node gate config-refs in [.] failed"), NodeGateFailuresTest::log);
    }

    @Test
    void javascriptAllowlistFailsOnItsPlantedDefect() {
        assertTrue(reported("Node gate javascript-allowlist in [.] failed"), NodeGateFailuresTest::log);
    }

    @Test
    void archFailsOnItsPlantedDefect() {
        assertTrue(reported("Node gate arch in [.] failed"), NodeGateFailuresTest::log);
    }

    @Test
    void typeCoverageFailsOnItsPlantedDefect() {
        assertTrue(reported("Node gate type-coverage in [.] failed"), NodeGateFailuresTest::log);
    }

    @Test
    void knipFailsOnItsPlantedDefect() {
        assertTrue(reported("Node gate knip in [.] failed"), NodeGateFailuresTest::log);
    }

    @Test
    void testsFailsOnItsPlantedDefect() {
        assertTrue(reported("Node gate tests in [.] failed"), NodeGateFailuresTest::log);
    }

    @Test
    void installScriptsFailsOnItsPlantedDefect() {
        assertTrue(reported("Node gate install-scripts in [.] failed"), NodeGateFailuresTest::log);
    }

    @Test
    void releaseAgeFailsOnItsPlantedDefect() {
        assertTrue(reported("Node gate release-age in [.] failed"), NodeGateFailuresTest::log);
    }

    @Test
    void cssFailsOnItsPlantedDefect() {
        assertTrue(reported("Node gate css in [.] failed"), NodeGateFailuresTest::log);
    }

    @Test
    void tailwindTokensFailsOnItsPlantedDefect() {
        assertTrue(reported("Node gate tailwind-tokens in [.] failed"), NodeGateFailuresTest::log);
    }

    @Test
    void generatedFailsOnItsPlantedDefect() {
        assertTrue(reported("Node gate generated in [.] failed"), NodeGateFailuresTest::log);
    }

    private static boolean reported(String pattern) {
        return NodeLibraryFixtures.report().matches(pattern);
    }

    private static String log() {
        return NodeLibraryFixtures.report().toString();
    }
}

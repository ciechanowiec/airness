package eu.ciechanowiec.airness.it.node;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("node")
@ResourceLock("node")
class NodeNextReportTest {

    @Test
    void reportOnlyModePrintsThePlantedFacetFindings() {
        assertEquals(0, NodeNextFixtures.reportBuild().status(), NodeNextReportTest::log);
    }

    @Test
    void nodeProjectsPassesOverThePackageJsonTheBuildWrote() {
        assertFalse(NodeNextFixtures.reportBuild().matches("no gate checks"), NodeNextReportTest::log);
    }

    @Test
    void bundleReportsAClientBundleOverTheLoweredBudget() {
        assertTrue(NodeNextFixtures.reportBuild().matches("is over budget"), NodeNextReportTest::log);
    }

    @Test
    void theShippedAccessibilitySweepReportsTheFaintText() {
        assertTrue(NodeNextFixtures.reportBuild().matches("color-contrast"), NodeNextReportTest::log);
    }

    @Test
    void endToEndFailsOnItsPlantedDefect() {
        assertTrue(NodeNextFixtures.reportBuild().matches("Node gate e2e in [.] failed"), NodeNextReportTest::log);
    }

    private static String log() {
        return NodeNextFixtures.reportBuild().toString();
    }
}

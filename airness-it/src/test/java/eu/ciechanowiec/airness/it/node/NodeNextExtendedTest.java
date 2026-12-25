package eu.ciechanowiec.airness.it.node;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("node")
@ResourceLock("node")
class NodeNextExtendedTest {

    private static final String RESULTS = "target/airness/node/module/";

    @Test
    void theExtendedFacetGatesPassAConformingNextJsApplication() {
        assertEquals(0, NodeNextFixtures.extendedBuild().status(), NodeNextExtendedTest::log);
    }

    @Test
    void npmSbomRunsThroughNodeGateAndPasses() {
        assertTrue(
            NodeNextFixtures.extendedBuild().matches("Node gate npm-sbom in [.] passed"),
            NodeNextExtendedTest::log
        );
    }

    @Test
    void buildRunsThroughNodeGateAndPasses() {
        assertTrue(
            NodeNextFixtures.extendedBuild().matches("Node gate build in [.] passed"),
            NodeNextExtendedTest::log
        );
    }

    @Test
    void bundleRunsThroughNodeGateAndPasses() {
        assertTrue(
            NodeNextFixtures.extendedBuild().matches("Node gate bundle in [.] passed"),
            NodeNextExtendedTest::log
        );
    }

    @Test
    void endToEndRunsThroughNodeGateAndPasses() {
        assertTrue(NodeNextFixtures.extendedBuild().matches("Node gate e2e in [.] passed"), NodeNextExtendedTest::log);
    }

    @Test
    void npmSbomListsItsEvidenceInTheResult() {
        assertTrue(
            NodeNextFixtures.extendedFiles().fileMatches(RESULTS + "npm-sbom.json", "\"bom[.]cdx[.]json\""),
            "npm-sbom.json lists no bom.cdx.json"
        );
    }

    @Test
    void theSbomIsCyclonedxAndNamesTheResolvedNextByItsPackageUrl() {
        assertTrue(
            NodeNextFixtures.extendedFiles().fileMatches(RESULTS + "bom.cdx.json", "\"pkg:npm/next@16[.]5[.]3\""),
            "bom.cdx.json names no pkg:npm/next@16.5.3"
        );
    }

    @Test
    void theBundleGateMeasuresTheBuild() {
        assertTrue(NodeNextFixtures.extendedBuild().matches("client JavaScript .* gzipped"), NodeNextExtendedTest::log);
    }

    private static String log() {
        return NodeNextFixtures.extendedBuild().toString();
    }
}

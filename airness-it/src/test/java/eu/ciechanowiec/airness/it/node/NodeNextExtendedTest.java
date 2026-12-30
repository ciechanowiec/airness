package eu.ciechanowiec.airness.it.node;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.stream.Stream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("node")
@ResourceLock("node")
class NodeNextExtendedTest {

    private static final String RESULTS = "target/airness/node/module/";
    private static final String NOTICES = "target/airness/notices/THIRD-PARTY-NOTICES.txt";
    private static final String COMPONENTS = "target/airness/notices/components.json";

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

    @Test
    void theNoticesNameWhatTheBuiltApplicationShipsInsideNext() {
        assertAll(
            Stream.of(
                "pkg:npm/busboy[?]carried_by=next%4016[.]5[.]3&path=dist/compiled/busboy",
                "pkg:npm/react-dom-builtin[?]carried_by=next%4016[.]5[.]3&path=dist/compiled/react-dom"
            ).map(
                shipped -> () -> assertAll(
                    () -> assertTrue(NodeNextFixtures.extendedFiles().fileMatches(NOTICES, shipped), shipped),
                    () -> assertTrue(NodeNextFixtures.extendedFiles().fileMatches(COMPONENTS, shipped), shipped)
                )
            )
        );
    }

    @Test
    void theNoticesLeaveOutWhatNextCarriesAndTheApplicationNeverLoads() {
        // Next.js needs the first three to build, and ships the last only with a route that draws an image.
        assertAll(
            Stream.of("babel-packages[?]", "ignore-loader[?]", "sass-loader[?]", "%40vercel/og@").map(
                absent -> () -> assertFalse(
                    NodeNextFixtures.extendedFiles().fileMatches(NOTICES, "pkg:npm/" + absent), absent
                )
            )
        );
    }

    private static String log() {
        return NodeNextFixtures.extendedBuild().toString();
    }
}

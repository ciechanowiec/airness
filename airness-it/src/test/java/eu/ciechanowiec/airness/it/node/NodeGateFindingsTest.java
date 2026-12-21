package eu.ciechanowiec.airness.it.node;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("node")
@ResourceLock("node")
class NodeGateFindingsTest {

    @Test
    void reportOnlyModePrintsEveryPlantedFinding() {
        assertEquals(0, NodeLibraryFixtures.report().status(), NodeGateFindingsTest::log);
    }

    @Test
    void wiringReportsALibraryAtAVersionTheHarnessDoesNotRun() {
        assertTrue(
            reported("typescript resolves to 6[.]0[.]2, but the harness runs 6[.]0[.]3"),
            NodeGateFindingsTest::log
        );
    }

    @Test
    void typesReportsTheTypeError() {
        assertTrue(
            reported("src/wrong[.]ts.*Type 'string' is not assignable to type 'number'"),
            NodeGateFindingsTest::log
        );
    }

    @Test
    void biomeReportsTheFormattingDefect() {
        assertTrue(reported("src/formatted[.]ts format"), NodeGateFindingsTest::log);
    }

    @Test
    void oxlintReportsTheNativeRule() {
        assertTrue(reported("no-promise-executor-return"), NodeGateFindingsTest::log);
    }

    @Test
    void eslintReportsTheTypeAwareRule() {
        assertTrue(reported("no-magic-numbers"), NodeGateFindingsTest::log);
    }

    @Test
    void sourceRulesReportsTheParentRelativeImport() {
        assertTrue(reported("src/deep/read[.]ts:1 \\[no-deep-relative-imports\\]"), NodeGateFindingsTest::log);
    }

    @Test
    void configReferencesReportsTheExclusionThatReachesNothing() {
        assertTrue(
            reported("generatedArtefacts entry \"src/generated/[*][*]\" excludes nothing"),
            NodeGateFindingsTest::log
        );
    }

    @Test
    void javascriptAllowlistReportsTheHandWrittenJavaScript() {
        assertTrue(reported("src/legacy[.]js hand-written JavaScript is banned"), NodeGateFindingsTest::log);
    }

    @Test
    void archReportsTheCycle() {
        assertTrue(reported("no-circular.*src/cycle-"), NodeGateFindingsTest::log);
    }

    @Test
    void typeCoverageReportsTheExplicitAny() {
        assertTrue(reported("src/loose[.]ts"), NodeGateFindingsTest::log);
    }

    @Test
    void testsReportsTheFailingSpec() {
        assertTrue(reported("tests/wrong[.]spec[.]ts"), NodeGateFindingsTest::log);
    }

    @Test
    void cssReportsTheStylelintFinding() {
        assertTrue(reported("Unknown property \"colr\".*property-no-unknown"), NodeGateFindingsTest::log);
    }

    @Test
    void tailwindTokensReportsTheArbitraryValueOfATailwindProject() {
        assertTrue(reported("src/badge[.]tsx:1:.* arbitrary Tailwind value `-\\[#0a7\\]`"), NodeGateFindingsTest::log);
    }

    @Test
    void installScriptsReportsTheDecisionAboutNothing() {
        assertTrue(
            reported("allowBuilds[.]left-pad names no installed dependency that runs an install script"),
            NodeGateFindingsTest::log
        );
    }

    @Test
    void releaseAgeReportsTheLenientFloor() {
        assertTrue(reported("minimumReleaseAgeStrict: must be true"), NodeGateFindingsTest::log);
    }

    @Test
    void wiringReportsAWorkspaceThatLeavesCyclesToPnpm() {
        assertTrue(reported("disallowWorkspaceCycles: must be true"), NodeGateFindingsTest::log);
    }

    @Test
    void generatedReportsTheFileItsCommandWritesUncommitted() {
        assertTrue(
            reported("src/generated/routes[.]ts (is not tracked by git|changed when regenerated)"),
            NodeGateFindingsTest::log
        );
    }

    private static boolean reported(String pattern) {
        return NodeLibraryFixtures.report().matches(pattern);
    }

    private static String log() {
        return NodeLibraryFixtures.report().toString();
    }
}

package eu.ciechanowiec.airness.it.node;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Consumer;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("node")
@ResourceLock("node")
class NodeKnipFindingsTest {

    private static final String KNIP_RESULT = "target/airness/node/module/knip.json";

    @Test
    void knipReportsTheUnusedFile() {
        assertTrue(reported("src/legacy[.]js"), NodeKnipFindingsTest::log);
    }

    @Test
    void knipReportsAnExportOnlyASpecImports() {
        assertTrue(reported("doubled +src/amount[.]ts"), NodeKnipFindingsTest::log);
    }

    @Test
    void knipPassesAnExportProductionCodeUses() {
        assertFalse(reported("negated +src/amount[.]ts"), NodeKnipFindingsTest::log);
    }

    @Test
    void knipRefusesTheRetiredProductionDeadCodeSetting() {
        assertTrue(
            reported("package[.]json airness[.]productionDeadCode: the production run of the knip gate always happens"),
            NodeKnipFindingsTest::log
        );
    }

    @Test
    void knipPassesOverAnExportAReleaseTagSetsAside() {
        assertFalse(reported("tripled +src/amount[.]ts"), NodeKnipFindingsTest::log);
    }

    @Test
    void knipCountsWhatADeclaredProductionEntryPointReachesAsUsed() {
        Consumer results = NodeLibraryFixtures.reportFiles();
        assertTrue(
            results.read(KNIP_RESULT).isPresent() && !results.fileMatches(KNIP_RESULT, "src/lib/migrate[.]ts"),
            () -> results.read(KNIP_RESULT).toString()
        );
    }

    @Test
    void knipNamesEachProductionEntryPointTheProjectDeclares() {
        assertTrue(
            reported("production entry points the project declares: scripts/migrate[.]ts [(]the start script runs it"),
            NodeKnipFindingsTest::log
        );
    }

    private static boolean reported(String pattern) {
        return NodeLibraryFixtures.report().matches(pattern);
    }

    private static String log() {
        return NodeLibraryFixtures.report().toString();
    }
}

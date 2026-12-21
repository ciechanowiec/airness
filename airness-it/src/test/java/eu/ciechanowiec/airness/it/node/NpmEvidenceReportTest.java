package eu.ciechanowiec.airness.it.node;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("node")
@ResourceLock("node")
class NpmEvidenceReportTest {

    @Test
    void anInventoryWrittenPastAFailingWiringIsNamedAsSuch() {
        assertTrue(
            NodeLibraryFixtures.report().matches("npm evidence written past a failing wiring gate"),
            NodeLibraryFixtures.report()::toString
        );
    }

    @Test
    void closingCountsADisableCommentAndAKnipReleaseTagAgainstTheCeiling() {
        assertTrue(
            NodeLibraryFixtures.report().matches("Node suppressions in force: 2 of 2 allowed"),
            NodeLibraryFixtures.report()::toString
        );
    }
}

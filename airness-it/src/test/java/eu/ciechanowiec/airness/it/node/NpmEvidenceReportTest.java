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

    @Test
    void theReleaseAgeFloorReportsALenientSetting() {
        assertTrue(
            NodeLibraryFixtures.report().matches("pnpm settings that hold the release-age floor at install time"),
            NodeLibraryFixtures.report()::toString
        );
        assertTrue(
            NodeLibraryFixtures.report().matches("minimumReleaseAgeStrict: must be true"),
            NodeLibraryFixtures.report()::toString
        );
    }
}

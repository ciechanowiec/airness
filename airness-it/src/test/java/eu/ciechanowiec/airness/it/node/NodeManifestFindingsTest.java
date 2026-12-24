package eu.ciechanowiec.airness.it.node;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("node")
@ResourceLock("node")
class NodeManifestFindingsTest {

    @Test
    void wiringReportsANodeRangeThatLeavesOutThePinnedNode() {
        assertTrue(
            NodeLibraryFixtures.report().matches("engines[.]node is <26[.]0[.]0, which leaves out the pinned Node"),
            NodeLibraryFixtures.report()::toString
        );
    }
}

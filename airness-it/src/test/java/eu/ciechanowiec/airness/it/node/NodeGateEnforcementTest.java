package eu.ciechanowiec.airness.it.node;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("node")
@ResourceLock("node")
class NodeGateEnforcementTest {

    @Test
    void aDeclaredGeneratedArtefactIsDeniedToAgentsThroughAssetsSync() {
        assertTrue(
            NodeLibraryFixtures.report().matches("Edit[(]src/generated/[*][*][)]"),
            NodeLibraryFixtures.report()::toString
        );
    }

    @Test
    void aPlantedGateFindingFailsAnEnforcingBuild() {
        assertEquals(1, NodeLibraryFixtures.enforced().status(), NodeLibraryFixtures.enforced()::toString);
    }

    @Test
    void wiringTheFirstGateOfVerifyStopsTheEnforcingBuild() {
        assertTrue(
            NodeLibraryFixtures.enforced().matches("Node gate wiring in [.] failed"),
            NodeLibraryFixtures.enforced()::toString
        );
    }
}

package eu.ciechanowiec.airness.it.node;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

/**
 * Verifies that the gates that read types judge a fresh checkout of a Next.js application by the types Next.js
 * generates, which no earlier build left there.
 */
@Tag("node")
@ResourceLock("node")
class NodeNextTypesTest {

    @Test
    void theGatesThatReadTypesFindTheTypesOfNextJsOnAFreshCheckout() {
        Execution built = NodeNextFixtures.freshTypes();
        assertAll(
            () -> assertEquals(0, built.status(), built::toString),
            () -> assertTrue(built.matches("Node gate types in [.] passed"), built::toString),
            () -> assertTrue(built.matches("Node gate eslint in [.] passed"), built::toString),
            () -> assertTrue(built.matches("Node gate type-coverage in [.] passed"), built::toString)
        );
    }
}

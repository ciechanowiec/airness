package eu.ciechanowiec.airness.governance.container;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class DigestPinTest {

    private static final String DIGEST = "@sha256:" + "a".repeat(64);

    @Test
    void acceptsATaggedImagePinnedByDigest() {
        for (String pinned : List.of("node:26.13.1-alpine" + DIGEST, "ghcr.io/owner/tool:v1.2" + DIGEST)) {
            assertTrue(DigestPin.pins(pinned), pinned);
        }
    }

    @Test
    void refusesAnImageThatLacksTheTagOrTheDigest() {
        for (
            String loose : List.of(
                "node" + DIGEST, "node:26", "node:26@sha256:short", "Node:26" + DIGEST, "node:26" + DIGEST + " "
            )
        ) {
            assertFalse(DigestPin.pins(loose), loose);
        }
    }
}

package eu.ciechanowiec.airness.maven.toolchain;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.maven.ArchiveServer;
import java.net.URI;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * The SHA-256 of a served archive is the one of its bytes, and an archive that is not served fails.
 */
class ArchiveDigestTest {

    private final ArchiveServer server;

    ArchiveDigestTest() {
        this.server = new ArchiveServer();
    }

    @AfterEach
    void stop() {
        this.server.close();
    }

    @Test
    void computesTheChecksumOfAServedArchiveAndFailsOnAMissingOne() {
        byte[] archive = "an archive".getBytes(UTF_8);
        URI served = this.server.serve("/kit.tgz", archive);
        assertAll(
            () -> assertEquals(ArchiveServer.sha256(archive), ArchiveDigest.sha256(served)),
            () -> assertThrows(IllegalStateException.class, () -> ArchiveDigest.sha256(this.server.uri("/missing.tgz")))
        );
    }

    @Test
    void failsWhenNothingAnswersAtTheAddressOrTheBuildIsInterrupted() {
        URI served = this.server.serve("/kit.tgz", "an archive".getBytes(UTF_8));
        Thread.currentThread().interrupt();
        IllegalStateException interrupted = assertThrows(
            IllegalStateException.class, () -> ArchiveDigest.sha256(served)
        );
        boolean kept = Thread.interrupted();
        this.server.close();
        assertAll(
            () -> assertTrue(String.valueOf(interrupted.getMessage()).startsWith("Interrupted while downloading")),
            () -> assertTrue(kept),
            () -> assertThrows(IllegalStateException.class, () -> ArchiveDigest.sha256(served))
        );
    }
}

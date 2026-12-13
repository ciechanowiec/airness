package eu.ciechanowiec.airness.maven.toolchain;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.PipedInputStream;
import java.io.UncheckedIOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;

/**
 * Moving the snapshot moves every pin after it to the highest version the snapshot's indexes hold, and leaves the
 * release pocket's pin as it is.
 */
class SnapshotPinsTest {

    private static final String DOCKERFILE = """
        RUN apt-get install --yes ca-certificates=20260223
        RUN printf '%s\\n' 'URIs: https://snapshot.ubuntu.com/ubuntu/20261210T000000Z/' \\
            && apt-get install --yes --no-install-recommends \\
                ca-certificates=20261130ubuntu0.26.04.1 \\
                curl=8.18.0-1ubuntu2.8 \\
            && rm -rf /var/lib/apt/lists/*
        RUN apt-get install --yes --no-install-recommends \\
                libcups2t64=2.4.16-1ubuntu1.5 \\
            && rm -rf /var/lib/apt/lists/*
        """;
    private static final String LATER = "20261213T000000Z";
    private static final String CURL = "curl";

    @Test
    void readsThePackagesPinnedFromTheSnapshot() {
        assertEquals(
            Set.of("ca-certificates", CURL, "libcups2t64"), new SnapshotPins(DOCKERFILE).packages()
        );
    }

    @Test
    void movesTheSnapshotAndEveryPinItHolds() {
        RefreshedManifest moved = new SnapshotPins(DOCKERFILE).moved(
            LATER, Map.of(
                "ca-certificates", "20261130ubuntu0.26.04.1", CURL, "8.18.0-1ubuntu2.10",
                "libcups2t64", "2.4.16-1ubuntu1.6"
            )
        );
        String expected = DOCKERFILE.replace("20261210T000000Z", LATER)
            .replace("curl=8.18.0-1ubuntu2.8", "curl=8.18.0-1ubuntu2.10")
            .replace("libcups2t64=2.4.16-1ubuntu1.5", "libcups2t64=2.4.16-1ubuntu1.6");
        assertAll(
            () -> assertEquals(expected, moved.manifest()),
            () -> assertEquals(
                List.of(
                    "Ubuntu archive snapshot 20261210T000000Z -> " + LATER,
                    "curl 8.18.0-1ubuntu2.8 -> 8.18.0-1ubuntu2.10",
                    "libcups2t64 2.4.16-1ubuntu1.5 -> 2.4.16-1ubuntu1.6"
                ), moved.moves()
            )
        );
    }

    @Test
    void reportsNoMoveWhenTheSnapshotAndThePinsStand() {
        Map<String, String> pinned = Map.of(
            "ca-certificates", "20261130ubuntu0.26.04.1", CURL, "8.18.0-1ubuntu2.8", "libcups2t64",
            "2.4.16-1ubuntu1.5"
        );
        RefreshedManifest moved = new SnapshotPins(DOCKERFILE).moved("20261210T000000Z", pinned);
        assertAll(
            () -> assertEquals(DOCKERFILE, moved.manifest()),
            () -> assertEquals(List.of(), moved.moves())
        );
    }

    @Test
    void refusesASnapshotWithoutAPinnedPackageAndADockerfileWithoutASnapshot() {
        SnapshotPins pins = new SnapshotPins(DOCKERFILE);
        Map<String, String> partial = Map.of(CURL, "8.18.0-1ubuntu2.8");
        IllegalStateException missing = assertThrows(IllegalStateException.class, () -> pins.moved(LATER, partial));
        IllegalStateException unnamed = assertThrows(
            IllegalStateException.class, () -> new SnapshotPins("FROM scratch\n")
        );
        assertAll(
            () -> assertEquals("The snapshot " + LATER + " holds no version of ca-certificates", missing.getMessage()),
            () -> assertEquals(
                "The dev container's Dockerfile names no snapshot under https://snapshot.ubuntu.com/ubuntu/",
                unnamed.getMessage()
            )
        );
    }

    @Test
    void keepsTheHighestVersionOfEveryWantedPackageAcrossIndexes() {
        String release = """
            Package: curl
            Architecture: amd64
            Version: 8.18.0-1ubuntu2.8

            Package: wget
            Version: 1.25.0-2

            Package: libcups2t64
            Version: 2.4.16-1ubuntu1.6
            """;
        String updates = """
            Package: curl
            Version: 8.18.0-1ubuntu2.10

            Package: libcups2t64
            Version: 2.4.16-1ubuntu1.5
            """;
        Map<String, String> newest = new HashMap<>();
        Set<String> wanted = Set.of(CURL, "libcups2t64");
        SnapshotPins.read(index(release), wanted, newest);
        SnapshotPins.read(index(updates), wanted, newest);
        assertEquals(Map.of(CURL, "8.18.0-1ubuntu2.10", "libcups2t64", "2.4.16-1ubuntu1.6"), newest);
    }

    @Test
    @SneakyThrows
    void failsOnAnIndexThatCannotBeRead() {
        Map<String, String> newest = new HashMap<>();
        Set<String> wanted = Set.of(CURL);
        // A pipe without a writer refuses to be read.
        try (InputStream broken = new PipedInputStream()) {
            assertThrows(UncheckedIOException.class, () -> SnapshotPins.read(broken, wanted, newest));
        }
    }

    private static InputStream index(String text) {
        return new ByteArrayInputStream(text.getBytes(UTF_8));
    }
}

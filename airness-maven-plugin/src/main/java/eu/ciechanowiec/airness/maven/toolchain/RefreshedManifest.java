package eu.ciechanowiec.airness.maven.toolchain;

import java.util.List;

/**
 * A toolchain manifest that {@link ToolchainRefresh} moved to the newest release of every pinned line.
 *
 * @param manifest the text of the manifest
 * @param moves    every tool moved, with the release it left and the one it took
 */
record RefreshedManifest(String manifest, List<String> moves) {

    /**
     * Copies the moves, so the result cannot change.
     *
     * @param manifest the text of the manifest
     * @param moves    the moves
     */
    RefreshedManifest {
        moves = List.copyOf(moves);
    }
}

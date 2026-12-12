package eu.ciechanowiec.airness.maven.toolchain;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.function.Function;

/**
 * Moves every tool of the toolchain manifest to the newest release of its pinned line.
 *
 * <p>A move stays on the pinned line, the Temurin feature, the major release of Maven and Docker, the year of
 * Ubuntu, because a release of a newer line changes what the harness builds with and is a change of its own, which
 * freshness reporting names. Each move rewrites the release, the addresses and the checksums.
 *
 * @param releases the releases a tool's publisher lists from its pinned line on
 * @param digest   the SHA-256 of the archive at an address
 */
record ToolchainRefresh(BiFunction<String, String, List<String>> releases, Function<URI, String> digest) {

    /**
     * The manifest with every tool on the newest release of its line, and the moves that made it.
     *
     * @param manifest the text of the manifest
     * @return the refreshed manifest
     */
    Refreshed refreshed(String manifest) {
        ToolchainManifest pins = parsed(manifest);
        ManifestRewrite text = new ManifestRewrite(manifest);
        List<String> moves = new ArrayList<>();
        for (String tool : pins.tools()) {
            String pinned = pins.version(tool);
            Optional<String> newest = ToolchainFreshness.newestOfLine(tool, pinned, this.releases.apply(tool, pinned));
            if (newest.isPresent()) {
                text = text.moved(tool, pinned, newest.orElseThrow(), this.digest);
                moves.add("%s %s -> %s".formatted(tool, pinned, newest.orElseThrow()));
            }
        }
        return new Refreshed(text.text(), moves);
    }

    private static ToolchainManifest parsed(String manifest) {
        try {
            return ToolchainManifest.read(new ByteArrayInputStream(manifest.getBytes(StandardCharsets.UTF_8)));
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not read the toolchain manifest", exception);
        }
    }

    /**
     * A refreshed manifest.
     *
     * @param manifest the text of the manifest
     * @param moves    every tool moved, with the release it left and the one it took
     */
    record Refreshed(String manifest, List<String> moves) {

        /**
         * Copies the moves, so the result cannot change.
         *
         * @param manifest the text of the manifest
         * @param moves    the moves
         */
        Refreshed {
            moves = List.copyOf(moves);
        }
    }
}

package eu.ciechanowiec.airness.maven.toolchain;

import eu.ciechanowiec.airness.maven.toolchain.manifest.ToolchainManifest;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.UnaryOperator;

/**
 * Moves every tool of the toolchain manifest to the newest release of its pinned line.
 *
 * <p>A move stays on the pinned line, the Temurin feature, the major release of Maven, Node, pnpm, jq and Docker, the
 * year of Ubuntu, because a release of a newer line changes what the harness builds with and is a change of its
 * own, which freshness reporting names. A Playwright browser moves to the release and revision the Playwright of the
 * harness drives instead, whatever its line, because that Playwright starts no other. Each move rewrites the
 * release, the addresses and the checksums.
 *
 * @param releases the releases a tool's publisher lists from its pinned line on
 * @param browsers the browser of a name the Playwright of the harness drives
 * @param digest   the SHA-256 of the archive at an address
 */
record ToolchainRefresh(
    BiFunction<String, String, List<String>> releases, Function<String, Optional<PlaywrightBrowser>> browsers,
    Function<URI, String> digest
) {

    /**
     * The manifest with every tool on the newest release of its line, and the moves that made it.
     *
     * @param manifest the text of the manifest
     * @return the refreshed manifest
     */
    RefreshedManifest refreshed(String manifest) {
        ToolchainManifest pins = parsed(manifest);
        List<Move> moves = pins.tools().stream().flatMap(tool -> this.move(pins, tool).stream()).toList();
        ManifestRewrite text = moves.stream().map(Move::rewrite).reduce(
            new ManifestRewrite(manifest), (rewritten, rewrite) -> rewrite.apply(rewritten), (first, _) -> first
        );
        return new RefreshedManifest(text.text(), moves.stream().map(Move::description).toList());
    }

    private Optional<Move> move(ToolchainManifest pins, String tool) {
        String pinned = pins.version(tool);
        return pins.revision(tool).map(revision -> this.driven(tool, new PlaywrightBrowser(pinned, revision)))
            .orElseGet(() -> this.newestOfLine(tool, pinned));
    }

    // A browser moves to the release and revision the Playwright of the harness drives, when they are not pinned.
    private Optional<Move> driven(String tool, PlaywrightBrowser pinned) {
        PlaywrightBrowser driven = this.browsers.apply(tool).orElseThrow(
            () -> new IllegalStateException("The Playwright of the harness drives no " + tool)
        );
        return Optional.of(driven).filter(browser -> !browser.version().equals(pinned.version())).map(
            browser -> new Move(
                described(tool, pinned.version(), browser.version()),
                text -> text.moved(tool, pinned, browser, this.digest)
            )
        );
    }

    private Optional<Move> newestOfLine(String tool, String pinned) {
        return ToolchainFreshness.newestOfLine(tool, pinned, this.releases.apply(tool, pinned)).map(
            newest -> new Move(described(tool, pinned, newest), text -> text.moved(tool, pinned, newest, this.digest))
        );
    }

    private static String described(String tool, String from, String to) {
        return "%s %s -> %s".formatted(tool, from, to);
    }

    private static ToolchainManifest parsed(String manifest) {
        try {
            return ToolchainManifest.read(new ByteArrayInputStream(manifest.getBytes(StandardCharsets.UTF_8)));
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not read the toolchain manifest", exception);
        }
    }

    /**
     * One tool's move, as the refresh reports it and as it rewrites the manifest.
     *
     * @param description the tool, the pinned release and the release it moves to
     * @param rewrite     the rewrite that moves it
     */
    private record Move(String description, UnaryOperator<ManifestRewrite> rewrite) {
    }
}

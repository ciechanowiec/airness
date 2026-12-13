package eu.ciechanowiec.airness.maven.toolchain;

import java.io.IOException;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.net.URI;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Moves one tool of the toolchain manifest to another release, in the manifest's own text.
 *
 * <p>The release is written in the version, and in the address and archive name of every platform, in each
 * spelling the publisher uses: as it is, and for Temurin with the plus sign of its build number written
 * {@code %2B} in the address and {@code _} in the archive name. Then the SHA-256 of every archive the tool now
 * names is replaced by the checksum of that archive. Every other line, comments included, stays as it was, so the
 * change reads as the move it is.
 *
 * @param text the manifest
 */
record ManifestRewrite(String text) {

    private static final String SHA256 = "sha256";
    private static final List<String> KEPT = List.of(SHA256, "minimum", "license", "scope", "variable", "home", "bin");

    /**
     * The manifest with the tool moved to the release.
     *
     * @param tool   the tool
     * @param from   the release the manifest pins
     * @param to     the release to pin instead
     * @param digest the SHA-256 of the archive at an address
     * @return the rewritten manifest
     */
    ManifestRewrite moved(String tool, String from, String to, Function<URI, String> digest) {
        return this.moved(tool, spellings(from, to), digest);
    }

    /**
     * The manifest with the tool moved to another release and the Playwright revision its directory names, as a
     * Playwright browser moves.
     *
     * @param tool   the tool
     * @param from   the release and revision the manifest pins
     * @param to     the release and revision to pin instead
     * @param digest the SHA-256 of the archive at an address
     * @return the rewritten manifest
     */
    ManifestRewrite moved(String tool, PlaywrightBrowser from, PlaywrightBrowser to, Function<URI, String> digest) {
        Map<String, String> renames = new LinkedHashMap<>(spellings(from.version(), to.version()));
        renames.put(from.revision(), to.revision());
        return this.moved(tool, renames, digest);
    }

    private ManifestRewrite moved(String tool, Map<String, String> renames, Function<URI, String> digest) {
        String renamed = joined(lines(this.text).map(line -> renamed(line, tool, renames)));
        Properties pins = pins(renamed);
        return new ManifestRewrite(
            joined(lines(renamed).map(line -> checked(line, tool, pins, digest)))
        );
    }

    private static String renamed(String line, String tool, Map<String, String> renames) {
        boolean named = pin(line, tool).filter(key -> !KEPT.contains(key)).isPresent();
        return named ? renames.entrySet().stream().reduce(
            line, (moved, spelling) -> moved.replace(spelling.getKey(), spelling.getValue()), (first, _) -> first
        ) : line;
    }

    private static String checked(String line, String tool, Properties pins, Function<URI, String> digest) {
        String key = line.substring(0, Math.max(line.indexOf('='), 0));
        boolean checksum = pin(line, tool).filter(SHA256::equals).isPresent();
        return checksum ? key + '=' + digest.apply(archive(pins, tool, key)) : line;
    }

    // The archive a checksum key names: the tool's base and archive for the platform the key is suffixed with.
    private static URI archive(Properties pins, String tool, String key) {
        String platform = key.substring(Math.min(key.length(), (tool + '.' + SHA256).length() + 1));
        return URI.create(value(pins, tool, "base", platform) + value(pins, tool, "archive", platform));
    }

    private static String value(Properties pins, String tool, String key, String platform) {
        return Optional.ofNullable(pins.getProperty(tool + '.' + key + '.' + platform))
            .or(() -> Optional.ofNullable(pins.getProperty(tool + '.' + key)))
            .orElseThrow(() -> new IllegalStateException("The toolchain manifest names no " + tool + '.' + key));
    }

    // The key of a manifest line about the tool without the tool's name or platform, such as base for jdk.base.
    private static Optional<String> pin(String line, String tool) {
        boolean about = line.startsWith(tool + '.') && line.contains("=");
        return Optional.of(line).filter(_ -> about)
            .map(pin -> pin.substring(tool.length() + 1, pin.indexOf('=')).split("\\.", 2)[0]);
    }

    // Each spelling of the release once, so a release whose spellings agree is not replaced again in its own result.
    private static Map<String, String> spellings(String from, String to) {
        Map<String, String> spellings = new LinkedHashMap<>();
        Stream.of("+", "%2B", "_").forEach(
            sign -> spellings.putIfAbsent(from.replace("+", sign), to.replace("+", sign))
        );
        return spellings;
    }

    private static Properties pins(String text) {
        Properties pins = new Properties();
        try {
            pins.load(new StringReader(text));
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not read the toolchain manifest", exception);
        }
        return pins;
    }

    private static Stream<String> lines(String text) {
        return text.lines();
    }

    private static String joined(Stream<String> lines) {
        return lines.collect(Collectors.joining("\n", "", "\n"));
    }
}

package eu.ciechanowiec.airness.maven.toolchain;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * The snapshot of the Ubuntu archive the dev container's Dockerfile takes its system packages from, and the version
 * of every package it pins from that snapshot.
 *
 * <p>The Dockerfile names the snapshot by its moment, and pins each package it installs from it on a line of its own,
 * as {@code name=version}. Moving the snapshot to a later moment moves every such pin to the highest version the
 * package indexes of that moment hold across the release, updates and security suites, compared as apt compares
 * them. The pins of the release pocket, which come before the snapshot is named, never change.
 */
final class SnapshotPins {

    /**
     * The address of the snapshot service of the Ubuntu archive.
     */
    static final String SERVICE = "https://snapshot.ubuntu.com/ubuntu/";

    private static final Pattern MOMENT = Pattern.compile(Pattern.quote(SERVICE) + "(\\d{8}T\\d{6}Z)/");
    private static final Pattern PIN = Pattern.compile("(?m)^(\\s+)([a-z0-9][a-z0-9+.-]+)=(\\S+)(\\s+\\\\)$");

    private final String head;
    private final String moment;
    private final String tail;

    /**
     * Reads a Dockerfile that names a snapshot.
     *
     * @param dockerfile the text of the Dockerfile
     * @throws IllegalStateException when the Dockerfile names no snapshot
     */
    SnapshotPins(String dockerfile) {
        Matcher named = MOMENT.matcher(dockerfile);
        if (!named.find()) {
            throw new IllegalStateException("The dev container's Dockerfile names no snapshot under " + SERVICE);
        }
        this.head = dockerfile.substring(0, named.start());
        this.moment = named.group(1);
        this.tail = dockerfile.substring(named.end());
    }

    /**
     * The packages the Dockerfile pins from the snapshot.
     *
     * @return their names
     */
    Set<String> packages() {
        return PIN.matcher(this.tail).results().map(pin -> pin.group(2)).collect(Collectors.toUnmodifiableSet());
    }

    /**
     * The Dockerfile moved to another snapshot, with every pin moved to the version the snapshot holds.
     *
     * @param later  the snapshot's moment, such as {@code 20261213T000000Z}
     * @param newest the highest version of each pinned package across the snapshot's indexes
     * @return the rewritten Dockerfile and every pin that moved
     * @throws IllegalStateException when the snapshot holds no version of a pinned package
     */
    RefreshedManifest moved(String later, Map<String, String> newest) {
        List<String> moves = new ArrayList<>();
        if (!later.equals(this.moment)) {
            moves.add("Ubuntu archive snapshot " + this.moment + " -> " + later);
        }
        String pinned = PIN.matcher(this.tail)
            .replaceAll(pin -> Matcher.quoteReplacement(moved(pin, later, newest, moves)));
        return new RefreshedManifest(this.head + SERVICE + later + '/' + pinned, moves);
    }

    private static String moved(MatchResult pin, String later, Map<String, String> newest, List<String> moves) {
        String name = pin.group(2);
        String version = Optional.ofNullable(newest.get(name)).orElseThrow(
            () -> new IllegalStateException("The snapshot " + later + " holds no version of " + name)
        );
        if (!version.equals(pin.group(3))) {
            moves.add(name + ' ' + pin.group(3) + " -> " + version);
        }
        return pin.group(1) + name + '=' + version + pin.group(4);
    }

    /**
     * Reads one package index of the archive into the highest versions it holds of the named packages, keeping a
     * version already read when it is higher.
     *
     * @param index  the index, uncompressed
     * @param wanted the packages whose versions are read
     * @param newest the highest versions read so far, which this adds to
     * @throws UncheckedIOException when the index cannot be read
     */
    static void read(InputStream index, Set<String> wanted, Map<String, String> newest) {
        try (BufferedReader lines = new BufferedReader(new InputStreamReader(index, StandardCharsets.UTF_8))) {
            lines.lines().forEach(new Stanzas(wanted, newest));
        } catch (IOException exception) {
            throw new UncheckedIOException("A package index of the Ubuntu archive cannot be read", exception);
        }
    }

    /**
     * Reads the lines of an index stanza by stanza, where a stanza names its package before its version.
     */
    private static final class Stanzas implements Consumer<String> {

        private static final String PACKAGE = "Package: ";
        private static final String VERSION = "Version: ";

        private final Set<String> wanted;
        private final Map<String, String> newest;
        // The package of the stanza being read when it is wanted, empty otherwise.
        private final AtomicReference<String> name;

        Stanzas(Set<String> wanted, Map<String, String> newest) {
            this.wanted = wanted;
            this.newest = newest;
            this.name = new AtomicReference<>("");
        }

        @Override
        public void accept(String line) {
            if (line.startsWith(PACKAGE)) {
                this.name.set(
                    Optional.of(line.substring(PACKAGE.length()).strip()).filter(this.wanted::contains).orElse("")
                );
                return;
            }
            if (line.startsWith(VERSION)) {
                this.version(line.substring(VERSION.length()).strip());
            }
        }

        private void version(String version) {
            String held = Objects.requireNonNullElse(this.name.get(), "");
            if (!held.isEmpty()) {
                this.newest.merge(
                    held, version, (known, read) -> DebianVersion.ORDER.compare(known, read) >= 0 ? known : read
                );
            }
        }
    }
}

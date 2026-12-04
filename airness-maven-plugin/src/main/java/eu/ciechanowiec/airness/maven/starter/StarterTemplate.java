package eu.ciechanowiec.airness.maven.starter;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

/**
 * A starter read off the plugin classpath, where airness-starters packs each one under
 * {@code airness/starters/<name>}, or the files every starter shares, packed once under
 * {@code airness/starters-shared}.
 *
 * <p>The classpath holds the starters jar when the plugin runs, and a classes directory when a build of this
 * repository tests the plugin before packaging, so a starter is opened as a directory of either. A jar opened
 * for it stays open until the starter is closed.
 */
final class StarterTemplate implements AutoCloseable {

    /**
     * The classpath directory every starter is packed under.
     */
    static final String LOCATION = "airness/starters/";

    /**
     * The classpath directory the files every starter shares are packed under, beside the starters rather than
     * among them, so no starter can be named after it.
     */
    static final String SHARED = "airness/starters-shared/";

    private static final String MARKER = "pom.xml" + StarterCopy.FIXTURE;
    private static final String ENTRY = "!/";
    private static final String JAR = "jar";

    private final Path root;
    private final Optional<FileSystem> archive;

    private StarterTemplate(Path root, Optional<FileSystem> archive) {
        this.root = root;
        this.archive = archive;
    }

    /**
     * Opens the starter of the given name.
     *
     * @param loader the class loader whose classpath holds the starters
     * @param name   the name of the starter, such as spring-boot
     * @return the starter, to be closed once it is written
     * @throws IOException when no starter has that name or its jar cannot be opened
     */
    static StarterTemplate open(ClassLoader loader, String name) throws IOException {
        URL marker = Optional.ofNullable(loader.getResource(LOCATION + name + "/" + MARKER))
            .orElseThrow(() -> new IOException("Airness has no starter named " + name));
        return located(marker, StarterTemplate::parent);
    }

    /**
     * Opens the files every starter shares, which airness:new writes into every application after its starter.
     *
     * @param loader the class loader whose classpath holds the starters
     * @return the shared files, to be closed once they are written
     * @throws IOException when the classpath holds no shared files or their jar cannot be opened
     */
    static StarterTemplate shared(ClassLoader loader) throws IOException {
        URL directory = Optional.ofNullable(loader.getResource(SHARED))
            .orElseThrow(() -> new IOException("Airness holds no files every starter shares under " + SHARED));
        return located(directory, Function.identity());
    }

    // Opens the directory a classpath address leads to, in the starters jar or in a classes directory. The
    // address is a file of the directory or the directory itself, which the given function turns into it.
    private static StarterTemplate located(URL resource, Function<Path, Path> directory) throws IOException {
        URI address = address(resource);
        if (!JAR.equals(address.getScheme())) {
            return new StarterTemplate(directory.apply(Path.of(address)), Optional.empty());
        }
        String raw = address.getRawSchemeSpecificPart();
        String decoded = address.getSchemeSpecificPart();
        Path jar = Path.of(URI.create(raw.substring(0, raw.indexOf(ENTRY))));
        FileSystem archive = FileSystems.newFileSystem(jar);
        Path entry = archive.getPath(decoded.substring(decoded.indexOf(ENTRY) + 1));
        return new StarterTemplate(directory.apply(entry), Optional.of(archive));
    }

    /**
     * Answers the directory of the starter.
     *
     * @return the directory, inside the jar when the starter was read from one
     */
    Path root() {
        return this.root;
    }

    @Override
    public void close() throws IOException {
        if (this.archive.isPresent()) {
            this.archive.get().close();
        }
    }

    private static URI address(URL resource) throws IOException {
        try {
            return resource.toURI();
        } catch (URISyntaxException exception) {
            throw new IOException("The starter at " + resource + " has no readable address", exception);
        }
    }

    private static Path parent(Path marker) {
        return Objects.requireNonNull(marker.getParent(), "a starter's pom lives in the starter's directory");
    }
}

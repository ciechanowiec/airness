package eu.ciechanowiec.airness.maven.starter;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * The directory an application is made in, and whether it was there before.
 *
 * <p>The goal refuses a directory that holds anything, so everything under it once the goal starts is the goal's
 * own. A failed attempt therefore removes what it wrote, and a second attempt with the same command finds the
 * directory as the first one did.
 *
 * @param path    the directory
 * @param existed whether it existed, empty, before the goal wrote into it
 */
record StarterDestination(Path path, boolean existed) {

    /**
     * Notes whether a directory exists before anything is written into it.
     *
     * @param path the directory, absent or empty
     * @return the destination
     */
    static StarterDestination of(Path path) {
        return new StarterDestination(path, Files.exists(path));
    }

    /**
     * Removes what the goal wrote: the directory itself when the goal made it, otherwise only what it holds.
     *
     * @throws IOException when an entry cannot be removed
     */
    void clear() throws IOException {
        for (Path entry : this.written()) {
            Files.delete(entry);
        }
    }

    // Every entry the goal wrote, deepest first, so a directory is removed after what it holds.
    private List<Path> written() throws IOException {
        if (!Files.exists(this.path)) {
            return List.of();
        }
        try (Stream<Path> walked = Files.walk(this.path)) {
            return walked.sorted(Comparator.reverseOrder())
                .filter(entry -> !this.existed || !entry.equals(this.path))
                .toList();
        }
    }
}

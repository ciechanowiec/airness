package eu.ciechanowiec.airness.maven;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;

/**
 * A directory the harness wrote and removes again with everything in it.
 */
@UtilityClass
public final class DirectoryTree {

    /**
     * Deletes a directory and what it holds. A symbolic link in it is deleted and never followed.
     *
     * @param directory the directory
     * @throws IOException when something in it cannot be deleted
     */
    public static void delete(Path directory) throws IOException {
        try (Stream<Path> paths = Files.walk(directory)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(path);
            }
        }
    }
}

package eu.ciechanowiec.airness.governance.self;

import eu.ciechanowiec.airness.governance.SelfModules;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import lombok.SneakyThrows;
import lombok.experimental.UtilityClass;

/**
 * Reads a file of this repository the way a self test compares one document with another.
 */
@UtilityClass
final class SelfFiles {

    /**
     * The text of a file of this repository.
     *
     * @param relative the file, relative to the repository root
     * @return its text
     */
    @SneakyThrows
    static String read(Path relative) {
        return Files.readString(SelfModules.repository().resolve(relative));
    }

    /**
     * The lines of a file of this repository.
     *
     * @param relative the file, relative to the repository root
     * @return its lines
     */
    @SneakyThrows
    static List<String> lines(Path relative) {
        return Files.readAllLines(SelfModules.repository().resolve(relative));
    }
}

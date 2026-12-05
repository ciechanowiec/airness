package eu.ciechanowiec.airness.governance.self;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import eu.ciechanowiec.airness.Justification;
import eu.ciechanowiec.airness.governance.SelfModules;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;

/**
 * The files every starter shares are copies of the files this repository holds at the same paths.
 *
 * <p>{@code airness:new} writes each file under {@code airness-starters/shared} into every application, with
 * its added {@code .fixture} suffix removed. A shared file such as the guideline-review agent skill belongs to a
 * tool that refreshes it in this repository, so a copy that differs from the original, or that lacks a file
 * the original directory gained, would hand every new application a stale version of it.
 */
@Justification(
    "A test of this repository itself, which reads it through the fixtures the root package shares with every area."
        + " It sits with the other self tests, so its only tie is that package."
)
@SuppressWarnings("ClassOnlyUsedInOnePackage")
class SharedStarterFilesTest {

    private static final String SHARED = "airness-starters/shared";
    private static final String FIXTURE = ".fixture";

    @Test
    void copiesEachSharedFileFromThisRepository() {
        Path repository = SelfModules.repository();
        Path shared = repository.resolve(SHARED);
        List<Path> stored = files(shared);
        assertAll(
            () -> assertFalse(stored.isEmpty(), "a check that read nothing proves nothing about the shared files"),
            () -> assertEquals(
                List.of(),
                stored.stream().filter(file -> !matches(file, repository.resolve(original(shared, file)))).toList(),
                "each shared file holds what this repository holds at its path, without the fixture suffix"
            )
        );
    }

    @Test
    void carriesEveryFileOfEachDirectoryItCopies() {
        Path repository = SelfModules.repository();
        Path shared = repository.resolve(SHARED);
        List<Path> copied = files(shared).stream()
            .map(file -> original(shared, file))
            .toList();
        // A file shared from the top of the repository stands alone, so only a directory below it is copied whole.
        List<Path> missing = copied.stream()
            .map(Path::getParent)
            .filter(Objects::nonNull)
            .distinct()
            .map(repository::resolve)
            .filter(Files::isDirectory)
            .flatMap(directory -> listed(directory).map(repository::relativize))
            .filter(path -> !copied.contains(path))
            .toList();
        assertEquals(List.of(), missing, "every file beside an original that is shared is shared too");
    }

    private static Path original(Path shared, Path stored) {
        String relative = shared.relativize(stored).toString();
        return Path.of(
            relative.endsWith(FIXTURE) ? relative.substring(0, relative.length() - FIXTURE.length()) : relative
        );
    }

    @SneakyThrows
    private static boolean matches(Path stored, Path original) {
        return stored.toString().endsWith(FIXTURE) && Files.isRegularFile(original)
            && Arrays.equals(Files.readAllBytes(stored), Files.readAllBytes(original));
    }

    @SneakyThrows
    private static List<Path> files(Path directory) {
        try (Stream<Path> walk = Files.walk(directory)) {
            return walk.filter(Files::isRegularFile).sorted().toList();
        }
    }

    @SneakyThrows
    private static Stream<Path> listed(Path directory) {
        try (Stream<Path> entries = Files.list(directory)) {
            return entries.filter(Files::isRegularFile).sorted().toList().stream();
        }
    }
}

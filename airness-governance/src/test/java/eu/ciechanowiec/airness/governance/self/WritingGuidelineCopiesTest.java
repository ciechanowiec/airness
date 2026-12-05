package eu.ciechanowiec.airness.governance.self;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.Justification;
import eu.ciechanowiec.airness.governance.Repository;
import eu.ciechanowiec.airness.governance.SelfModules;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;

/**
 * Every copy of the writing guideline in this repository is the guideline at the repository root.
 *
 * <p>The root {@code README-guideline-writing.adoc} is the authority. A starter carries a copy, so a rule the
 * root gains would otherwise never reach the applications {@code airness:new} makes from that starter.
 */
@Justification(
    "A test of this repository itself, which reads it through the fixtures the root package shares with every area."
        + " It sits with the other self tests, so its only tie is that package."
)
@SuppressWarnings("ClassOnlyUsedInOnePackage")
class WritingGuidelineCopiesTest {

    private static final String GUIDELINE = "README-guideline-writing.adoc";
    private static final Set<String> COPY_NAMES = Set.of(GUIDELINE, GUIDELINE + ".fixture");

    @Test
    void holdsEveryCopyEqualToTheRootGuideline() {
        Path repository = SelfModules.repository();
        Path root = repository.resolve(GUIDELINE);
        assertTrue(Files.isRegularFile(root), "the repository root holds the writing guideline");
        byte[] authority = bytes(root);
        List<Path> copies = Repository.trackedFiles(repository).stream()
            .filter(file -> COPY_NAMES.contains(String.valueOf(file.getFileName())))
            .filter(file -> !file.equals(root))
            .toList();
        assertAll(
            () -> assertFalse(copies.isEmpty(), "a check that read no copy proves nothing about the copies"),
            () -> assertEquals(
                List.of(),
                copies.stream().filter(copy -> !Arrays.equals(bytes(copy), authority)).toList(),
                "each copy of the writing guideline equals the root guideline byte for byte"
            )
        );
    }

    @SneakyThrows
    private static byte[] bytes(Path file) {
        return Files.readAllBytes(file);
    }
}

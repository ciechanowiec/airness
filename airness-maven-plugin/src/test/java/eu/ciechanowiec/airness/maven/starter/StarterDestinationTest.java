package eu.ciechanowiec.airness.maven.starter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A failed airness:new removes what it wrote, so the same command can run again.
 */
class StarterDestinationTest {

    @SneakyThrows
    private static void halfMade(Path destination) {
        Files.createDirectories(destination.resolve("src/main/java"));
        Files.writeString(destination.resolve("pom.xml"), "<project/>\n");
        Files.writeString(destination.resolve("src/main/java/App.java"), "class App {}\n");
    }

    @Test
    @SneakyThrows
    void removesADirectoryTheGoalMade(@TempDir Path root) {
        Path destination = root.resolve("shop");
        StarterDestination site = StarterDestination.of(destination);
        halfMade(destination);

        site.clear();

        assertFalse(Files.exists(destination));
    }

    @Test
    @SneakyThrows
    void emptiesADirectoryThatWasThereEmptyAndKeepsIt(@TempDir Path root) {
        Path destination = Files.createDirectories(root.resolve("shop"));
        StarterDestination site = StarterDestination.of(destination);
        halfMade(destination);

        site.clear();

        try (Stream<Path> left = Files.list(destination)) {
            assertEquals(List.of(), left.toList(), "the directory is as the goal found it");
        }
    }

    @Test
    @SneakyThrows
    void leavesWhatALinkPointsAt(@TempDir Path root) {
        Path outside = Files.writeString(root.resolve("outside.txt"), "kept\n");
        Path destination = root.resolve("shop");
        StarterDestination site = StarterDestination.of(destination);
        halfMade(destination);
        Files.createSymbolicLink(destination.resolve("linked.txt"), outside);

        site.clear();

        assertEquals("kept\n", Files.readString(outside), "a link is removed, never followed");
    }
}

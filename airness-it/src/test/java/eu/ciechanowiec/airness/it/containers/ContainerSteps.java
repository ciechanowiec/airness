package eu.ciechanowiec.airness.it.containers;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.Harness;
import java.io.BufferedReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import lombok.experimental.UtilityClass;

/**
 * Steps the container cases take beside building: asking which images the image gate tagged are left once a run of
 * it is over, reading the first file a build wrote under a directory, as {@code find ... | head -n 1} does, and
 * linking a worktree to a project.
 */
@UtilityClass
final class ContainerSteps {

    // A lane building images under the same prefix beside this one removes each once its gate ends, so an image
    // seen here counts as left behind only while it is still present this long after.
    private static final Duration LINGER = Duration.ofMinutes(10);

    /**
     * The images the image gate tagged that are still present, waiting while any is present for the daemon to
     * report image events, up to ten minutes, and asking again after each.
     *
     * @return the identifiers of the images left behind, empty when none is
     */
    @SneakyThrows
    static List<String> imagesLeft() {
        Instant deadline = Instant.now().plus(LINGER);
        Process events = new ProcessBuilder(
            "docker", "events", "--filter", "type=image", "--until", String.valueOf(deadline.getEpochSecond())
        ).redirectErrorStream(true).start();
        try (BufferedReader reader = events.inputReader(StandardCharsets.UTF_8)) {
            List<String> left = gateImages();
            Iterator<String> lines = reader.lines().iterator();
            while (!left.isEmpty() && lines.hasNext()) {
                lines.next();
                left = stillPresent(left);
            }
            return left.isEmpty() ? left : stillPresent(left);
        } finally {
            events.descendants().forEach(ProcessHandle::destroyForcibly);
            events.destroyForcibly();
        }
    }

    /**
     * The text of the first file, in path order, below a directory of the project whose name matches.
     *
     * @param consumer  the project
     * @param directory the directory, relative to the project root
     * @param name      a regular expression the whole file name matches
     * @return its text, or nothing when the directory holds no such file
     */
    @SneakyThrows
    static Optional<String> firstFile(Consumer consumer, String directory, String name) {
        Path root = consumer.directory().resolve(directory);
        if (!Files.isDirectory(root)) {
            return Optional.empty();
        }
        Pattern compiled = Pattern.compile(name);
        try (Stream<Path> paths = Files.walk(root)) {
            Optional<Path> found = paths.filter(Files::isRegularFile)
                .filter(path -> compiled.matcher(path.getFileName().toString()).matches()).sorted().findFirst();
            return found.isPresent() ? Optional.of(Files.readString(found.orElseThrow())) : Optional.empty();
        }
    }

    /**
     * A worktree linked to a project, detached at its checked-out commit, as {@code git worktree add --detach} makes
     * one, which keeps its history in the project it is linked to.
     *
     * @param main the project the worktree is linked to
     * @param name the name of the worktree's directory, unique within the run
     * @return the worktree
     */
    static Consumer linkedWorktree(Consumer main, String name) {
        Consumer worktree = Consumer.empty(name);
        main.git("worktree", "add", "--quiet", "--detach", worktree.directory().toString());
        return worktree;
    }

    private static List<String> gateImages() {
        Execution listed = Execution.run(
            "gate_images", Harness.scratch(), Map.of(),
            List.of("docker", "images", "--quiet", "--filter", "reference=airness-image-*")
        );
        return listed.status() == 0 ? listed.lines().stream().filter(line -> !line.isBlank()).toList() : List.of();
    }

    private static List<String> stillPresent(List<String> images) {
        List<String> present = gateImages();
        return images.stream().filter(present::contains).toList();
    }
}

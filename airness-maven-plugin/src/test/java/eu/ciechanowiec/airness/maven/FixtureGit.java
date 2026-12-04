package eu.ciechanowiec.airness.maven;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import lombok.experimental.UtilityClass;

/**
 * Runs git in a fixture repository and fails the test when git fails, with git's own error output left in the
 * test's log.
 */
@UtilityClass
public final class FixtureGit {

    @SneakyThrows
    public static void run(Path root, String... arguments) {
        List<String> command = Stream.concat(Stream.of("git", "-C", root.toString()), Stream.of(arguments)).toList();
        ProcessBuilder builder = new ProcessBuilder(command)
            .redirectOutput(ProcessBuilder.Redirect.DISCARD)
            .redirectError(ProcessBuilder.Redirect.INHERIT);
        assertEquals(0, builder.start().waitFor(), () -> String.join(" ", command));
    }
}

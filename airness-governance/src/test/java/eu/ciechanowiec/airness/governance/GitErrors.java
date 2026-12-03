package eu.ciechanowiec.airness.governance;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import lombok.experimental.UtilityClass;

/**
 * Reads what git writes to its standard error for a command, in the language of the machine running the test, so a
 * test can expect git's own words without knowing them.
 */
@UtilityClass
final class GitErrors {

    @SneakyThrows
    static String of(Path directory, List<String> arguments) {
        List<String> command = Stream.concat(Stream.of("git"), arguments.stream()).toList();
        Process process = new ProcessBuilder(command).directory(directory.toFile())
            .redirectOutput(ProcessBuilder.Redirect.INHERIT).start();
        try (InputStream error = process.getErrorStream()) {
            String text = new String(error.readAllBytes(), StandardCharsets.UTF_8).strip();
            process.waitFor();
            return text;
        }
    }
}

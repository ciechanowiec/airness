package eu.ciechanowiec.airness.maven.toolchain;

import eu.ciechanowiec.airness.governance.ProcessErrorTail;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import lombok.experimental.UtilityClass;

/**
 * Runs a command that prints a few words, such as a tool asked for its release, and gives what it printed.
 *
 * <p>A command that cannot start, fails or outlasts its limit gives no output, and gives instead what it or the
 * attempt to start it said, so the build names why a tool did not answer. The limit matters for Docker, whose
 * client waits as long as a stuck daemon does. The output is read once the command has ended, which a command
 * that prints a few words never blocks.
 */
@UtilityClass
final class CommandOutput {

    /**
     * Runs the command and gives its standard output, without the whitespace around it.
     *
     * @param command the command
     * @param limit   how long the command may run
     * @return the output as the release, or why there is none
     */
    static ToolAnswer of(List<String> command, Duration limit) {
        ProcessBuilder builder = new ProcessBuilder(command);
        try (ProcessErrorTail error = ProcessErrorTail.of(builder)) {
            return ended(builder.start(), limit, error);
        } catch (IOException exception) {
            return ToolAnswer.silent(String.valueOf(exception.getMessage()));
        }
    }

    private static ToolAnswer ended(Process process, Duration limit, ProcessErrorTail error) throws IOException {
        try {
            boolean ended = process.waitFor(limit);
            if (!ended) {
                process.destroyForcibly();
            }
            return ended ? answer(process, error)
                : ToolAnswer.silent("it did not answer within " + limit.toSeconds() + " seconds");
        } catch (InterruptedException exception) {
            process.destroyForcibly();
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while waiting for a tool to name its release", exception);
        }
    }

    private static ToolAnswer answer(Process process, ProcessErrorTail error) throws IOException {
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).strip();
        return process.exitValue() == 0 ? ToolAnswer.named(output) : ToolAnswer.silent(error.text());
    }
}

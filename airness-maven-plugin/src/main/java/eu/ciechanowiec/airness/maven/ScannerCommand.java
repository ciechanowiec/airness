package eu.ciechanowiec.airness.maven;

import eu.ciechanowiec.airness.governance.ProcessErrorTail;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import lombok.experimental.UtilityClass;

/**
 * Bounded host-side Docker operations. credentials remain with the host Docker client.
 */
@UtilityClass
final class ScannerCommand {

    private static final Duration TIMEOUT = Duration.ofMinutes(20);

    static void run(List<String> command, Path output) throws IOException {
        int exit = execute(command, output);
        if (exit != 0) {
            throw new IOException("Docker operation failed with exit " + exit + "; see " + output);
        }
    }

    static int execute(List<String> command, Path output) throws IOException {
        Process process = new ProcessBuilder(command)
            .redirectOutput(output.toFile())
            .redirectError(output.resolveSibling(output.getFileName() + ".log").toFile())
            .start();
        return await(process, output, TIMEOUT);
    }

    /**
     * Runs a host command with the given file as its standard input.
     *
     * @param command the command
     * @param input   the file fed to its standard input
     * @param output  where its standard output goes, with its standard error beside it
     * @return the exit code
     * @throws IOException when the command cannot start, times out or is interrupted
     */
    static int executeWithInput(List<String> command, Path input, Path output) throws IOException {
        Process process = new ProcessBuilder(command)
            .redirectInput(input.toFile())
            .redirectOutput(output.toFile())
            .redirectError(output.resolveSibling(output.getFileName() + ".log").toFile())
            .start();
        return await(process, output, TIMEOUT);
    }

    /**
     * Runs a host command from the given directory.
     *
     * @param command   the command
     * @param directory the working directory
     * @param output    where its standard output goes, with its standard error beside it
     * @return the exit code
     * @throws IOException when the command cannot start, times out or is interrupted
     */
    static int executeIn(List<String> command, Path directory, Path output) throws IOException {
        Process process = new ProcessBuilder(command)
            .directory(directory.toFile())
            .redirectOutput(output.toFile())
            .redirectError(output.resolveSibling(output.getFileName() + ".log").toFile())
            .start();
        return await(process, output, TIMEOUT);
    }

    /**
     * Runs a host command whose standard output nobody reads, and gives up on it after the given limit.
     *
     * <p>A Docker daemon can accept the client's connection and never answer, as a Docker Desktop or Colima
     * virtual machine does while it is stuck starting. Without a limit such a command would hold the build
     * until the CI job's own limit ended it with no cause named. The command's error output is kept, because
     * when it fails that output says why.
     *
     * @param command the command, whose standard output is discarded
     * @param limit   how long the command may run
     * @return how the command ended
     * @throws IOException      when the command cannot start or is interrupted
     * @throws TimeoutException when the command did not finish within the limit, after it was stopped
     */
    static Ended quiet(List<String> command, Duration limit) throws IOException, TimeoutException {
        ProcessBuilder builder = new ProcessBuilder(command)
            .redirectInput(ProcessBuilder.Redirect.INHERIT)
            .redirectOutput(ProcessBuilder.Redirect.DISCARD);
        try (ProcessErrorTail error = ProcessErrorTail.of(builder)) {
            Process process = builder.start();
            return new Ended(awaitQuiet(process, command, limit), error);
        }
    }

    private static int awaitQuiet(
        Process process, List<String> command, Duration limit
    ) throws IOException, TimeoutException {
        try {
            if (!process.waitFor(limit)) {
                process.destroyForcibly();
                throw new TimeoutException(
                    String.join(" ", command) + " did not finish within " + limit.toSeconds() + " seconds"
                );
            }
            return process.exitValue();
        } catch (InterruptedException exception) {
            process.destroyForcibly();
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while waiting for " + command.getFirst(), exception);
        }
    }

    static int await(Process process, Path output, Duration timeout) throws IOException {
        try {
            if (!process.waitFor(Duration.of(timeout.toMillis(), TimeUnit.MILLISECONDS.toChronoUnit()))) {
                process.destroyForcibly();
                throw new IOException("Docker operation timed out; see " + output);
            }
            return process.exitValue();
        } catch (InterruptedException exception) {
            process.destroyForcibly();
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted Docker operation; see " + output, exception);
        }
    }

    /**
     * How a quiet command ended.
     *
     * @param exit  the exit code
     * @param error the end of the command's error output after a non-zero exit, otherwise empty
     */
    record Ended(int exit, String error) {

        private Ended(int exit, ProcessErrorTail error) {
            this(exit, exit == 0 ? "" : error.text());
        }

        /**
         * A failure message followed by what the command reported, when it reported anything.
         *
         * @param message the failure as the build describes it
         * @return the message, and on a line of its own the command's error output
         */
        String explained(String message) {
            return this.error.isEmpty() ? message : message + System.lineSeparator() + "It reported: " + this.error;
        }
    }
}

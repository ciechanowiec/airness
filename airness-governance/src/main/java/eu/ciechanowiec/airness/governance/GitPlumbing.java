package eu.ciechanowiec.airness.governance;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;

/**
 * Runs {@code git} commands in a directory and returns their standard output as text. The governance checks lean
 * on this to read the commit history, the tracked file set, and per-commit diffs of a project without pulling in
 * a third-party git library, and change nothing in it. Standard error goes to a file rather
 * than a pipe, so a chatty command cannot deadlock on it, and its end explains a failure, because git's own
 * reason, such as a repository owned by another user or a stale index lock, is what the reader can act on.
 */
@UtilityClass
public final class GitPlumbing {

    /**
     * Runs a git command against a repository and returns what it printed.
     *
     * @param repository the repository the command reads
     * @param arguments  the arguments that follow {@code git}
     * @return the standard output of the command
     * @throws IllegalStateException when the command exits with a code other than zero, naming git's own reason
     */
    public static String run(Path repository, List<String> arguments) {
        GitOutcome outcome = outcome(repository, arguments);
        if (outcome.exit() != 0) {
            throw new IllegalStateException(
                "git " + arguments + " exited with code " + outcome.exit() + outcome.explanation()
            );
        }
        return outcome.output();
    }

    /**
     * Runs a command whose failure is one of its answers rather than a fault.
     *
     * <p>Asking git whether something exists is the case this serves. Git answers no by exiting non-zero,
     * which {@link #run} raises, so a caller that wants the answer rather than the exception has to be
     * able to say so. Every other failure of such a command is indistinguishable from the no, which is why
     * this stays for questions whose wrong answer costs a caller nothing.
     *
     * @param repository the working tree to run in
     * @param arguments  the git arguments, without the command name
     * @return the standard output, or nothing when git exited non-zero
     */
    public static Optional<String> attempt(Path repository, Collection<String> arguments) {
        GitOutcome outcome = outcome(repository, arguments);
        return outcome.exit() == 0 ? Optional.of(outcome.output()) : Optional.empty();
    }

    /**
     * Runs a command and returns how it ended, for a caller that reports a failure in its own words and needs
     * git's reason to do so.
     *
     * @param repository the working tree to run in
     * @param arguments  the git arguments, without the command name
     * @return the exit code, the standard output, and the end of the standard error when the exit is non-zero
     */
    static GitOutcome outcome(Path repository, Collection<String> arguments) {
        if (Thread.currentThread().isInterrupted()) {
            throw new IllegalStateException("Interrupted before starting git");
        }
        List<String> command = Stream.concat(Stream.of("git"), arguments.stream()).toList();
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(repository.toFile());
        try (ProcessErrorTail error = ProcessErrorTail.of(builder)) {
            Process process = start(builder, arguments);
            String output = read(process);
            int exit = await(process);
            return new GitOutcome(exit, output, exit == 0 ? "" : error.text());
        }
    }

    private static Process start(ProcessBuilder builder, Collection<String> arguments) {
        try {
            return builder.start();
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not start git " + arguments, exception);
        }
    }

    private static String read(Process process) {
        try (InputStream stream = process.getInputStream()) {
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not read git output", exception);
        }
    }

    private static int await(Process process) {
        try {
            return process.waitFor();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for git", exception);
        }
    }
}

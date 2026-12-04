package eu.ciechanowiec.airness.maven.starter;

import eu.ciechanowiec.airness.governance.ProcessErrorTail;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;

/**
 * What making an application needs from the machine, asked before anything is written.
 *
 * <p>The goal ends by committing what it made, and for a SNAPSHOT harness it serves the npm packages from a
 * registry that runs on {@code python3}. Either missing failed the goal after the slow install, and left a directory
 * that a second attempt refused as not empty. Git answers whether it knows an author and a committer with
 * {@code git var}, which applies the same rule as the commit, so a machine without an identity, such as a fresh
 * container, is told before the first file is written.
 */
@UtilityClass
final class StarterPreflight {

    private static final Duration LIMIT = Duration.ofMinutes(1);

    /**
     * Every reason the machine cannot make an application.
     *
     * @param snapshot whether the harness is a SNAPSHOT, which serves its npm packages from a local registry
     * @param refusal  why a command fails, or nothing when it succeeds
     * @return the reasons, each with its remedy, or none
     */
    static List<String> problems(boolean snapshot, Function<List<String>, Optional<String>> refusal) {
        Stream<String> author = refusal.apply(List.of("git", "var", "GIT_AUTHOR_IDENT")).stream().map(
            reason -> "Git knows no author for the commit airness:new ends with: " + reason + ". Set user.name and"
                + " user.email with git config --global, or GIT_AUTHOR_NAME and GIT_AUTHOR_EMAIL."
        );
        Stream<String> committer = refusal.apply(List.of("git", "var", "GIT_COMMITTER_IDENT")).stream().map(
            reason -> "Git knows no committer for the commit airness:new ends with: " + reason + ". Set user.name"
                + " and user.email with git config --global, or GIT_COMMITTER_NAME and GIT_COMMITTER_EMAIL."
        );
        Stream<String> python = snapshot ? refusal.apply(List.of("python3", "--version")).stream().map(
            reason -> "A SNAPSHOT harness serves its npm packages to the first install from a local registry that"
                + " runs on python3, which did not run: " + reason + ". Install Python 3, or make the application"
                + " with a released harness."
        ) : Stream.empty();
        return Stream.of(author, committer, python).flatMap(stream -> stream).toList();
    }

    /**
     * Why a command fails in a directory: what it wrote to its error output, or how it ended when it wrote nothing.
     *
     * @param directory the directory to run it in
     * @param command   the command
     * @return the reason, or nothing when the command succeeds
     */
    static Optional<String> refusal(Path directory, List<String> command) {
        return refusal(directory, command, LIMIT);
    }

    /**
     * Why a command fails in a directory, given no longer than a limit to answer.
     *
     * @param directory the directory to run it in
     * @param command   the command
     * @param limit     how long the command may run
     * @return the reason, or nothing when the command succeeds
     */
    static Optional<String> refusal(Path directory, List<String> command, Duration limit) {
        ProcessBuilder builder = new ProcessBuilder(command).directory(directory.toFile())
            .redirectOutput(ProcessBuilder.Redirect.DISCARD);
        String named = String.join(" ", command);
        try (ProcessErrorTail error = ProcessErrorTail.of(builder)) {
            return ended(builder.start(), named, limit, error);
        } catch (IOException exception) {
            return Optional.of(named + " could not start: " + exception.getMessage());
        }
    }

    private static Optional<String> ended(Process process, String named, Duration limit, ProcessErrorTail error) {
        try {
            return process.waitFor(limit) ? failure(process.exitValue(), named, error) : stopped(process, named, limit);
        } catch (InterruptedException _) {
            Thread.currentThread().interrupt();
            process.destroyForcibly();
            return Optional.of("interrupted while running " + named);
        }
    }

    // What the command wrote to its error output, or how it ended when it wrote nothing, after a non-zero exit.
    private static Optional<String> failure(int exit, String named, ProcessErrorTail error) {
        String reason = error.text().isEmpty() ? named + " exited with " + exit : error.text();
        return Optional.of(reason).filter(_ -> exit != 0);
    }

    private static Optional<String> stopped(Process process, String named, Duration limit) {
        process.destroyForcibly();
        return Optional.of(named + " did not finish within " + limit.toMillis() + " ms");
    }
}

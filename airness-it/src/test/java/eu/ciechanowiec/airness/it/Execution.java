package eu.ciechanowiec.airness.it;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import lombok.SneakyThrows;

/**
 * One finished process a consumer case started, with its exit status and everything it printed.
 *
 * <p>Its log is read line by line, as {@code grep -E} reads one: a pattern matches a line when it is found in it.
 *
 * @param id     the name its log is written under
 * @param status its exit status
 * @param lines  the lines it printed, standard error merged into standard output
 */
record Execution(String id, int status, List<String> lines) {

    // A log short enough is printed whole. A longer one is printed by its start, which names the command and what
    // was set up, and its end, where Maven names the goal that failed and why.
    private static final int WHOLE = 220;
    private static final int HEAD = 60;
    private static final int TAIL = 160;

    Execution {
        lines = List.copyOf(lines);
    }

    /**
     * Runs a process to its end and writes its log under the run's execution logs. A wait the test timeout
     * interrupts destroys the process and every process it started, so no build outlives the case.
     *
     * @param id          the name its log is written under
     * @param directory   the directory it runs in
     * @param environment variables set beside the inherited ones
     * @param command     the command and its arguments
     * @return the finished execution
     */
    @SneakyThrows
    static Execution run(String id, Path directory, Map<String, String> environment, List<String> command) {
        Path log = Harness.executionLogs().resolve(id + ".log");
        ProcessBuilder builder = new ProcessBuilder(command).directory(directory.toFile()).redirectErrorStream(true)
            .redirectOutput(log.toFile());
        builder.environment().putAll(environment);
        Process process = builder.start();
        try {
            int status = process.waitFor();
            return new Execution(id, status, Files.readAllLines(log));
        } catch (InterruptedException exception) {
            process.descendants().forEach(ProcessHandle::destroyForcibly);
            process.destroyForcibly();
            Thread.currentThread().interrupt();
            throw exception;
        }
    }

    /**
     * Runs a process a case cannot go on without, and fails the case with its log when it fails.
     *
     * @param id        the name its log is written under
     * @param directory the directory it runs in
     * @param command   the command and its arguments
     * @throws IOException when the process fails
     */
    static void require(String id, Path directory, List<String> command) throws IOException {
        Execution execution = run(id, directory, Map.of(), command);
        if (execution.status() != 0) {
            throw new IOException("setup " + id + " failed in " + directory + System.lineSeparator() + execution);
        }
    }

    /**
     * Whether any line of the log matches.
     *
     * @param pattern a regular expression found within one line
     * @return whether a line matches
     */
    boolean matches(String pattern) {
        return count(pattern) > 0;
    }

    /**
     * How many lines of the log match.
     *
     * @param pattern a regular expression found within one line
     * @return the number of matching lines
     */
    long count(String pattern) {
        Pattern compiled = Pattern.compile(pattern);
        return this.lines.stream().filter(line -> compiled.matcher(line).find()).count();
    }

    /**
     * Names the execution and its status and prints its log, or the start and the end of a long one, which is what a
     * failed assertion shows.
     *
     * @return the description
     */
    @Override
    public String toString() {
        String heading = "execution " + this.id + " exited " + this.status;
        List<String> shown = this.lines.size() <= WHOLE ? this.lines : Stream.of(
            this.lines.subList(0, HEAD),
            List.of("  [... " + (this.lines.size() - HEAD - TAIL) + " lines left out ...]"),
            this.lines.subList(this.lines.size() - TAIL, this.lines.size())
        ).flatMap(List::stream).toList();
        return Stream.concat(Stream.of(heading), shown.stream())
            .reduce((first, second) -> first + System.lineSeparator() + second).orElseThrow();
    }
}

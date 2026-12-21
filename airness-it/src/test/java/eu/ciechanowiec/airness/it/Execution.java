package eu.ciechanowiec.airness.it;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.locks.ReentrantLock;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import lombok.SneakyThrows;

/**
 * One finished process a consumer case started, with its exit status and everything it printed.
 *
 * <p>Its log is read line by line, as {@code grep -E} reads one: a pattern matches a line when it is found in it.
 *
 * @param id       the name its log is written under
 * @param status   its exit status
 * @param lines    the lines it printed, standard error merged into standard output
 * @param findings the findings the analyzers reported during a Maven build, unreadable for any other process
 */
public record Execution(String id, int status, List<String> lines, Findings findings) {

    // A log short enough is printed whole. A longer one is printed by its start, which names the command and what
    // was set up, and its end, where Maven names the goal that failed and why.
    private static final int WHOLE = 220;
    private static final int HEAD = 60;
    private static final int TAIL = 160;
    private static final ReentrantLock EXCLUSIVE = new ReentrantLock(true);

    public Execution {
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
    public static Execution run(String id, Path directory, Map<String, String> environment, List<String> command) {
        if (!exclusive(command)) {
            return finished(id, directory, environment, command);
        }
        EXCLUSIVE.lockInterruptibly();
        try {
            return finished(id, directory, environment, command);
        } finally {
            EXCLUSIVE.unlock();
        }
    }

    // An Extended or Qodana build holds the Dependency-Check database under ~/.cache/airness and the memory one Qodana
    // container wants, so the domains the suite runs side by side take turns at them.
    private static boolean exclusive(List<String> command) {
        return command.stream().anyMatch(Execution::holdsTheExclusiveResources);
    }

    private static boolean holdsTheExclusiveResources(String argument) {
        boolean qodana = argument.startsWith("airness:qodana");
        boolean extended = argument.startsWith("-P")
            && Arrays.asList(argument.substring(2).split(",")).contains("extended");
        return qodana || extended;
    }

    private static Execution finished(
        String id, Path directory, Map<String, String> environment, List<String> command
    ) throws IOException, InterruptedException {
        Path log = Harness.executionLogs().resolve(id + ".log");
        ProcessBuilder builder = new ProcessBuilder(command).directory(directory.toFile()).redirectErrorStream(true)
            .redirectOutput(log.toFile());
        builder.environment().putAll(environment);
        Process process = builder.start();
        try {
            int status = process.waitFor();
            return new Execution(id, status, Files.readAllLines(log), Findings.NONE);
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
    public static void require(String id, Path directory, List<String> command) throws IOException {
        Execution execution = run(id, directory, Map.of(), command);
        if (execution.status() != 0) {
            throw new IOException("setup " + id + " failed in " + directory + System.lineSeparator() + execution);
        }
    }

    /**
     * The same execution with the findings its build reported.
     *
     * @param collected the findings
     * @return the execution
     */
    Execution withFindings(Findings collected) {
        return new Execution(this.id, this.status, this.lines, collected);
    }

    /**
     * Whether a line matching one pattern comes before the first line matching another, both present.
     *
     * @param earlier a regular expression found within the earlier line
     * @param later   a regular expression found within the later line
     * @return whether both match and the earlier comes first
     */
    public boolean before(String earlier, String later) {
        int first = this.firstLine(earlier);
        int second = this.firstLine(later);
        return first >= 0 && second >= 0 && first < second;
    }

    /**
     * Whether any line of the log matches.
     *
     * @param pattern a regular expression found within one line
     * @return whether a line matches
     */
    public boolean matches(String pattern) {
        return count(pattern) > 0;
    }

    /**
     * How many lines of the log match.
     *
     * @param pattern a regular expression found within one line
     * @return the number of matching lines
     */
    public long count(String pattern) {
        Pattern compiled = Pattern.compile(pattern);
        return this.lines.stream().filter(line -> compiled.matcher(line).find()).count();
    }

    private int firstLine(String pattern) {
        Pattern compiled = Pattern.compile(pattern);
        return IntStream.range(0, this.lines.size()).filter(index -> compiled.matcher(this.lines.get(index)).find())
            .findFirst().orElse(-1);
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

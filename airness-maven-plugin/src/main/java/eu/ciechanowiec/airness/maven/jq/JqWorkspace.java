package eu.ciechanowiec.airness.maven.jq;

import eu.ciechanowiec.airness.maven.DirectoryTree;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * A copy of the jq files of a repository, in which jq compiles and tests them and a function can be broken without
 * touching the working tree.
 *
 * <p>jq runs with an environment of its own, so no variable, time zone or {@code ~/.jq} file of the machine decides a
 * verdict.
 */
final class JqWorkspace implements AutoCloseable {

    private static final Pattern SUMMARY = Pattern.compile("(?m)^\\d+ of (?<total>\\d+) tests passed");
    private static final Pattern PREFIX = Pattern.compile("^(?:jq: error: |\\*\\*\\* )++");
    private static final String PATH = "PATH";

    private final Path directory;
    private final JqFiles files;
    private final List<String> search;
    private final Duration limit;

    private JqWorkspace(Path directory, JqFiles files, Duration limit) {
        this.directory = directory;
        this.files = files;
        this.limit = limit;
        this.search = files.searched().stream()
            .flatMap(searched -> Stream.of("-L", directory.resolve(searched).toString())).toList();
    }

    /**
     * Copies the files into a new temporary directory.
     *
     * @param files the files
     * @param limit how long jq may run before it counts as one that never ends
     * @return the copy, which the caller closes
     */
    static JqWorkspace of(JqFiles files, Duration limit) {
        try {
            JqWorkspace workspace = new JqWorkspace(
                Files.createTempDirectory("airness-jq-").toRealPath(), files, limit
            );
            Stream.of(files.modules(), files.tests(), files.data()).flatMap(List::stream).forEach(workspace::restore);
            return workspace;
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not create a directory for the jq files", exception);
        }
    }

    /**
     * Compiles a module.
     *
     * @param module the module
     * @return what jq rejects in it, empty when it compiles
     */
    List<String> compile(Path module) {
        Run run = this.run("--null-input", "include \"" + JqFiles.name(module) + "\"; empty");
        return run.succeeded() ? List.of() : this.problems(module, run);
    }

    /**
     * Runs a test file.
     *
     * @param test the test file
     * @return the tests that fail, or that it holds none, empty when every test passes
     */
    List<String> test(Path test) {
        Run run = this.run("--run-tests", this.copy(test).toString());
        if (!run.succeeded()) {
            return this.problems(test, run);
        }
        Matcher summary = SUMMARY.matcher(run.output());
        boolean tested = summary.find() && Integer.parseInt(summary.group("total")) > 0;
        return tested ? List.of() : List.of(this.files.relative(test) + ": holds no test");
    }

    /**
     * Whether a test fails once a module holds another text, which it holds no longer afterwards.
     *
     * @param module the module
     * @param broken the text it holds meanwhile
     * @param tests  the test files, asked in this order up to the first that fails
     * @return whether one fails
     */
    boolean fails(Path module, String broken, Collection<Path> tests) {
        try {
            Files.writeString(this.copy(module), broken);
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not rewrite the copy of " + module, exception);
        }
        boolean fails = tests.stream().anyMatch(test -> !this.test(test).isEmpty());
        this.restore(module);
        return fails;
    }

    @Override
    public void close() {
        try {
            DirectoryTree.delete(this.directory);
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not delete " + this.directory, exception);
        }
    }

    private Path copy(Path file) {
        return this.directory.resolve(this.files.relative(file));
    }

    private void restore(Path file) {
        Path copy = this.copy(file);
        try {
            Files.createDirectories(copy.getParent());
            Files.copy(file, copy, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not copy " + file, exception);
        }
    }

    // The lines that name a problem, or the whole output when jq ended without naming one.
    private List<String> problems(Path file, Run run) {
        String output = run.output().replace(this.directory + "/", "");
        List<String> named = output.lines().filter(line -> PREFIX.matcher(line).find()).toList();
        return (named.isEmpty() ? List.of(output) : named).stream()
            .map(problem -> this.files.relative(file) + ": " + PREFIX.matcher(problem).replaceFirst("").strip())
            .toList();
    }

    private Run run(String... arguments) {
        List<String> command = Stream.of(Stream.of("jq"), this.search.stream(), Stream.of(arguments))
            .flatMap(words -> words).toList();
        Path output = this.directory.resolve("airness-output.txt");
        ProcessBuilder builder = new ProcessBuilder(command).directory(this.directory.toFile())
            .redirectErrorStream(true).redirectOutput(output.toFile());
        Map<String, String> environment = builder.environment();
        String path = Optional.ofNullable(environment.get(PATH)).orElse("");
        environment.clear();
        environment.putAll(Map.of(PATH, path, "HOME", this.directory.toString(), "TZ", "UTC", "LANG", "C.UTF-8"));
        try {
            Process process = builder.start();
            return this.ended(process)
                ? new Run(process.exitValue() == 0, read(output))
                : new Run(false, "jq did not end within " + this.limit.toSeconds() + " seconds");
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not run jq", exception);
        }
    }

    // jq cuts a long line of a test file at a byte, so what it prints can end inside a character.
    private static String read(Path output) throws IOException {
        try (InputStream stream = Files.newInputStream(output)) {
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private boolean ended(Process process) {
        try {
            boolean ended = process.waitFor(this.limit);
            if (!ended) {
                process.destroyForcibly().waitFor();
            }
            return ended;
        } catch (InterruptedException exception) {
            process.destroyForcibly();
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for jq", exception);
        }
    }

    /**
     * How one run of jq ended.
     *
     * @param succeeded whether it exited with zero
     * @param output    what it printed on both outputs
     */
    private record Run(boolean succeeded, String output) {
    }
}

package eu.ciechanowiec.airness.it;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import lombok.SneakyThrows;

/**
 * An isolated consumer project in the run's scratch directory, outside this clone, built with the harness this build
 * installed.
 *
 * <p>Every text it writes has each {@code @AIRNESS_VERSION@} replaced by the version of the harness under test, so a
 * fixture names the parent it inherits without spelling a version.
 */
final class Consumer {

    private static final String VERSION = "@AIRNESS_VERSION@";

    private final Path directory;

    private Consumer(Path directory) {
        this.directory = directory;
    }

    /**
     * A fresh copy of the consumer template.
     *
     * @param name the name of its directory, unique within the run
     * @return the copy
     */
    static Consumer copy(String name) {
        return empty(name).copyFrom(ConsumerTemplate.directory(), ".");
    }

    /**
     * An empty directory, for a fixture a case writes from nothing.
     *
     * @param name the name of its directory, unique within the run
     * @return the project
     */
    @SneakyThrows
    static Consumer empty(String name) {
        return new Consumer(Files.createDirectories(Harness.scratch().resolve(name)));
    }

    /**
     * Its root directory.
     *
     * @return the directory
     */
    Path directory() {
        return this.directory;
    }

    /**
     * Writes a file of the project, with any directory it needs.
     *
     * @param relative the file, relative to the project root
     * @param content  its text
     * @return this project
     */
    @SneakyThrows
    Consumer write(String relative, String content) {
        Path file = this.directory.resolve(relative);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content.replace(VERSION, Harness.version()));
        return this;
    }

    /**
     * Copies a file or a directory's content into the project, such as a fixture under {@code airness-it/fixtures},
     * keeping the files as they are.
     *
     * @param source   the file or directory
     * @param relative where it goes, relative to the project root; a directory's content goes into it
     * @return this project
     */
    @SneakyThrows
    Consumer copyFrom(Path source, String relative) {
        Path target = this.directory.resolve(relative).normalize();
        try (Stream<Path> paths = Files.walk(source)) {
            for (Path each : paths.toList()) {
                Path copied = target.resolve(source.relativize(each).toString());
                if (Files.isDirectory(each)) {
                    Files.createDirectories(copied);
                } else {
                    Files.createDirectories(copied.getParent());
                    Files.copy(each, copied, StandardCopyOption.COPY_ATTRIBUTES, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
        return this;
    }

    /**
     * Replaces each {@code @AIRNESS_VERSION@} of a copied file with the version of the harness under test.
     *
     * @param relative the file, relative to the project root
     * @return this project
     */
    Consumer version(String relative) {
        return this.edit(relative, UnaryOperator.identity());
    }

    /**
     * Rewrites a file of the project.
     *
     * @param relative the file, relative to the project root
     * @param change   what becomes of its text
     * @return this project
     */
    Consumer edit(String relative, UnaryOperator<String> change) {
        String text = this.read(relative)
            .orElseThrow(() -> new IllegalStateException(relative + " does not exist in " + this.directory));
        return this.write(relative, change.apply(text));
    }

    /**
     * Reads a file of the project.
     *
     * @param relative the file, relative to the project root
     * @return its text, or nothing when it does not exist
     */
    @SneakyThrows
    Optional<String> read(String relative) {
        Path file = this.directory.resolve(relative);
        return Files.isRegularFile(file) ? Optional.of(Files.readString(file)) : Optional.empty();
    }

    /**
     * Whether a file of the project exists and any of its lines matches, as {@code grep -E} reads it.
     *
     * @param relative the file, relative to the project root
     * @param pattern  a regular expression found within one line
     * @return whether a line matches; false when the file does not exist
     */
    boolean fileMatches(String relative, String pattern) {
        Pattern compiled = Pattern.compile(pattern);
        return this.read(relative).stream().flatMap(String::lines).anyMatch(line -> compiled.matcher(line).find());
    }

    /**
     * Makes the project a Git repository of its own, committing as the fixture identity.
     *
     * @return this project
     */
    Consumer initialize() {
        return this.git("init", "--quiet").git("config", "user.name", "Fixture")
            .git("config", "user.email", "fixture@example.invalid");
    }

    /**
     * Commits everything the project holds.
     *
     * @param messages the subject, then each paragraph of the body
     * @return this project
     */
    Consumer commit(String... messages) {
        this.git("add", "--all");
        List<String> arguments = Stream.concat(
            Stream.of("commit", "--quiet"), Stream.of(messages).flatMap(message -> Stream.of("--message", message))
        ).toList();
        return this.git(arguments.toArray(String[]::new));
    }

    /**
     * Runs Git in the project, which must succeed.
     *
     * @param arguments the Git arguments
     * @return this project
     */
    Consumer git(String... arguments) {
        this.require(Stream.concat(Stream.of("git"), Stream.of(arguments)).toList());
        return this;
    }

    /**
     * Builds the project with Maven, reading the harness this build installed, and collects the findings the
     * analyzers reported during the build.
     *
     * @param id        the name the execution's log is written under, unique within the run
     * @param arguments the goals, phases and options of the build
     * @return the finished build
     */
    @SneakyThrows
    Execution maven(String id, String... arguments) {
        List<String> command = Stream.concat(
            Stream.of("mvn", "--batch-mode", "--no-transfer-progress"), Stream.of(arguments)
        ).toList();
        Path marker = Files.createDirectories(Harness.executionLogs()).resolve(id + ".started");
        Files.deleteIfExists(marker);
        Files.createFile(marker);
        Execution built = Execution.run(id, this.directory, Map.of("MAVEN_ARGS", Harness.mavenArguments()), command);
        return built.withFindings(Findings.collect(id, this.directory, marker));
    }

    /**
     * Builds the project with Maven as a step the case cannot go on without, and fails the case with the build's log
     * when the build fails.
     *
     * @param id        the name the execution's log is written under, unique within the run
     * @param arguments the goals, phases and options of the build
     * @return this project
     */
    @SneakyThrows
    Consumer prepare(String id, String... arguments) {
        Execution built = this.maven(id, arguments);
        if (built.status() != 0) {
            throw new IOException("setup " + id + " failed in " + this.directory + System.lineSeparator() + built);
        }
        return this;
    }

    /**
     * Runs a command in the project, such as a check script, Docker or pnpm.
     *
     * @param id      the name the execution's log is written under, unique within the run
     * @param command the command and its arguments
     * @return the finished execution
     */
    Execution run(String id, List<String> command) {
        return Execution.run(id, this.directory, Map.of(), command);
    }

    @SneakyThrows
    private void require(List<String> command) {
        Execution.require(
            this.directory.getFileName() + "_git_" + Integer.toHexString(command.hashCode()), this.directory, command
        );
    }
}

package eu.ciechanowiec.airness.it;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import lombok.experimental.UtilityClass;

/**
 * The harness under test and the places a consumer build reads it from, as the build running this suite hands them
 * over in system properties.
 */
@UtilityClass
public final class Harness {

    /**
     * The version of the harness under test, which every fixture names as its Airness parent.
     *
     * @return the version this build installed
     */
    public static String version() {
        return property("airness.it.version");
    }

    /**
     * The clone this suite belongs to.
     *
     * @return its root directory
     */
    public static Path repository() {
        return Path.of(property("airness.it.clone"));
    }

    /**
     * The local Maven repository this build installed the harness into, the clone's own.
     *
     * @return its directory
     */
    public static Path localRepository() {
        return Path.of(property("airness.it.repository"));
    }

    /**
     * A file or directory under {@code airness-it/fixtures}.
     *
     * @param relative the path below the fixtures directory
     * @return its absolute path
     */
    public static Path fixture(String relative) {
        return repository().resolve("airness-it/fixtures").resolve(relative);
    }

    /**
     * An executable of the toolchain this suite runs with, such as {@code node} or {@code pnpm}, found on the path.
     *
     * @param name the executable's name
     * @return its absolute path
     */
    public static Path onPath(String name) {
        return Stream.of(Optional.ofNullable(System.getenv("PATH")).orElse("").split(File.pathSeparator))
            .filter(directory -> !directory.isBlank()).map(directory -> Path.of(directory, name))
            .filter(Files::isExecutable).findFirst()
            .orElseThrow(() -> new IllegalStateException(name + " is not on the path; run it with the toolchain"));
    }

    /**
     * The value of {@code MAVEN_ARGS} for a consumer build. A consumer builds outside this clone, so its
     * {@code .mvn/maven.config} never reaches it, and it is handed the clone's own local repository instead, with the
     * shared one behind it, so it reads the harness this build installed. {@code MAVEN_ARGS} rather than arguments,
     * because a consumer build that starts Maven again passes it on.
     *
     * @return the arguments, separated by blanks
     */
    public static String mavenArguments() {
        String repository = property("airness.it.repository");
        String tail = property("airness.it.repository.tail");
        return Stream.of(
            Optional.ofNullable(System.getenv("MAVEN_ARGS")).filter(arguments -> !arguments.isBlank()),
            Optional.of("-Dmaven.repo.local=" + repository),
            Optional.of(tail).filter(shared -> !shared.isBlank() && !shared.equals(repository))
                .map(shared -> "-Dmaven.repo.local.tail=" + shared)
        ).flatMap(Optional::stream).reduce((first, second) -> first + " " + second).orElseThrow();
    }

    /**
     * The directory this run makes its consumers in, removed when the run ends. It lies under the home directory
     * rather than under this clone, because Maven looks for {@code .mvn} in every directory above a project and
     * would read this clone's own configuration.
     *
     * @return the directory
     */
    public static Path scratch() {
        return Scratch.DIRECTORY;
    }

    /**
     * Where each execution's log is written, emptied once per run, so the logs of a failed run can be read after it.
     *
     * @return the directory
     */
    public static Path executionLogs() {
        return Logs.DIRECTORY;
    }

    private static String property(String name) {
        return Optional.ofNullable(System.getProperty(name))
            .orElseThrow(() -> new IllegalStateException(name + " is not set; run the suite through Maven"));
    }

    /**
     * Removes a directory and everything under it, if it exists.
     *
     * @param tree the directory
     * @throws IOException when a file cannot be removed
     */
    public static void delete(Path tree) throws IOException {
        if (!Files.exists(tree)) {
            return;
        }
        try (Stream<Path> paths = Files.walk(tree)) {
            List<Path> deepestFirst = paths.sorted(Comparator.reverseOrder()).toList();
            for (Path path : deepestFirst) {
                Files.delete(path);
            }
        }
    }

    private static final class Scratch {

        private static final Path DIRECTORY = create();

        @SneakyThrows
        private static Path create() {
            Path directory = Files.createTempDirectory(Path.of(System.getProperty("user.home")), ".airness-it-");
            Runtime.getRuntime().addShutdownHook(Thread.ofVirtual().unstarted(() -> remove(directory)));
            return directory;
        }

        // The consumers of a run hold installed node projects and package stores, many gigabytes in hundreds of
        // thousands of files, which rm removes far faster than a walk of the tree would.
        private static void remove(Path directory) {
            int status = removal(directory);
            if (status != 0) {
                throw new IllegalStateException(
                    "the consumer suite could not remove " + directory + ": rm exited " + status
                );
            }
        }

        private static int removal(Path directory) {
            try {
                return new ProcessBuilder("rm", "-rf", directory.toString()).inheritIO().start().waitFor();
            } catch (IOException exception) {
                throw new UncheckedIOException("the consumer suite could not start rm for " + directory, exception);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("the removal of " + directory + " was interrupted", exception);
            }
        }
    }

    private static final class Logs {

        private static final Path DIRECTORY = create();

        private static Path create() {
            Path directory = repository().resolve("logs/airness-it/executions");
            try {
                delete(directory);
                return Files.createDirectories(directory);
            } catch (IOException exception) {
                throw new UncheckedIOException(exception);
            }
        }
    }
}

package eu.ciechanowiec.airness.it;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import lombok.SneakyThrows;
import lombok.experimental.UtilityClass;

/**
 * The steps the repository cases share beyond the consumer helpers: a block placed at the end of a project file, a
 * command a case cannot go on without, a library installed into the clone's local repository, an entry taken out of
 * an archive, and the line and byte comparisons of the files a case reads.
 */
@UtilityClass
final class RepositoryFixtures {

    private static final String PROJECT_END = "</project>";

    /**
     * Reads a fixture of the repository cases, a file under {@code airness-it/fixtures/repository}.
     *
     * @param name the file's name
     * @return its text
     */
    @SneakyThrows
    static String fixture(String name) {
        return Files.readString(Harness.fixture("repository").resolve(name));
    }

    /**
     * Places a block before the end of a project file, on lines of its own, without the line break that ends the
     * block's text.
     *
     * @param pom   the project file's text
     * @param block the block
     * @return the edited text
     */
    static String beforeEnd(String pom, String block) {
        return pom.replaceFirst(
            Pattern.quote(PROJECT_END), Matcher.quoteReplacement("\n" + block.stripTrailing() + "\n" + PROJECT_END)
        );
    }

    /**
     * An edit of a project file that places a fixture of the repository cases before its end, as
     * {@link #beforeEnd(String, String)} places a block.
     *
     * @param name the fixture's file name under {@code airness-it/fixtures/repository}
     * @return the edit
     */
    static UnaryOperator<String> appended(String name) {
        String block = fixture(name);
        return pom -> beforeEnd(pom, block);
    }

    /**
     * Writes the build section a build-input case adds into {@code input-build.xml} of the project, then places the
     * same section at the end of its project file.
     *
     * @param consumer the project
     * @param build    the build section
     * @return the project
     */
    static Consumer withInputBuild(Consumer consumer, String build) {
        return consumer.write("input-build.xml", build).edit("pom.xml", pom -> beforeEnd(pom, build));
    }

    /**
     * Runs a command in the project that the case cannot go on without, such as {@code jar}, and fails the case with
     * its log when it fails.
     *
     * @param consumer the project
     * @param id       the name the execution's log is written under, unique within the run
     * @param command  the command and its arguments
     * @return the project
     */
    @SneakyThrows
    static Consumer required(Consumer consumer, String id, String... command) {
        Execution.require(id, consumer.directory(), List.of(command));
        return consumer;
    }

    /**
     * Lists the entries of an archive of the project with {@code jar}.
     *
     * @param consumer the project
     * @param id       the name the execution's log is written under, unique within the run
     * @param archive  the archive, relative to the project root
     * @return the finished listing, one entry a line
     */
    static Execution listing(Consumer consumer, String id, String archive) {
        return consumer.run(id, List.of("jar", "--list", "--file", archive));
    }

    /**
     * Installs a library into the clone's local repository as {@code org.sample:<artifactId>:1.0.0}, running Maven in
     * the clone without its modules, as a step the case cannot go on without.
     *
     * @param id         the name the execution's log is written under, unique within the run
     * @param jar        the library's archive
     * @param artifactId the library's artifact id
     * @throws IOException when the installation fails
     */
    static void install(String id, Path jar, String artifactId) throws IOException {
        Execution installed = Execution.run(
            id, Harness.repository(), Map.of("MAVEN_ARGS", Harness.mavenArguments()), List.of(
                "mvn", "--batch-mode", "--no-transfer-progress", "--non-recursive", "install:install-file",
                "-Dfile=" + jar, "-DgroupId=org.sample", "-DartifactId=" + artifactId, "-Dversion=1.0.0",
                "-Dpackaging=jar"
            )
        );
        if (installed.status() != 0) {
            throw new IOException(
                "setup " + id + " failed in " + Harness.repository() + System.lineSeparator() + installed
            );
        }
    }

    /**
     * Writes an entry of an archive of the project into a file of the project, or an empty file when the archive does
     * not hold the entry.
     *
     * @param consumer the project
     * @param archive  the archive, relative to the project root
     * @param entry    the entry's name
     * @param relative the file it is written to, relative to the project root
     * @return the project
     */
    @SneakyThrows
    static Consumer extracted(Consumer consumer, String archive, String entry, String relative) {
        try (ZipFile zip = new ZipFile(consumer.directory().resolve(archive).toFile())) {
            Optional<ZipEntry> found = Optional.ofNullable(zip.getEntry(entry));
            String text = found.isPresent() ? read(zip, found.get()) : "";
            return consumer.write(relative, text);
        }
    }

    /**
     * Removes a file of the project.
     *
     * @param consumer the project
     * @param relative the file, relative to the project root
     * @return the project
     */
    @SneakyThrows
    static Consumer deleted(Consumer consumer, String relative) {
        Files.delete(consumer.directory().resolve(relative));
        return consumer;
    }

    /**
     * Whether a text a case kept, such as a file's content at one point of the case, has a line that matches, as
     * {@code grep -E} reads it.
     *
     * @param text    the text, or nothing when the file did not exist
     * @param pattern a regular expression found within one line
     * @return whether a line matches; false when there is no text
     */
    static boolean lineMatches(Optional<String> text, String pattern) {
        Pattern compiled = Pattern.compile(pattern);
        return text.stream().flatMap(String::lines).anyMatch(line -> compiled.matcher(line).find());
    }

    /**
     * Whether a file holds exactly the bytes of another, as {@code cmp -s} compares them.
     *
     * @param expected the original file
     * @param actual   the file compared with it
     * @return whether both exist and their bytes are the same
     */
    @SneakyThrows
    static boolean identical(Path expected, Path actual) {
        return Files.isRegularFile(actual) && Files.mismatch(expected, actual) < 0;
    }

    private static String read(ZipFile zip, ZipEntry entry) throws IOException {
        try (InputStream stream = zip.getInputStream(entry)) {
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}

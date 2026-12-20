package eu.ciechanowiec.airness.it;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import lombok.experimental.UtilityClass;

/**
 * Steps a case takes on a consumer beside writing and editing its files: removing and moving them, asking whether
 * one exists, replacing the first occurrence of a text as {@code perl -pi -e 's{...}{...}'} does, and running a
 * check script of this suite.
 */
@UtilityClass
final class ConsumerSteps {

    /**
     * Removes a file of the project, which must exist, as {@code rm} does.
     *
     * @param consumer the project
     * @param relative the file, relative to the project root
     * @return the project
     */
    @SneakyThrows
    static Consumer delete(Consumer consumer, String relative) {
        Files.delete(consumer.directory().resolve(relative));
        return consumer;
    }

    /**
     * Removes a directory of the project and everything under it, if it exists, as {@code rm -rf} does.
     *
     * @param consumer the project
     * @param relative the directory, relative to the project root
     * @return the project
     */
    @SneakyThrows
    static Consumer deleteTree(Consumer consumer, String relative) {
        Harness.delete(consumer.directory().resolve(relative));
        return consumer;
    }

    /**
     * Moves a file or a directory of the project, as {@code mv} does.
     *
     * @param consumer the project
     * @param source   what moves, relative to the project root
     * @param target   where it goes, relative to the project root
     * @return the project
     */
    @SneakyThrows
    static Consumer move(Consumer consumer, String source, String target) {
        Path moved = consumer.directory().resolve(target);
        Files.createDirectories(moved.getParent());
        Files.move(consumer.directory().resolve(source), moved);
        return consumer;
    }

    /**
     * Whether a file or a directory of the project exists, as {@code [ -e ]} asks.
     *
     * @param consumer the project
     * @param relative the path, relative to the project root
     * @return whether it exists
     */
    static boolean exists(Consumer consumer, String relative) {
        return Files.exists(consumer.directory().resolve(relative));
    }

    /**
     * Whether two files exist and hold the same bytes, as {@code cmp} asks.
     *
     * @param first  one file
     * @param second the other file
     * @return whether both exist and are equal
     */
    @SneakyThrows
    static boolean sameContent(Path first, Path second) {
        return Files.isRegularFile(first) && Files.isRegularFile(second) && Files.mismatch(first, second) < 0;
    }

    /**
     * Replaces the first occurrence of a literal text, and leaves the text as it is when the literal is absent.
     *
     * @param text        the text
     * @param literal     what is replaced, taken literally
     * @param replacement what replaces it, taken literally
     * @return the edited text
     */
    static String replaceFirst(String text, String literal, String replacement) {
        return text.replaceFirst(Pattern.quote(literal), Matcher.quoteReplacement(replacement));
    }

    /**
     * Whether a text read from a file earlier exists and any of its lines matches, as {@code grep -E} reads it, for
     * a file a later step of the case changes or removes.
     *
     * @param text    the text, or nothing when the file did not exist
     * @param pattern a regular expression found within one line
     * @return whether a line matches; false when the file did not exist
     */
    static boolean anyLineMatches(Optional<String> text, String pattern) {
        Pattern compiled = Pattern.compile(pattern);
        return text.stream().flatMap(String::lines).anyMatch(line -> compiled.matcher(line).find());
    }

    /**
     * Runs a check script under {@code airness-it} in the project with Python, handing a Maven build the script
     * starts the local repository a consumer build reads.
     *
     * @param consumer  the project
     * @param id        the name the execution's log is written under, unique within the run
     * @param script    the script, relative to {@code airness-it}
     * @param arguments the script's arguments
     * @return the finished execution
     */
    static Execution check(Consumer consumer, String id, String script, String... arguments) {
        List<String> command = Stream.concat(
            Stream.of("python3", Harness.repository().resolve("airness-it").resolve(script).toString()),
            Stream.of(arguments)
        ).toList();
        return Execution.run(id, consumer.directory(), Map.of("MAVEN_ARGS", Harness.mavenArguments()), command);
    }
}

package eu.ciechanowiec.airness.it;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.SneakyThrows;
import lombok.experimental.UtilityClass;

/**
 * Steps a case takes on a consumer beside writing and editing its files: keeping a copy of what a later build
 * rewrites, comparing files, replacing a text and matching the lines of one.
 */
@UtilityClass
public final class ConsumerSteps {

    /**
     * Copies files and directories of a project, those of them that exist, into a directory of their own at the same
     * relative paths, for a file a later build of the project rewrites.
     *
     * @param source    the project
     * @param name      the name of the copy's directory, unique within the run
     * @param relatives the files and directories, relative to the project root
     * @return the copy
     */
    public static Consumer copyAside(Consumer source, String name, List<String> relatives) {
        Consumer copy = Consumer.empty(name);
        for (String relative : relatives) {
            Path original = source.directory().resolve(relative);
            if (Files.exists(original)) {
                copy.copyFrom(original, relative);
            }
        }
        return copy;
    }

    /**
     * Whether two files exist and hold the same bytes, as {@code cmp} asks.
     *
     * @param first  one file
     * @param second the other file
     * @return whether both exist and are equal
     */
    @SneakyThrows
    public static boolean sameContent(Path first, Path second) {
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
    public static String replaceFirst(String text, String literal, String replacement) {
        return text.replaceFirst(Pattern.quote(literal), Matcher.quoteReplacement(replacement));
    }

    /**
     * Replaces every occurrence of a literal text that has to be there, so a defect a case plants is never silently
     * left out once the fixture changes.
     *
     * @param text        the text
     * @param literal     what is replaced, taken literally
     * @param replacement what replaces it, taken literally
     * @return the edited text
     * @throws IllegalStateException when the text does not hold the literal
     */
    public static String replaced(String text, String literal, String replacement) {
        if (!text.contains(literal)) {
            throw new IllegalStateException("the edited text does not hold: " + literal);
        }
        return text.replace(literal, replacement);
    }

    /**
     * Whether a text read from a file earlier exists and any of its lines matches, as {@code grep -E} reads it, for
     * a file a later step of the case changes or removes.
     *
     * @param text    the text, or nothing when the file did not exist
     * @param pattern a regular expression found within one line
     * @return whether a line matches; false when the file did not exist
     */
    public static boolean anyLineMatches(Optional<String> text, String pattern) {
        Pattern compiled = Pattern.compile(pattern);
        return text.stream().flatMap(String::lines).anyMatch(line -> compiled.matcher(line).find());
    }
}

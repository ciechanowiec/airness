package eu.ciechanowiec.airness.it;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.SneakyThrows;
import lombok.experimental.UtilityClass;

/**
 * Steps a case takes on a consumer beside writing and editing its files: removing and moving them, asking whether
 * one exists, replacing the first occurrence of a text as {@code perl -pi -e 's{...}{...}'} does, and running a
 * check script of this suite.
 */
@UtilityClass
public final class ConsumerSteps {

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

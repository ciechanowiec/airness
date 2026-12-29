package eu.ciechanowiec.airness.maven.node.project;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import lombok.experimental.UtilityClass;

/**
 * The {@code .npmrc} a project commits, which may name the registries it installs from and nothing else.
 *
 * <p>The file decides where packages come from, whether a certificate is checked and where a credential goes, so
 * whoever
 * can commit to a project could make another server answer for its registry. npm and pnpm read quotation marks,
 * variables and hidden characters in ways of their own, so a list of refused settings misses the spelling nobody
 * thought of. The rule therefore states the few lines that are allowed, in a form every reader takes alike: an empty
 * line, a comment, and a registry reached over https, or over http on this machine, as the one that serves a harness
 * SNAPSHOT. Credentials and every other setting belong to the user's own file.
 */
@UtilityClass
final class ProjectNpmrc {

    // A comment holds no character that ends a line for any reader, or a tool that rewrites the file could turn the
    // rest of the comment into a setting.
    private static final Pattern ALLOWED = Pattern.compile(
        "[ \\t]*(?:[#;][\\t[^\\p{Cntrl}\\x85\\u2028\\u2029]]*)?\\r?"
            + "|(?:@[\\w.~-]+:)?registry *= *"
            + "(?:https://[A-Za-z\\d.-]+|http://(?:localhost|127(?:\\.\\d{1,3}){3}|\\[::1]))"
            + "(?::\\d+)?(?:/(?:[\\w.~/-]|%[A-Fa-f\\d]{2})*+)?[ \\t]*\\r?"
    );

    /**
     * Every line of the file that is not allowed, by its number, since the line itself can hold a credential.
     *
     * @param file the file
     * @return one problem per line
     * @throws UncheckedIOException when the file cannot be read
     */
    static List<String> problems(Path file) {
        try {
            List<String> lines = List.of(Files.readString(file).split("\n"));
            return IntStream.range(0, lines.size()).filter(index -> !ALLOWED.matcher(lines.get(index)).matches())
                .mapToObj(
                    index -> "line " + (index + 1) + " is neither a comment nor registry=<url> or"
                        + " @scope:registry=<url> with a plain https address; move any other setting to the user's"
                        + " .npmrc"
                ).toList();
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not read " + file, exception);
        }
    }
}

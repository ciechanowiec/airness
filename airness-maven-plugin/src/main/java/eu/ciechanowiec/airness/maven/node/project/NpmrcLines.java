package eu.ciechanowiec.airness.maven.node.project;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;

/**
 * The settings of an {@code .npmrc}, read as npm's {@code ini} parser reads them, which pnpm uses too.
 *
 * <p>A line starting with a hash or a semicolon is a comment, and every other line holding an equals sign after its
 * key is a setting. A value in double quotation marks is read as a JSON string, which is how npm writes a value that
 * holds an equals sign, such as a token with base64 padding. A value in single quotation marks is taken as it stands
 * between them. A value is quoted only when the mark that opens it also ends it, so a comment after a quoted
 * value leaves the marks in, as npm does. An unquoted value ends where an unescaped hash or semicolon starts an inline
 * comment, and a
 * backslash before a hash, a semicolon or another backslash keeps that character. Reading a value any other way
 * sends a token with its quotation marks or a registry address with its comment, which the registry then refuses.
 */
@UtilityClass
final class NpmrcLines {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String QUOTES = "\"'";
    private static final char SINGLE = '\'';
    private static final char ESCAPE = '\\';
    private static final String COMMENTS = "#;";
    private static final String ESCAPED = "\\#;";
    // A backslash with the character it escapes, a comment's start, or a run of anything else.
    private static final Pattern TOKEN = Pattern.compile("\\\\[\\s\\S]?|[#;]|[^\\\\#;]+");

    /**
     * The settings a file holds, in the order it holds them, or none when the file does not exist.
     *
     * @param file the file
     * @return each setting's key and value
     * @throws UncheckedIOException when the file cannot be read
     */
    static Stream<Map.Entry<String, String>> settings(Path file) {
        if (!Files.isRegularFile(file)) {
            return Stream.empty();
        }
        try {
            return Files.readAllLines(file).stream()
                .map(String::strip)
                .filter(line -> !line.isEmpty() && COMMENTS.indexOf(line.charAt(0)) < 0)
                .filter(line -> line.indexOf('=') > 0)
                .map(
                    line -> Map.entry(
                        line.substring(0, line.indexOf('=')).strip(), value(line.substring(line.indexOf('=') + 1))
                    )
                );
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not read " + file, exception);
        }
    }

    /**
     * One value, as npm's {@code ini} parser reads what follows the equals sign.
     *
     * @param written the value as written
     * @return the value
     */
    static String value(String written) {
        String value = written.strip();
        boolean quoted = value.length() > 1 && QUOTES.indexOf(value.charAt(0)) >= 0
            && value.charAt(value.length() - 1) == value.charAt(0);
        if (!quoted) {
            return unescaped(value);
        }
        String inner = value.charAt(0) == SINGLE ? value.substring(1, value.length() - 1) : value;
        return json(inner).orElse(inner);
    }

    // A JSON string is decoded, and any other JSON value is kept as written, as the parser keeps what it cannot read.
    // A reader over a string never fails to read, so the only failure it raises is text that is not JSON.
    private static Optional<String> json(String value) {
        try {
            return Optional.of(JSON.readTree(new StringReader(value))).filter(JsonNode::isTextual)
                .map(JsonNode::textValue);
        } catch (IOException _) {
            return Optional.empty();
        }
    }

    private static String unescaped(String value) {
        return TOKEN.matcher(value).results().map(MatchResult::group)
            .takeWhile(token -> COMMENTS.indexOf(token.charAt(0)) < 0)
            .map(NpmrcLines::decoded)
            .collect(Collectors.joining())
            .strip();
    }

    private static String decoded(String token) {
        boolean kept = token.length() == 2 && token.charAt(0) == ESCAPE && ESCAPED.indexOf(token.charAt(1)) >= 0;
        return kept ? token.substring(1) : token;
    }
}

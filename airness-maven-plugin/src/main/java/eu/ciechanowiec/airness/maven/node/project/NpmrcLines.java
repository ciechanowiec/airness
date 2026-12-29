package eu.ciechanowiec.airness.maven.node.project;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;

/**
 * The settings of an {@code .npmrc}, read as pnpm 12 reads them, which is not as npm does.
 *
 * <p>A line starting with a hash or a semicolon is a comment, and every other line holding an equals sign after its
 * key is a setting. A key or value in double quotation marks is read as a JSON string, which is how npm writes a value
 * that holds an equals sign, such as a token with base64 padding. One in single quotation marks is taken as it stands
 * between them. A text is quoted only when the mark that opens it also ends it. Any other text is taken whole: a hash
 * or a semicolon after a value starts no comment, and a backslash escapes nothing. Reading a value any other way asks
 * another registry than pnpm installs from, or sends it another token.
 */
@UtilityClass
final class NpmrcLines {

    // A text that is more than one JSON string is none, as a value and a comment that both end in quotation marks are.
    private static final ObjectMapper JSON = new ObjectMapper().enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    private static final String QUOTES = "\"'";
    private static final char SINGLE = '\'';
    private static final String COMMENTS = "#;";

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
                        value(line.substring(0, line.indexOf('='))), value(line.substring(line.indexOf('=') + 1))
                    )
                );
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not read " + file, exception);
        }
    }

    /**
     * One key or value, as pnpm reads what stands before or after the equals sign.
     *
     * @param written the text as written
     * @return the text without the quotation marks around the whole of it
     */
    static String value(String written) {
        String value = written.strip();
        boolean quoted = value.length() > 1 && QUOTES.indexOf(value.charAt(0)) >= 0
            && value.charAt(value.length() - 1) == value.charAt(0);
        if (!quoted) {
            return value;
        }
        String inner = value.charAt(0) == SINGLE ? value.substring(1, value.length() - 1) : value;
        return json(inner).orElse(inner);
    }

    // A JSON string is decoded, and any other text is kept as written.
    // A reader over a string never fails to read, so the only failure it raises is text that is not JSON.
    private static Optional<String> json(String value) {
        try {
            return Optional.of(JSON.readTree(new StringReader(value))).filter(JsonNode::isTextual)
                .map(JsonNode::textValue);
        } catch (IOException _) {
            return Optional.empty();
        }
    }
}

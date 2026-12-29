package eu.ciechanowiec.airness.governance.content;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonLocation;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.json.JsonReadFeature;
import eu.ciechanowiec.airness.governance.Located;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import lombok.experimental.UtilityClass;

/**
 * Reads one JSON text next by next and names what makes it no single, unambiguous JSON value: a syntax error, a
 * key an object holds twice, a second value after the first, or no value at all.
 *
 * <p>A key given twice is valid syntax that most readers resolve without a word, some to the first value and most to
 * the last, so a setting written twice silently loses one of its values. The keys are compared as the parser decodes
 * them, so a letter written as a Unicode escape and the letter itself are one key.
 */
@UtilityClass
final class JsonSyntax {

    private static final JsonFactory STRICT = JsonFactory.builder().build();
    private static final JsonFactory COMMENTED = JsonFactory.builder()
        .enable(JsonReadFeature.ALLOW_JAVA_COMMENTS)
        .enable(JsonReadFeature.ALLOW_TRAILING_COMMA)
        .build();
    private static final Pattern SOURCE = Pattern.compile(
        "\\s*\\[Source: [^\\]]*; line: (\\d+), column: \\d+]"
    );
    private static final int FIRST_LINE = 1;

    /**
     * What breaks the text, each at its line.
     *
     * @param text      the content
     * @param commented whether the text's tool reads comments and trailing commas, which are then allowed
     * @return the problems, empty when the text is one JSON value with no key repeated
     */
    static List<Located<String>> problems(String text, boolean commented) {
        Tokens tokens = new Tokens();
        try (JsonParser parser = (commented ? COMMENTED : STRICT).createParser(text)) {
            tokens.read(parser);
        } catch (JsonProcessingException exception) {
            tokens.report(line(exception.getLocation()), message(exception.getOriginalMessage()));
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not read JSON text", exception);
        }
        return tokens.reported();
    }

    private static int line(JsonLocation location) {
        return Optional.ofNullable(location).map(known -> Math.max(FIRST_LINE, known.getLineNr())).orElse(FIRST_LINE);
    }

    private static String message(String original) {
        String first = original.lines().findFirst().orElse(original);
        return SOURCE.matcher(first).replaceAll(" line $1").strip();
    }

    /**
     * The keys of every object open at the current token, and what the text breaks.
     */
    private static final class Tokens {

        private final Deque<Map<String, Integer>> objects;
        private final List<Located<String>> problems;

        /**
         * Starts with no object open and nothing broken.
         */
        private Tokens() {
            this.objects = new ArrayDeque<>();
            this.problems = new ArrayList<>();
        }

        /**
         * Reads the first value to its end, then names a text that held none or holds a second one after it.
         *
         * @param parser the parser at the start of the text
         * @throws IOException when the text does not parse
         */
        private void read(JsonParser parser) throws IOException {
            parser.nextToken();
            boolean empty = !parser.hasCurrentToken();
            while (parser.hasCurrentToken() && !this.completes(parser)) {
                parser.nextToken();
            }
            parser.nextToken();
            if (empty) {
                this.report(FIRST_LINE, "holds no JSON value");
            } else if (parser.hasCurrentToken()) {
                this.report(
                    line(parser.currentTokenLocation()), "a second value follows the first, and a JSON text holds one"
                );
            }
        }

        /**
         * Reads the current token, recording a repeated key.
         *
         * @param parser the parser standing on the token
         * @return whether the token completes the root value, which leaves the parser at the root again
         * @throws IOException when the key cannot be read
         */
        private boolean completes(JsonParser parser) throws IOException {
            int line = line(parser.currentTokenLocation());
            switch (parser.currentToken()) {
                case FIELD_NAME -> this.key(parser.currentName(), line);
                case START_OBJECT -> this.objects.push(new HashMap<>());
                case END_OBJECT -> this.objects.pop();
                default -> {
                    // Neither a key nor the bounds of an object, so nothing to record.
                }
            }
            return parser.getParsingContext().inRoot();
        }

        private void key(String key, int line) {
            Optional.ofNullable(this.objects.element().putIfAbsent(key, line)).ifPresent(
                first -> this.report(line, "duplicate key \"" + key + "\", first given at line " + first)
            );
        }

        private void report(int line, String problem) {
            this.problems.add(new Located<>(line, problem));
        }

        private List<Located<String>> reported() {
            return List.copyOf(this.problems);
        }
    }
}

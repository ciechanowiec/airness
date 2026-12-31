package eu.ciechanowiec.airness.governance.jq;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A word, a mark or an operator of a jq text.
 *
 * <p>Of a string, only its quotation marks and the brackets of the programs inside it are read, because a semicolon, a
 * bracket or a word means nothing in the rest of it. A comment is passed over. An {@code if} and its {@code end} are
 * brackets as well.
 *
 * @param text   what it is, such as {@code def}, {@code .name}, {@code $name} or {@code ==}, where the key of an object
 *               reads like the field it names
 * @param start  the offset it starts at
 * @param end    the offset after it
 * @param depth  how many brackets and strings are open around it
 * @param inside the innermost of them, empty when none is open
 */
record JqLexeme(String text, int start, int end, int depth, String inside) {

    /**
     * What opens an object.
     */
    static final String OBJECT = "{";

    private static final Pattern WORD = Pattern.compile("[A-Za-z_]\\w*+(?:::[A-Za-z_]\\w*+)*+");
    // A backslash carries a comment onto the next line, unless another backslash stands before it.
    private static final String PASSED = "\\s++|#(?:[^\\\\\\n]++|\\\\(?:\\r?\\n|[^\\n])?)*+";
    private static final String OPERATOR = "\\?//|//=|//|\\.\\.|[|+*/%=!<>-]=";
    private static final Pattern CODE = Pattern.compile(
        PASSED + "|(?<read>[.$@]?" + WORD.pattern() + '|' + OPERATOR + "|\\d[\\w.]*+|.)", Pattern.DOTALL
    );
    private static final Pattern STRING = Pattern.compile("[^\"\\\\]++|(?<read>\\\\\\(|\")|\\\\.?", Pattern.DOTALL);
    private static final Pattern KEY = Pattern.compile("\\s*+[:,}]");
    private static final String QUOTE = "\"";
    private static final Map<String, String> BRACKETS = Map.of(
        "(", ")", "\\(", ")", "[", "]", OBJECT, "}", "if", "end", QUOTE, QUOTE
    );

    /**
     * Everything a text is made of.
     *
     * @param text a jq module or program
     * @return its lexemes, in order
     */
    static List<JqLexeme> of(String text) {
        Reader reader = new Reader(text);
        int next = 0;
        while (next < text.length()) {
            next = reader.read(next);
        }
        return reader.lexemes();
    }

    /**
     * Whether it is a word of its own, such as a keyword or the name of a function, and no field, variable or format.
     *
     * @return whether it is one
     */
    boolean word() {
        return WORD.matcher(this.text).matches();
    }

    /**
     * Reads one text, holding the brackets and strings open.
     */
    private static final class Reader {

        private final String text;
        private final Deque<String> open;
        private final List<JqLexeme> lexemes;

        private Reader(String text) {
            this.text = text;
            this.open = new ArrayDeque<>();
            this.lexemes = new ArrayList<>();
        }

        private List<JqLexeme> lexemes() {
            return List.copyOf(this.lexemes);
        }

        // Reads what stands at an offset and gives the offset after it.
        private int read(int offset) {
            Matcher read = (QUOTE.equals(this.inside()) ? STRING : CODE).matcher(this.text)
                .region(offset, this.text.length());
            if (!read.lookingAt()) {
                throw new IllegalArgumentException("No jq starts at offset " + offset);
            }
            Optional.ofNullable(read.group("read")).ifPresent(found -> this.add(this.named(found, read.end()), read));
            return read.end();
        }

        private void add(String found, Matcher read) {
            boolean closes = found.equals(BRACKETS.get(this.inside()));
            if (closes) {
                this.open.pop();
            }
            this.lexemes.add(new JqLexeme(found, read.start(), read.end(), this.open.size(), this.inside()));
            if (!closes && BRACKETS.containsKey(found)) {
                this.open.push(found);
            }
        }

        private String named(String found, int end) {
            boolean key = OBJECT.equals(this.inside()) && WORD.matcher(found).matches()
                && KEY.matcher(this.text).region(end, this.text.length()).lookingAt();
            return key ? '.' + found : found;
        }

        private String inside() {
            return Optional.ofNullable(this.open.peek()).orElse("");
        }
    }
}

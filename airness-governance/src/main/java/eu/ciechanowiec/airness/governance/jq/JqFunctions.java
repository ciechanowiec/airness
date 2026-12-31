package eu.ciechanowiec.airness.governance.jq;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.experimental.UtilityClass;

/**
 * Finds the functions a jq text defines and where the body of each starts and ends.
 *
 * <p>A definition ends at the first semicolon that stands at its own depth of brackets and ends no definition inside
 * it. The text is read token by token, because a semicolon, a bracket or the word {@code def} also stands in strings
 * and comments, a string holds programs of its own between {@code \(} and {@code )}, and {@code def} names a field, a
 * variable or an object key as well. The text is one jq compiles, which the caller asks jq itself.
 */
@UtilityClass
public final class JqFunctions {

    private static final String MARK = "mark";
    // A backslash carries a comment onto the next line, unless another backslash stands before it.
    private static final String COMMENT = "#(?:[^\\\\\\n]++|\\\\(?:\\r?\\n|[^\\n])?)*+";
    private static final Pattern CODE = Pattern.compile(
        COMMENT + "|[.$@]?[A-Za-z_]\\w*+(?:::[A-Za-z_]\\w*+)*+|(?<mark>[^\\s\\w])|[\\s\\d]++"
    );
    private static final Pattern STRING = Pattern.compile("[^\"\\\\]++|(?<mark>\\\\\\(|\")|\\\\.?", Pattern.DOTALL);
    private static final Pattern NAME = Pattern.compile("(?:\\s++|" + COMMENT + ")++(?<name>[A-Za-z_]\\w*+)");
    private static final String DEFINITION = "def";
    private static final String QUOTE = "\"";
    private static final Set<String> OPENINGS = Set.of("(", "\\(", "[", "{");
    private static final Set<String> CLOSINGS = Set.of(")", "]", "}");

    /**
     * Every function the text defines, one inside another among them.
     *
     * @param text a jq module or program
     * @return the functions, in the order their definitions start
     */
    public static List<JqFunction> of(String text) {
        Reader reader = new Reader(text);
        reader.read();
        return reader.functions();
    }

    /**
     * Reads one text, holding the brackets and strings open at the current token and the definitions not ended yet.
     */
    private static final class Reader {

        private final String text;
        private final Deque<String> open;
        private final Deque<Definition> definitions;
        private final List<JqFunction> functions;

        private Reader(String text) {
            this.text = text;
            this.open = new ArrayDeque<>();
            this.definitions = new ArrayDeque<>();
            this.functions = new ArrayList<>();
        }

        private List<JqFunction> functions() {
            return this.functions.stream().sorted(Comparator.comparingInt(JqFunction::start)).toList();
        }

        private void read() {
            int next = 0;
            while (next < this.text.length()) {
                next = this.token(next);
            }
        }

        // Reads the token at an offset and gives the offset after it.
        private int token(int offset) {
            boolean quoted = QUOTE.equals(this.open.peek());
            Matcher token = (quoted ? STRING : CODE).matcher(this.text).region(offset, this.text.length());
            if (!token.lookingAt()) {
                throw new IllegalArgumentException("No jq token starts at offset " + offset);
            }
            Optional.ofNullable(token.group(MARK)).ifPresent(mark -> this.mark(mark, offset));
            return !quoted && DEFINITION.equals(token.group()) ? this.defined(offset, token.end()) : token.end();
        }

        // Reads the name after the word def, which is a key of an object where no name follows it.
        private int defined(int offset, int end) {
            Matcher name = NAME.matcher(this.text).region(end, this.text.length());
            if (!name.lookingAt()) {
                return end;
            }
            this.definitions.push(new Definition(name.group("name"), 0, offset, Definition.HEADER, this.open.size()));
            return name.end();
        }

        private void mark(String mark, int offset) {
            if (OPENINGS.contains(mark)) {
                this.replaceHeader(0, Definition::withParameter);
                this.open.push(mark);
            } else if (CLOSINGS.contains(mark)) {
                this.open.poll();
            } else {
                this.punctuation(mark, offset);
            }
        }

        private void punctuation(String mark, int offset) {
            switch (mark) {
                case QUOTE -> this.quote();
                case ":" -> this.replaceHeader(0, definition -> definition.withBody(offset + 1));
                case ";" -> this.separator(offset);
                default -> {
                    // An operator, which neither opens nor ends anything.
                }
            }
        }

        private void quote() {
            if (QUOTE.equals(this.open.peek())) {
                this.open.pop();
            } else {
                this.open.push(QUOTE);
            }
        }

        // A semicolon parts the parameters of a definition whose body has not started, or ends the innermost one.
        private void separator(int offset) {
            this.replaceHeader(1, Definition::withParameter);
            Optional.ofNullable(this.definitions.peek())
                .filter(definition -> definition.depth() == this.open.size())
                .ifPresent(_ -> this.functions.add(this.definitions.pop().ended(this.text, offset)));
        }

        // Changes the innermost definition while its header is read, at so many brackets inside it.
        private void replaceHeader(int inside, UnaryOperator<Definition> change) {
            Optional.ofNullable(this.definitions.peek())
                .filter(definition -> definition.body() == Definition.HEADER)
                .filter(definition -> definition.depth() + inside == this.open.size())
                .ifPresent(_ -> this.definitions.push(change.apply(this.definitions.pop())));
        }
    }

    /**
     * A definition whose end has not been read yet.
     *
     * @param name       the name of the function
     * @param parameters how many parameters have been read
     * @param offset     where the definition starts
     * @param body       where its body starts, {@link #HEADER} until that is read
     * @param depth      how many brackets and strings are open around it
     */
    private record Definition(String name, int parameters, int offset, int body, int depth) {

        private static final int HEADER = -1;

        private Definition withParameter() {
            return new Definition(this.name, this.parameters + 1, this.offset, this.body, this.depth);
        }

        private Definition withBody(int start) {
            return new Definition(this.name, this.parameters, this.offset, start, this.depth);
        }

        private JqFunction ended(String text, int end) {
            int line = 1 + Math.toIntExact(text.substring(0, this.offset).chars().filter(each -> each == '\n').count());
            return new JqFunction(this.name, this.parameters, line, this.body, end);
        }
    }
}

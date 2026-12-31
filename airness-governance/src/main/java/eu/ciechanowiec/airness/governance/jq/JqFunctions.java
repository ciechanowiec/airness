package eu.ciechanowiec.airness.governance.jq;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import java.util.function.UnaryOperator;
import java.util.stream.IntStream;
import lombok.experimental.UtilityClass;

/**
 * Finds the functions a jq text defines and where the body of each starts and ends.
 *
 * <p>A definition ends at the first semicolon that stands at its own depth of brackets and ends no definition inside
 * it. The text is one jq compiles, which the caller asks jq itself.
 */
@UtilityClass
public final class JqFunctions {

    private static final String DEFINITION = "def";

    /**
     * Every function the text defines, one inside another among them.
     *
     * @param text a jq module or program
     * @return the functions, in the order their definitions start
     */
    public static List<JqFunction> of(String text) {
        Reader reader = new Reader(text);
        List<JqLexeme> lexemes = JqLexeme.of(text);
        IntStream.range(0, lexemes.size()).forEach(index -> reader.read(lexemes, index));
        return reader.functions();
    }

    /**
     * Reads one text, holding the brackets and strings open at the current token and the definitions not ended yet.
     */
    private static final class Reader {

        private final String text;
        private final Deque<Definition> definitions;
        private final List<JqFunction> functions;

        private Reader(String text) {
            this.text = text;
            this.definitions = new ArrayDeque<>();
            this.functions = new ArrayList<>();
        }

        private List<JqFunction> functions() {
            return this.functions.stream().sorted(Comparator.comparingInt(JqFunction::start)).toList();
        }

        // The word def opens a definition where a name follows it, and is a key of an object anywhere else.
        private void read(List<JqLexeme> lexemes, int index) {
            JqLexeme here = lexemes.get(index);
            Optional<JqLexeme> name = lexemes.subList(index + 1, lexemes.size()).stream().limit(1)
                .filter(_ -> DEFINITION.equals(here.text())).filter(JqLexeme::word).findFirst();
            name.ifPresentOrElse(
                named -> this.definitions.push(
                    new Definition(named.text(), 0, here.start(), Definition.HEADER, here.depth())
                ),
                () -> this.mark(here)
            );
        }

        private void mark(JqLexeme here) {
            switch (here.text()) {
                case "(" -> this.replaceHeader(here.depth(), Definition::withParameter);
                case ":" -> this.replaceHeader(here.depth(), definition -> definition.withBody(here.end()));
                case ";" -> this.separator(here);
                default -> {
                    // Nothing that starts, parts or ends a definition.
                }
            }
        }

        // A semicolon parts the parameters of a definition whose body has not started, or ends the innermost one.
        private void separator(JqLexeme here) {
            this.replaceHeader(here.depth() - 1, Definition::withParameter);
            Optional.ofNullable(this.definitions.peek()).filter(definition -> definition.depth() == here.depth())
                .ifPresent(_ -> this.functions.add(this.definitions.pop().ended(this.text, here.start())));
        }

        // Changes the innermost definition while its header is read, when it stands at the depth.
        private void replaceHeader(int depth, UnaryOperator<Definition> change) {
            Optional.ofNullable(this.definitions.peek())
                .filter(definition -> definition.body() == Definition.HEADER && definition.depth() == depth)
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

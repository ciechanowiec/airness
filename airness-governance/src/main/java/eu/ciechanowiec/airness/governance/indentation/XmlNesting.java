package eu.ciechanowiec.airness.governance.indentation;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.experimental.UtilityClass;
import org.attoparser.ParseException;
import org.attoparser.config.ParseConfiguration;
import org.attoparser.simple.AbstractSimpleMarkupHandler;
import org.attoparser.simple.SimpleMarkupParser;
import org.jspecify.annotations.Nullable;

/**
 * Each element of an XML file that starts a line sits {@code indent_size} columns deeper than the element it is
 * nested in, and an end tag on a line of its own sits where its start tag sits.
 *
 * <p>The outermost element sets the column everything else is measured from. An element that does not start its
 * line, as one written on the line of its parent does, is not measured, and its children are measured from the
 * indentation of that line. Once an element is reported, its children are measured from where it should have
 * been, so one misplaced element is one finding rather than one per descendant. Text, comments, processing
 * instructions and the lines an element's attributes continue on are not structure and are passed over. A file
 * that does not parse as XML has no nesting to measure.
 */
@UtilityClass
final class XmlNesting {

    /**
     * The first element, or end tag, that departs from the column its nesting places it at.
     *
     * @param lines the file's lines, in order
     * @param size  the declared {@code indent_size}, in spaces
     * @return the first such departure, or nothing when every element sits where its nesting places it
     */
    static Optional<IndentationDeviation> first(List<String> lines, int size) {
        Placement placement = new Placement(lines, size);
        try {
            new SimpleMarkupParser(ParseConfiguration.xmlConfiguration()).parse(String.join("\n", lines), placement);
        } catch (ParseException _) {
            return Optional.empty();
        }
        return placement.deviation();
    }

    /**
     * An element that is open, with the line its start tag is on and the column its children are measured from.
     *
     * @param line   the line of its start tag
     * @param column the zero-based column its nesting places it at
     */
    private record Open(int line, int column) {
    }

    /**
     * Follows the elements as the parser reports them, measuring each one that starts a line.
     */
    private static final class Placement extends AbstractSimpleMarkupHandler {

        private final List<String> lines;
        private final int size;
        private final Deque<Open> open;
        private final List<IndentationDeviation> found;

        private Placement(List<String> lines, int size) {
            this.lines = lines;
            this.size = size;
            this.open = new ArrayDeque<>();
            this.found = new ArrayList<>();
        }

        Optional<IndentationDeviation> deviation() {
            return this.found.stream().findFirst();
        }

        @Override
        public void handleOpenElement(String element, @Nullable Map<String, String> attributes, int line, int column) {
            this.open.push(this.placed(element, line, column));
        }

        // The list is attoparser's rather than this code's. An element that closes itself is measured as one that
        // opens, and holds nothing to measure from it.
        @Override
        public void handleStandaloneElement(
            String element, @Nullable Map<String, String> attributes, boolean minimized, int line, int column
        ) {
            this.placed(element, line, column);
        }

        @Override
        public void handleCloseElement(String element, int line, int column) {
            Optional.ofNullable(this.open.poll())
                .filter(start -> start.line() != line && this.startsLine(line, column))
                .ifPresent(start -> this.measure(line, column, start.column(), "the end tag of <" + element + ">"));
        }

        // Where an element's children are measured from: the indentation of its line when it does not start one,
        // its own column when it is the outermost element, and otherwise the column its nesting places it at,
        // which is measured against the column it was written at.
        private Open placed(String element, int line, int column) {
            if (!this.startsLine(line, column)) {
                return new Open(line, this.indentation(line));
            }
            int expected = Optional.ofNullable(this.open.peek())
                .map(parent -> parent.column() + this.size)
                .orElse(column - 1);
            this.measure(line, column, expected, "<" + element + ">");
            return new Open(line, expected);
        }

        private void measure(int line, int column, int expected, String what) {
            int actual = column - 1;
            if (actual != expected) {
                this.found.add(
                    new IndentationDeviation(
                        line,
                        "indent_size = %d, but line %d indents %s by %d columns where its nesting places it at %d"
                            .formatted(this.size, line, what, actual, expected)
                    )
                );
            }
        }

        private boolean startsLine(int line, int column) {
            return this.text(line).substring(0, Math.min(column - 1, this.text(line).length())).isBlank();
        }

        private int indentation(int line) {
            String text = this.text(line);
            return text.length() - text.stripLeading().length();
        }

        private String text(int line) {
            return this.lines.get(line - 1);
        }
    }
}

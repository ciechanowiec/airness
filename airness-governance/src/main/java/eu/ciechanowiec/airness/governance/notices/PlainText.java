package eu.ciechanowiec.airness.governance.notices;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.stream.Collectors;

/**
 * A plain-text document of lines at most 80 columns wide where the notices write prose, with the rules, centered
 * titles, wrapped paragraphs and dotted leaders the notices and the product license are laid out with.
 *
 * <p>Prose is wrapped at spaces. A phrase a reader searches for whole, such as {@code "LICENSE TEXT: MIT"}, is
 * {@linkplain #kept(String) kept} on one line. Text that is quoted verbatim, such as a license, is never wrapped.
 */
final class PlainText {

    /**
     * The width of every rule and the column prose is wrapped at.
     */
    static final int WIDTH = 80;

    /**
     * The rule that sets apart the title and the parts of a document.
     */
    static final String HEAVY_RULE = "=".repeat(WIDTH);

    /**
     * The rule that sets apart a section within a part.
     */
    static final String LIGHT_RULE = "-".repeat(WIDTH);

    private static final char KEPT = '\u001F';
    private static final int MIN_DOTS = 3;
    private static final String SPACE = " ";

    private final List<String> lines;

    /**
     * Starts an empty document.
     */
    PlainText() {
        this.lines = new ArrayList<>();
    }

    /**
     * Adds a line, or several separated by line breaks, without its trailing spaces.
     *
     * @param line the line
     * @return this document
     */
    PlainText line(String line) {
        this.lines.add(line.stripTrailing());
        return this;
    }

    /**
     * Adds an empty line.
     *
     * @return this document
     */
    PlainText blank() {
        return this.line("");
    }

    /**
     * Adds lines in order.
     *
     * @param lines the lines
     * @return this document
     */
    PlainText lines(Collection<String> lines) {
        lines.forEach(this::line);
        return this;
    }

    /**
     * Adds a paragraph wrapped at {@link #WIDTH}.
     *
     * @param first the text the first line starts with, such as an indentation or a label, and every further line
     *              is indented as wide
     * @param prose the paragraph
     * @return this document
     */
    PlainText wrapped(String first, String prose) {
        return this.lines(wrap(first, prose));
    }

    /**
     * Adds a title between heavy rules, each of its lines centered.
     *
     * @param lines the title's lines
     * @return this document
     */
    PlainText title(Collection<String> lines) {
        this.line(HEAVY_RULE);
        lines.forEach(line -> this.line(" ".repeat(Math.max(0, (WIDTH - line.length()) / 2)) + line));
        return this.line(HEAVY_RULE);
    }

    /**
     * Adds the heading of a part between heavy rules, followed by an empty line.
     *
     * @param heading the heading
     * @return this document
     */
    PlainText part(String heading) {
        return this.line(HEAVY_RULE).line(heading).line(HEAVY_RULE).blank();
    }

    /**
     * The document, ending with exactly one line break.
     *
     * @return its text
     */
    String text() {
        return String.join("\n", this.lines).stripTrailing() + '\n';
    }

    /**
     * Keeps a phrase on one line when its paragraph is wrapped.
     *
     * @param phrase the phrase
     * @return the phrase, marked so that no line breaks inside it
     */
    static String kept(String phrase) {
        return phrase.replace(' ', KEPT);
    }

    /**
     * Lists items as prose does: {@code a}, {@code a and b}, {@code a, b and c}.
     *
     * @param items the items, at least one
     * @return the list
     */
    static String listed(List<String> items) {
        if (items.size() == 1) {
            return items.getFirst();
        }
        return String.join(", ", items.subList(0, items.size() - 1)) + " and " + items.getLast();
    }

    /**
     * Wraps a paragraph at {@link #WIDTH}. A word longer than a line, such as an address, stays whole on a line of
     * its own.
     *
     * @param first the text the first line starts with, as wide as every further line is indented
     * @param prose the paragraph
     * @return its lines
     */
    static List<String> wrap(String first, String prose) {
        int start = first.length();
        List<String> lines = new ArrayList<>();
        StringBuilder line = new StringBuilder(WIDTH).append(first);
        for (String word : prose.strip().split(" +", -1)) {
            if (full(line, start, word)) {
                lines.add(line.toString());
                line.setLength(0);
                line.repeat(SPACE, start);
            }
            line.append(separator(line, start)).append(word);
        }
        lines.add(line.toString());
        return lines.stream().map(wrapped -> wrapped.replace(KEPT, ' ')).toList();
    }

    // The space before a word, unless the word is the first of its line.
    private static String separator(CharSequence line, int start) {
        return line.length() > start ? SPACE : "";
    }

    // Whether a line that already holds a word has no room for another.
    private static boolean full(StringBuilder line, int start, String word) {
        return line.length() > start && line.length() + 1 + word.length() > WIDTH;
    }

    /**
     * A label followed by a dotted leader that ends at a column, to which the caller appends what the label leads
     * to. A label too long to leave room for the leader stands on a line of its own and the leader on the next,
     * indented as the label is.
     *
     * @param start the text before the label, such as an indentation and a number
     * @param label the label
     * @param end   the column the leader ends at
     * @return the line, or the label's line and the leader's line
     */
    static List<String> leader(String start, String label, int end) {
        int room = end - start.length() - label.length() - 1;
        if (room >= MIN_DOTS) {
            return List.of(start + label + SPACE + ".".repeat(room));
        }
        String indent = SPACE.repeat(start.length());
        return List.of(start + label, indent + ".".repeat(Math.max(MIN_DOTS, end - indent.length())));
    }

    /**
     * A verbatim text as the notices carry it: with Unix line endings, without trailing spaces and without
     * surrounding empty lines, and otherwise unchanged.
     *
     * @param text the text
     * @return the normalized text
     */
    static String normalized(String text) {
        return text.replace("\r\n", "\n").replace('\r', '\n').lines().map(String::stripTrailing)
            .collect(Collectors.joining("\n")).strip();
    }
}

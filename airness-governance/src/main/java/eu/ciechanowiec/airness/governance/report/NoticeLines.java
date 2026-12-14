package eu.ciechanowiec.airness.governance.report;

import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.experimental.UtilityClass;

/**
 * How the lines of a license or notice file belong together: which line starts something new, such as a list item,
 * a copyright statement, a field or a heading, and which continues the one before it.
 *
 * <p>Both the compliance report, which sets a file as paragraphs in a proportional column, and the plain-text
 * notices, which wrap a canonical license text at a fixed width, read a file's lines by these rules, so the two
 * agree on what a paragraph is.
 */
@UtilityClass
public final class NoticeLines {

    private static final Pattern HEADING = Pattern.compile("^#{1,6}[ \\t]+");
    private static final Pattern RULE = Pattern.compile("^[-=_*~<>]{3,}$");
    private static final Pattern LIST_ITEM = Pattern.compile(
        "^(?:[-*+\\x{2022}]\\s|\\(?(?:\\d{1,3}|[a-z]|[ivx]{2,4})[.)]\\s)", Pattern.CASE_INSENSITIVE
    );
    private static final Pattern COPYRIGHT_LINE = Pattern.compile(
        "^(?:copyright\\s+(?:\\(c\\)|\\x{A9}|\\d{4})|\\x{A9})", Pattern.CASE_INSENSITIVE
    );
    private static final Pattern FIELD_LINE = Pattern.compile("^[A-Z][A-Za-z]{1,20}(?: [A-Za-z]{1,20})?:[ \\t]");
    private static final Pattern LOWERCASE = Pattern.compile("\\p{Ll}");
    private static final Pattern LETTER = Pattern.compile("\\p{L}");
    private static final Pattern HYPHENATED_END = Pattern.compile("\\p{L}-$");
    private static final Pattern LOWERCASE_START = Pattern.compile("^\\p{Ll}");
    private static final int HEADING_LENGTH = 40;

    /**
     * Whether a line starts something new rather than continuing the line before it: it announces a list item, a
     * copyright statement, a field or a heading, or the line before it stands alone.
     *
     * @param previous the line before, without its surrounding spaces
     * @param line     the line, without its surrounding spaces
     * @return whether nothing continues the previous line
     */
    public static boolean starts(String previous, String line) {
        return opens(line) || standsAlone(previous);
    }

    /**
     * Joins a line to the one it continues. A word broken at a hyphen is rejoined without a space, so
     * {@code non-} and {@code exclusive} read {@code non-exclusive}.
     *
     * @param previous the line continued, without its surrounding spaces
     * @param line     the continuing line, without its surrounding spaces
     * @return the joined line
     */
    public static String joined(String previous, String line) {
        boolean hyphenated = HYPHENATED_END.matcher(previous).find() && LOWERCASE_START.matcher(line).find();
        return previous + (hyphenated ? "" : " ") + line;
    }

    /**
     * The marker a list item opens with, such as {@code 1.}, {@code (a)}, {@code ii)} or {@code -}, with the space
     * after it.
     *
     * @param line the line, without its leading spaces
     * @return the marker, empty when the line is no list item
     */
    public static String marker(String line) {
        Matcher item = LIST_ITEM.matcher(line);
        return item.find() ? item.group() : "";
    }

    private static boolean opens(String line) {
        return LIST_ITEM.matcher(line).find() || COPYRIGHT_LINE.matcher(line).find()
            || FIELD_LINE.matcher(line).find() || marked(line);
    }

    private static boolean standsAlone(String line) {
        return FIELD_LINE.matcher(line).find() || marked(line) || shouted(line);
    }

    private static boolean marked(String line) {
        return heading(line) || rule(line);
    }

    // A short line with letters and no lowercase one is a heading such as PREAMBLE, not a sentence.
    private static boolean shouted(String line) {
        return line.length() < HEADING_LENGTH && LETTER.matcher(line).find() && !LOWERCASE.matcher(line).find();
    }

    /**
     * Whether a line is a Markdown heading, as a bundle of licenses titles each one.
     *
     * @param line the line
     * @return whether it opens with one to six hashes and a space
     */
    static boolean heading(String line) {
        return HEADING.matcher(line).find();
    }

    /**
     * Whether a line is a ruled line, as a bundle of licenses separates them with.
     *
     * @param line the line
     * @return whether it holds three or more rule characters and nothing else
     */
    static boolean rule(String line) {
        return RULE.matcher(line).matches();
    }
}

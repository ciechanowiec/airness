package eu.ciechanowiec.airness.governance.software;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Writes values of a project into AsciiDoc so that none of them can format the document or break it. The template
 * reaches these methods as {@code adoc}.
 */
public final class AsciiDocText {

    private static final Pattern MARKUP = Pattern.compile(
        "[^\\w\\s.,!?()/'\"%-]|_|(?<=[-.'])[-.']|//|\\((?=(?:C|R|TM)\\))", Pattern.UNICODE_CHARACTER_CLASS
    );
    // What the renderer leaves alone between plus signs, and what it has to receive as a number everywhere else.
    private static final Pattern LITERAL = Pattern.compile("[\\p{L}\\p{N}_ .,:;@/()-]*");
    private static final Pattern SYMBOL = Pattern.compile("[^\\p{L}\\p{N} .-]|(?<=[-.])[-.]");
    // A quotation mark ends an address, because the renderer writes the address between two of them.
    private static final Pattern ADDRESS = Pattern.compile(
        "(?<![\\p{L}\\p{N}_])https?://[^\\s,)\\[\\]\"'<>`\\\\]*[^\\s,).:;!?*\\[\\]\"'<>`\\\\]"
    );
    private static final Pattern INVISIBLE = Pattern.compile("[\\x{200B}\\x{200E}\\x{200F}]");
    private static final Pattern PIECE = Pattern.compile("(?:[^&]|&#\\d+;){1,300}+");
    private static final Pattern SPACES = Pattern.compile("[\\s\\p{Z}\\p{Cc}]+");
    private static final Pattern OPERATOR = Pattern.compile("\\s*\\b(OR|AND)\\b\\s*");
    private static final Pattern DIRECTIVE = Pattern.compile("(?m)^(include|ifdef|ifndef|ifeval|endif)::");
    private static final Pattern DOTS = Pattern.compile("(?m)^\\.{4,}$");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH);
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern(
        "d MMMM yyyy, HH:mm 'UTC'", Locale.ENGLISH
    );
    // A character without a meaning, which Unicode keeps for private use.
    private static final String PLACE = Character.toString(0xE000);
    private static final Pattern PLACED = Pattern.compile(PLACE + "(\\d+)" + PLACE);
    private static final int SHORTEST_FENCE = 4;
    private static final int HOST = 2;

    /**
     * A value in code format, which AsciiDoc shows as it is and no lint reads.
     *
     * @param value the value
     * @return the markup
     */
    public String code(String value) {
        String line = this.plain(value);
        return LITERAL.matcher(line).matches() ? "`+" + line + "+`"
            : pieces("<code>" + numbered(line, SYMBOL) + "</code>");
    }

    /**
     * A license expression, each license in code format and the operators as words.
     *
     * @param declared such as {@code MIT OR Apache-2.0}
     * @return the markup
     */
    public String licenses(String declared) {
        String expression = this.plain(declared);
        StringBuilder markup = new StringBuilder(expression.length() * 2);
        int written = 0;
        for (MatchResult operator : OPERATOR.matcher(expression).results().toList()) {
            markup.append(this.code(expression.substring(written, operator.start()).strip()))
                .append("OR".equals(operator.group(1)) ? " or " : " and ");
            written = operator.end();
        }
        return markup.append(this.code(expression.substring(written).strip())).toString();
    }

    /**
     * Text of somebody else, word for word. Every character that could be markup is written as a number, and a web
     * address becomes a link that shows its host.
     *
     * @param text the text
     * @return the markup, on one line
     */
    public String verbatim(String text) {
        String line = this.plain(INVISIBLE.matcher(text).replaceAll(""));
        StringBuilder markup = new StringBuilder("{empty}");
        int written = 0;
        for (MatchResult address : ADDRESS.matcher(line).results().toList()) {
            markup.append(escaped(line.substring(written, address.start()))).append(linked(address.group()));
            written = address.end();
        }
        return markup.append(escaped(line.substring(written))).toString();
    }

    /**
     * The day of a moment.
     *
     * @param moment the moment
     * @return such as {@code 3 January 2027}, in UTC
     */
    public String day(Instant moment) {
        return this.date(LocalDate.ofInstant(moment, ZoneOffset.UTC));
    }

    /**
     * A day.
     *
     * @param day the day
     * @return such as {@code 3 January 2027}
     */
    public String date(LocalDate day) {
        return DAY.format(day);
    }

    /**
     * A moment to the minute.
     *
     * @param moment the moment
     * @return such as {@code 3 January 2027, 09:05 UTC}
     */
    public String stamp(Instant moment) {
        return STAMP.format(moment.atZone(ZoneOffset.UTC));
    }

    /**
     * A value of a document attribute, which ends with its line.
     *
     * @param value the value
     * @return the value on one line
     */
    public String plain(String value) {
        return SPACES.matcher(value).replaceAll(" ").strip();
    }

    /**
     * The name of the project, which stands in sentences, titles and tables. Neither the renderer nor the lint reads
     * its characters or its words as part of the text around it.
     *
     * @param value the name
     * @return the markup, which prints the name as it is
     */
    public String name(String value) {
        String line = this.plain(value);
        return MARKUP.matcher(line).find() ? "pass:[" + escaped(line) + ']' : '+' + line + '+';
    }

    /**
     * A value within a sentence that no format sets apart, such as the description of a figure.
     *
     * @param value the value
     * @return the markup, which prints the value as it is
     */
    public String words(String value) {
        return escaped(this.plain(value));
    }

    /**
     * What stands for a license text while the passes over the document look for its own headings and links, which the
     * text of somebody else must not take part in. No value can forge it, because each one is written without the
     * character that encloses the number.
     *
     * @param number the number of the text
     * @return the mark
     */
    public String place(int number) {
        return PLACE + number + PLACE;
    }

    /**
     * Puts the license texts in their places.
     *
     * @param document the document
     * @param texts    the texts, the one with number 1 first
     * @return the whole document
     */
    String placed(String document, List<SharedLicense> texts) {
        return PLACED.matcher(document).replaceAll(
            place -> Matcher.quoteReplacement(this.literal(texts.get(Integer.parseInt(place.group(1)) - 1).body()))
        );
    }

    /**
     * A block of a YAML file, moved below its key.
     *
     * @param block the lines
     * @return the lines, each indented unless it is empty
     */
    public String indented(String block) {
        return block.stripTrailing().lines().map(line -> line.isEmpty() ? line : "    " + line)
            .collect(Collectors.joining("\n"));
    }

    /**
     * The delimiter of a literal block, longer than any line of dots the text holds.
     *
     * @param text the text of the block
     * @return the delimiter
     */
    public String fence(String text) {
        int longest = DOTS.matcher(text).results().mapToInt(line -> line.end() - line.start()).max()
            .orElse(SHORTEST_FENCE - 1);
        return ".".repeat(longest + 1);
    }

    /**
     * The text of a literal block. AsciiDoc runs a preprocessor directive even there, so each one is escaped.
     *
     * @param text the text
     * @return the text, which the renderer prints as it was
     */
    public String literal(String text) {
        return DIRECTIVE.matcher(text).replaceAll("\\\\$1::");
    }

    // Adocent 1.0.0 overflows its stack on a passthrough of a few thousand characters, so a long value takes several.
    private static String pieces(String markup) {
        return PIECE.matcher(markup).replaceAll(piece -> "pass:[" + Matcher.quoteReplacement(piece.group()) + ']');
    }

    private static String escaped(String text) {
        return numbered(text, MARKUP);
    }

    private static String numbered(String text, Pattern symbols) {
        return symbols.matcher(text).replaceAll(
            found -> Matcher.quoteReplacement(
                found.group().codePoints().mapToObj(point -> "&#" + point + ';').collect(Collectors.joining())
            )
        );
    }

    private static String linked(String address) {
        int host = address.indexOf("//") + 2;
        return address.substring(0, host) + escaped(address.substring(host)) + '['
            + escaped(address.split("/", -1)[HOST]) + "^]";
    }
}

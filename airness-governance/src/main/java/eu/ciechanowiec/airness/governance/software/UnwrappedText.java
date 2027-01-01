package eu.ciechanowiec.airness.governance.software;

import java.util.List;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import lombok.experimental.UtilityClass;

/**
 * Removes the hard line wraps of a license text. Every word stays, and so does every break that carries meaning, such
 * as the one before a list item, a copyright notice or a row of a table.
 */
@UtilityClass
final class UnwrappedText {

    private static final Pattern START = Pattern.compile(
        "\\s*(?:[-*\\x{2022}+>#] ?|\\(?(?:\\d{1,3}(?:\\.\\d+)*|[A-Za-z]|[ivxIVX]{1,4})[.)]\\s"
            + "|(?:Copyright|COPYRIGHT)\\s+(?:\\([cC]\\)|\\x{A9}|\\d|(?!Holder|Owner|Notice|Licen|Law|Act)[A-Z][a-z])"
            + "|\\([cC]\\)|\\x{A9}|https?://\\S+\\s*$|[-=_*#~]{3,}|//|/\\*)"
    );
    private static final Pattern RULE = Pattern.compile("\\s*[-=_*#~]{3,}\\s*");
    private static final Pattern COLUMNS = Pattern.compile("\\S {3,}\\S");
    private static final Pattern LABEL = Pattern.compile("\\s*(?:[A-Z][\\w-]*: |All [Rr]ights)");
    private static final Pattern NOTICE = Pattern.compile("\\s*(?:Copyright|\\([cC]\\)|\\x{A9})");
    private static final Pattern LOWERCASE = Pattern.compile("\\s*[a-z]");
    private static final Pattern FINISHED = Pattern.compile("[.:;=)]$");
    private static final Pattern HYPHENATED = Pattern.compile("[a-z]-$");
    private static final Pattern PARAGRAPHS = Pattern.compile("\\n{2,}");
    private static final int WIDEST_PAGE = 100;
    private static final int NARROWEST_PAGE = 60;
    private static final int NARROWEST_COLUMN = 40;
    private static final int FEW_LINES = 3;
    private static final int LONG_LINE = 45;
    private static final double FULL_LINE = 0.85;
    private static final double COLUMN_LINE = 0.7;

    /**
     * Removes the wraps of a text.
     *
     * @param text the text as shipped
     * @return the text with one line for each paragraph, list item or notice
     */
    static String of(String text) {
        String plain = dedented(
            text.replace("\t", "    ").replace("\f", "").lines().map(String::stripTrailing)
                .collect(Collectors.joining("\n"))
        );
        int page = plain.lines().mapToInt(String::length).filter(length -> length <= WIDEST_PAGE).max().orElse(0);
        StringBuilder unwrapped = new StringBuilder(plain.length());
        int written = 0;
        for (MatchResult gap : PARAGRAPHS.matcher(plain).results().toList()) {
            unwrapped.append(paragraph(plain.substring(written, gap.start()), page)).append(gap.group());
            written = gap.end();
        }
        // A line without an indent can join the one before it and leave the rest with an indent they share.
        return dedented(unwrapped.append(paragraph(plain.substring(written), page)).toString());
    }

    private static String paragraph(String block, int page) {
        List<String> lines = block.lines().toList();
        if (lines.size() < 2) {
            return block;
        }
        double limit = FULL_LINE * width(lines, page);
        StringBuilder joined = new StringBuilder(lines.getFirst());
        for (int index = 1; index < lines.size(); index++) {
            String line = lines.get(index);
            joined.append(
                continues(lines.get(index - 1), line, limit) ? glued(lines.get(index - 1), line) : '\n' + line
            );
        }
        return joined.toString();
    }

    // A word divided at the end of a line keeps its hyphen, and nothing stands between its halves.
    private static String glued(CharSequence before, String line) {
        return (HYPHENATED.matcher(before).find() ? "" : " ") + line.strip();
    }

    // The width the paragraph was wrapped at: its own when it is wide or evenly filled, and otherwise the page's. A
    // page narrower than any that lines are wrapped at holds short lines that end where their author ended them.
    private static int width(List<String> lines, int page) {
        int own = lines.stream().mapToInt(String::length).max().orElse(0);
        boolean column = lines.size() > FEW_LINES && own >= NARROWEST_COLUMN
            && lines.subList(1, lines.size() - 1).stream().allMatch(line -> line.length() >= COLUMN_LINE * own);
        return own >= NARROWEST_PAGE || column ? Math.min(own, page) : Math.max(page, NARROWEST_PAGE);
    }

    private static boolean continues(String before, String line, double limit) {
        boolean opening = START.matcher(line).lookingAt() || RULE.matcher(before).matches();
        boolean own = opening || line.isBlank() || apart(before, line);
        return !own && wrapped(before, line, limit);
    }

    // The next word had no room on the line before, or the sentence simply goes on.
    private static boolean wrapped(String before, String line, double limit) {
        int word = line.strip().split("\\s", -1)[0].length();
        boolean flowing = before.length() > LONG_LINE && LOWERCASE.matcher(line).lookingAt()
            && !FINISHED.matcher(before).find();
        return flowing || before.length() + 1 + word > limit;
    }

    // Rows of a table, a name with its address, a label such as "License:" and a notice are lines of their own.
    private static boolean apart(String before, String line) {
        boolean table = COLUMNS.matcher(before.strip()).find() || COLUMNS.matcher(line.strip()).find();
        boolean notice = NOTICE.matcher(before).lookingAt() && !LOWERCASE.matcher(line).lookingAt();
        return table || notice || before.contains("(http") || LABEL.matcher(line).lookingAt();
    }

    private static String dedented(String text) {
        List<String> lines = text.lines().toList();
        int margin = lines.stream().filter(line -> !line.isBlank())
            .mapToInt(line -> line.length() - line.stripLeading().length()).min().orElse(0);
        return lines.stream().map(line -> line.isBlank() ? "" : line.substring(margin))
            .collect(Collectors.joining("\n")).stripTrailing().replaceFirst("^\\n+", "");
    }
}

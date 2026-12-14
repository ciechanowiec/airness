package eu.ciechanowiec.airness.governance.report;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import lombok.experimental.UtilityClass;

/**
 * A license or notice file set as paragraphs, with its words and their order unchanged.
 *
 * <p>License files are wrapped at a fixed width for a terminal, and keeping those breaks in a proportional
 * column leaves every line ragged. So the breaks inside a paragraph are removed, and the ones that start
 * something new, such as a list item, a copyright statement or a heading, are kept.
 */
@UtilityClass
final class ReportNoticeText {

    private static final Pattern BLOCK = Pattern.compile("\\n[ \\t]*\\n");
    private static final Pattern QUOTE_MARKERS = Pattern.compile("^[ \\t]*(?:>[ \\t]?)+");
    private static final Pattern HEADING = Pattern.compile("^#{1,6}[ \\t]+");
    private static final Pattern SPACES = Pattern.compile("[ \\t]+");
    // A web address has no space to break at, so the line before one that doesn't fit would open wide gaps in
    // a justified paragraph. It is drawn whole, unhyphenated, and may break after its separators instead.
    private static final Pattern ADDRESS = Pattern.compile(
        "(?:https?://|www\\.|\\b[a-z0-9-]+(?:\\.[a-z0-9-]+)+/)(?:[^\\s<>\"'()\\[\\]]*[^\\s<>\"'()\\[\\].,;:])?",
        Pattern.CASE_INSENSITIVE
    );

    /**
     * Reflows a license file for a proportional column.
     *
     * @param text the file as shipped
     * @return the text with paragraphs separated by a blank line and kept line breaks by a newline
     */
    static String reflow(String text) {
        String unquoted = text.replace("\r\n", "\n").lines().map(line -> QUOTE_MARKERS.matcher(line).replaceFirst(""))
            .collect(Collectors.joining("\n")).strip();
        return BLOCK.splitAsStream(unquoted).map(ReportNoticeText::joined).filter(block -> !block.isEmpty())
            .collect(Collectors.joining("\n\n"));
    }

    /**
     * Sets reflowed text as paragraphs.
     *
     * @param text the text {@link #reflow(String)} returned
     * @return the paragraph markup
     */
    static String render(String text) {
        return Arrays.stream(text.split("\n\n", -1)).map(ReportNoticeText::block).collect(Collectors.joining());
    }

    private static String joined(String block) {
        List<String> lines = new ArrayList<>();
        block.lines().map(line -> SPACES.matcher(line.strip()).replaceAll(" ")).filter(line -> !line.isEmpty())
            .forEach(line -> append(lines, line));
        return String.join("\n", lines);
    }

    private static void append(List<String> lines, String line) {
        if (lines.isEmpty() || NoticeLines.starts(lines.getLast(), line)) {
            lines.add(line);
            return;
        }
        lines.add(NoticeLines.joined(lines.removeLast(), line));
    }

    // A bundle of licenses titles each one with a Markdown heading and separates them with a ruled line.
    // Those two are drawn as what they are, not printed as characters.
    private static String block(String block) {
        List<String> lines = block.lines().toList();
        if (lines.stream().anyMatch(line -> NoticeLines.rule(line) || NoticeLines.heading(line))) {
            return "<div class=\"license-entry\">" + lines.stream().map(ReportNoticeText::line)
                .collect(Collectors.joining()) + "</div>";
        }
        return "<p>" + lines.stream().map(ReportNoticeText::prose).collect(Collectors.joining("<br>")) + "</p>";
    }

    /**
     * Escapes one line of prose for a justified paragraph, drawing each web address whole and breakable after its
     * separators.
     *
     * @param line the text
     * @return the markup
     */
    static String prose(String line) {
        StringBuilder html = new StringBuilder(line.length() * 2);
        int written = 0;
        for (MatchResult address : ADDRESS.matcher(line).results().toList()) {
            html.append(ReportMarkup.escape(line.substring(written, address.start()))).append("<span class=\"url\">")
                .append(ReportMarkup.breakable(address.group())).append("</span>");
            written = address.end();
        }
        return html.append(ReportMarkup.escape(line.substring(written))).toString();
    }

    private static String line(String line) {
        if (NoticeLines.rule(line)) {
            return "<hr>";
        }
        return NoticeLines.heading(line)
            ? "<p class=\"license-heading\">" + ReportMarkup.escape(HEADING.matcher(line).replaceFirst("")) + "</p>"
            : ReportMarkup.paragraph(line);
    }
}

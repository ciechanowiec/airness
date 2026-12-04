package eu.ciechanowiec.airness.governance.report;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.experimental.UtilityClass;
import org.unbescape.html.HtmlEscape;

/**
 * Small markup builders the report is assembled from. Every value that reaches the document from a
 * repository, a scanner or a license file passes through {@link #escape(String)} here.
 */
@UtilityClass
final class ReportMarkup {

    private static final DateTimeFormatter MOMENT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss 'UTC'")
        .withZone(ZoneOffset.UTC);
    private static final String WARNING_ICON = "M12 2.5 1.5 21h21L12 2.5Zm-1.1 6.5h2.2l-.35 6.6h-1.5L10.9 "
        + "9Zm1.1 10a1.3 1.3 0 1 1 0-2.6 1.3 1.3 0 0 1 0 2.6Z";

    static String escape(String text) {
        return HtmlEscape.escapeHtml5(text);
    }

    /**
     * A moment as a reader outside the project reads it, such as {@code 2026-10-17 20:22:48 UTC}.
     *
     * @param moment an ISO-8601 instant, or any other text
     * @return the escaped moment, reformatted when it is an instant
     */
    static String moment(String moment) {
        try {
            return escape(MOMENT.format(Instant.parse(moment)));
        } catch (DateTimeParseException _) {
            return escape(moment);
        }
    }

    static String paragraph(String text) {
        return "<p>" + escape(text) + "</p>";
    }

    /**
     * Plain paragraphs of the report's own prose.
     *
     * @param items each paragraph, already rendered
     * @return the paragraph markup
     */
    static String paragraphs(List<String> items) {
        return items.stream().map(item -> "<p>" + item + "</p>").collect(Collectors.joining());
    }

    static String empty(String text) {
        return "<p class=\"empty\">" + escape(text) + "</p>";
    }

    static String code(String text) {
        return "<code>" + escape(text) + "</code>";
    }

    /**
     * A package name that may break after its separators, such as the colon of a Maven coordinate or the slash of a
     * scoped npm name, rather than inside a word.
     *
     * @param text the name
     * @return the escaped name with break opportunities after each separator
     */
    static String breakable(String text) {
        return escape(text).replaceAll("(?<=\\S)([:/@]|\\.(?=\\p{L}))(?=\\S)", "$1<wbr>");
    }

    static String nowrap(String html) {
        return "<span class=\"nowrap\">" + html + "</span>";
    }

    static String mono(String text) {
        return "<span class=\"mono\">" + escape(text) + "</span>";
    }

    static String digest(String text) {
        return "<span class=\"digest\">" + escape(text) + "</span>";
    }

    /**
     * One table row of already rendered cells.
     *
     * @param cells each cell's markup
     * @return the row markup
     */
    static String row(Collection<String> cells) {
        return "<tr>" + cells.stream().map(cell -> "<td>" + cell + "</td>").collect(Collectors.joining()) + "</tr>";
    }

    /**
     * A ruled table, or a sentence saying it would be empty.
     *
     * @param headings the column headings
     * @param rows     the rendered rows
     * @param empty    what to say when there are no rows
     * @return the table markup
     */
    static String table(Collection<String> headings, List<String> rows, String empty) {
        return table(headings, List.of(), rows, empty);
    }

    /**
     * A ruled table with fixed column widths, or a sentence saying it would be empty. Fixed widths keep a column
     * of short values, such as license identifiers, from being squeezed by a column of long ones.
     *
     * @param headings the column headings
     * @param widths   each column's share of the width in percent, or empty to let the content decide
     * @param rows     the rendered rows
     * @param empty    what to say when there are no rows
     * @return the table markup
     */
    static String table(Collection<String> headings, List<Integer> widths, List<String> rows, String empty) {
        if (rows.isEmpty()) {
            return empty(empty);
        }
        return "<div class=\"table-wrap\">" + tableStart(headings, widths, "") + String.join("", rows)
            + "</tbody></table></div>";
    }

    /**
     * The opening of a ruled table up to its body: the column widths and the header, which repeats on every printed
     * page the table spans.
     *
     * @param headings   the column headings
     * @param widths     each column's share of the width in percent, or empty to let the content decide
     * @param attributes further attributes of the table element, already rendered, such as an identifier
     * @return the opening markup
     */
    static String tableStart(Collection<String> headings, List<Integer> widths, String attributes) {
        String columns = widths.isEmpty() ? "" : "<colgroup>" + widths.stream()
            .map(width -> "<col style=\"width:" + width + "%\">").collect(Collectors.joining()) + "</colgroup>";
        String header = headings.stream().map(heading -> "<th scope=\"col\">" + escape(heading) + "</th>")
            .collect(Collectors.joining());
        String layout = widths.isEmpty() ? "tableblock" : "tableblock fixed";
        return "<table class=\"" + layout + "\"" + attributes + ">" + columns + "<thead><tr>" + header
            + "</tr></thead><tbody>";
    }

    /**
     * A two-column table of labelled facts.
     *
     * @param rows    each already rendered label with its already rendered value
     * @param variant an extra class for the table, such as {@code plan}, or empty
     * @return the table markup
     */
    static String facts(List<Map.Entry<String, String>> rows, String variant) {
        String kind = variant.isEmpty() ? "tableblock facts" : "tableblock facts " + variant;
        return "<div class=\"table-wrap\"><table class=\"" + kind + "\"><tbody>" + rows.stream()
            .map(entry -> "<tr><td>" + entry.getKey() + "</td><td>" + entry.getValue() + "</td></tr>")
            .collect(Collectors.joining()) + "</tbody></table></div>";
    }

    static String facts(List<Map.Entry<String, String>> rows) {
        return facts(rows, "");
    }

    static String idList(Collection<String> ids) {
        return "<ul class=\"ids\">" + ids.stream().map(id -> "<li>" + code(id) + "</li>")
            .collect(Collectors.joining()) + "</ul>";
    }

    static String list(Collection<String> entries) {
        return "<ul>" + entries.stream().map(entry -> "<li>" + escape(entry) + "</li>")
            .collect(Collectors.joining()) + "</ul>";
    }

    /**
     * A warning set apart from the text by an icon and a rule, where a reader looks first.
     *
     * @param html the warning, already rendered
     * @return the admonition markup
     */
    static String warning(String html) {
        return "<div class=\"admonitionblock warning\"><table><tbody><tr><td class=\"icon\">"
            + "<svg class=\"icon-warning\" viewBox=\"0 0 24 24\" aria-hidden=\"true\"><path fill=\"currentColor\" "
            + "d=\"" + WARNING_ICON + "\"/></svg></td><td class=\"content\">" + html
            + "</td></tr></tbody></table></div>";
    }
}

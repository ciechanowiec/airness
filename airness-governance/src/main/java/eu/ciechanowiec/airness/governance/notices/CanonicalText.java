package eu.ciechanowiec.airness.governance.notices;

import eu.ciechanowiec.airness.governance.report.NoticeLines;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import lombok.experimental.UtilityClass;

/**
 * A canonical license text laid out for a reader at {@link PlainText#WIDTH} columns.
 *
 * <p>The published texts often hold a paragraph on one line hundreds of columns long. A paragraph, a run of
 * consecutive lines that are not blank, is wrapped again only when one of its lines is wider than the column, and
 * every paragraph whose lines fit is kept exactly, so a centered title or a deliberate layout stays as published.
 * Within a paragraph that is wrapped, a line starts something new by the rules {@link NoticeLines} states, such as a
 * list item or a copyright statement, and continues the line before it otherwise. Each such unit keeps the
 * indentation of its first line, and a list item hangs its continuation lines under the text after its marker. The
 * words and their order never change.
 */
@UtilityClass
final class CanonicalText {

    private static final Pattern LEADING_BLANK_LINES = Pattern.compile("^\n+");

    /**
     * Lays out a canonical license text.
     *
     * @param text the text as published
     * @return the text with Unix line endings, without trailing spaces or surrounding empty lines, and with each
     *         paragraph too wide for the column wrapped
     */
    static String laidOut(String text) {
        List<String> laid = new ArrayList<>();
        List<String> paragraph = new ArrayList<>();
        for (String line : unified(text).split("\n", -1)) {
            if (line.isBlank()) {
                flush(paragraph, laid);
                laid.add("");
            } else {
                paragraph.add(line);
            }
        }
        flush(paragraph, laid);
        return String.join("\n", laid);
    }

    // Unix line endings, no trailing spaces and no empty lines around the text, with the first line's indentation.
    private static String unified(String text) {
        return LEADING_BLANK_LINES.matcher(
            text.replace("\r\n", "\n").replace('\r', '\n').lines().map(String::stripTrailing)
                .collect(Collectors.joining("\n"))
        ).replaceFirst("").stripTrailing();
    }

    private static void flush(List<String> paragraph, List<String> laid) {
        boolean fits = paragraph.stream().allMatch(line -> line.length() <= PlainText.WIDTH);
        laid.addAll(fits ? paragraph : wrapped(paragraph));
        paragraph.clear();
    }

    private static List<String> wrapped(List<String> paragraph) {
        List<List<String>> units = new ArrayList<>();
        for (String line : paragraph) {
            if (opens(units, line)) {
                units.add(new ArrayList<>(List.of(line)));
            } else {
                units.getLast().add(line);
            }
        }
        return units.stream().flatMap(unit -> unit(unit).stream()).toList();
    }

    private static boolean opens(List<List<String>> units, String line) {
        return units.isEmpty() || NoticeLines.starts(units.getLast().getLast().strip(), line.strip());
    }

    // One unit wrapped under its own indentation, a list item's continuation lines under the text after its marker.
    private static List<String> unit(List<String> lines) {
        String first = lines.getFirst();
        String indent = first.substring(0, first.length() - first.stripLeading().length());
        String content = lines.stream().map(String::strip).reduce(NoticeLines::joined).orElse("");
        String marker = NoticeLines.marker(content);
        return PlainText.wrap(indent + marker, content.substring(marker.length()));
    }
}

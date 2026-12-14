package eu.ciechanowiec.airness.governance.notices;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * Fills the copyright line of a canonical license text with the product's own year and holder.
 *
 * <p>A canonical text such as MIT-0 opens with a template, {@code Copyright <YEAR> <COPYRIGHT HOLDER>}, which a
 * product that quotes the text as its own license fills in. Only a line that starts with {@code Copyright} is
 * filled, and only before the text's appendix on how to apply the license: the indented example of the GPL family
 * and the boilerplate of the Apache License's appendix stay as the license publishes them. A placeholder whose value
 * the product does not state stays as it is.
 *
 * @param year   the year, empty when unknown
 * @param holder the copyright holder, empty when unknown
 */
record CopyrightTemplate(String year, String holder) {

    private static final String COPYRIGHT = "Copyright";
    private static final Pattern YEAR = Pattern.compile("[<\\[](?i:year|yyyy)[>\\]]|\\$\\{year}|\\bYEAR\\b");
    private static final Pattern HOLDER = Pattern.compile(
        "[<\\[](?i:copyright holders?|holders|owner|owner organization name|organization|fullname"
            + "|name of copyright (?:owner|holder)|name of author)[>\\]]|\\$\\{licensor name}|\\bAUTHOR EMAIL\\b"
    );
    private static final Pattern APPENDIX = Pattern.compile("(?i).*\\b(?:appendix|how to apply)\\b.*");

    /**
     * Fills the placeholders of a text's copyright lines.
     *
     * @param text the canonical text
     * @return the text with every known value filled in
     */
    String filled(String text) {
        List<String> lines = List.of(text.split("\n", -1));
        int appendix = IntStream.range(0, lines.size()).filter(index -> APPENDIX.matcher(lines.get(index)).matches())
            .findFirst().orElse(lines.size());
        return IntStream.range(0, lines.size()).mapToObj(
            index -> index < appendix && lines.get(index).startsWith(COPYRIGHT) ? this.filledLine(lines.get(index))
                : lines.get(index)
        ).collect(Collectors.joining("\n"));
    }

    private String filledLine(String line) {
        String dated = this.year.isBlank() ? line
            : YEAR.matcher(line).replaceAll(Matcher.quoteReplacement(this.year));
        return this.holder.isBlank() ? dated : HOLDER.matcher(dated).replaceAll(Matcher.quoteReplacement(this.holder));
    }
}

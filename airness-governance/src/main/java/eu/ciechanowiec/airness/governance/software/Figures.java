package eu.ciechanowiec.airness.governance.software;

import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;

/**
 * Draws the figures of the report as SVG.
 */
@UtilityClass
final class Figures {

    private static final int WIDTH = 500;
    private static final int KEY_HEIGHT = 74;
    private static final int GAP = 10;
    private static final int PITCH = 20;
    private static final int THICKNESS = 12;
    private static final int NARROWEST_LABEL = 80;
    private static final int WIDEST_LABEL = 230;
    private static final int LETTER = 5;
    private static final int LABEL_MARGIN = 14;
    private static final int VALUE_SPACE = 48;
    private static final double SHORTEST_BAR = 1.5;
    private static final double AXIS = 0.75;
    private static final double ACCENT = 2.5;
    private static final double NUMBER_BASELINE = 40;
    private static final double LABEL_BASELINE = 55;
    private static final double LABEL_PITCH = 12;
    // From the upper edge of a row to the line its words stand on.
    private static final double BASELINE = 9.5;
    private static final String INK = "#1B1F26";
    private static final String MUTED = "#5B6573";
    private static final String SERIF = "Source Serif 4";
    private static final String DISPLAY = "Playfair Display";

    /**
     * Large numbers side by side, each under a line of its color.
     *
     * @param numbers the numbers, with the lines of their label separated by a newline
     * @return the SVG document
     */
    static String numbers(List<Bar> numbers) {
        double each = (double) (WIDTH - GAP * (numbers.size() - 1)) / numbers.size();
        return document(
            KEY_HEIGHT, IntStream.range(0, numbers.size())
                .mapToObj(index -> number(numbers.get(index), index * (each + GAP), each))
        );
    }

    /**
     * Horizontal bars with their labels before them and their values after them.
     *
     * @param bars the bars
     * @return the SVG document
     */
    static String bars(List<Bar> bars) {
        int longest = bars.stream().mapToInt(bar -> bar.label().length()).max().orElse(0);
        int label = Math.clamp((long) longest * LETTER + LABEL_MARGIN, NARROWEST_LABEL, WIDEST_LABEL);
        int peak = bars.stream().mapToInt(Bar::value).max().orElse(1);
        String axis = new Box(label, 0, AXIS, PITCH * bars.size()).drawn("#C6CEDA");
        return document(
            PITCH * bars.size() + 2, Stream.concat(
                Stream.of(axis),
                IntStream.range(0, bars.size()).mapToObj(index -> bar(bars.get(index), index, label, peak))
            )
        );
    }

    private static String number(Bar number, double left, double width) {
        String style = "font-size=\"9.5\" fill=\"" + MUTED + '"';
        String[] lines = number.label().split("\n", -1);
        String label = IntStream.range(0, lines.length)
            .mapToObj(line -> text(left, LABEL_BASELINE + line * LABEL_PITCH, lines[line], style))
            .collect(Collectors.joining());
        return new Box(left, 0, width, ACCENT).drawn(number.color()) + text(
            left, NUMBER_BASELINE, grouped(number.value()),
            "font-size=\"30\" font-weight=\"bold\" font-family=\"" + DISPLAY + "\" fill=\"" + INK + '"'
        ) + label;
    }

    private static String bar(Bar bar, int index, int label, int peak) {
        double top = index * PITCH + (PITCH - THICKNESS) / 2.0;
        double length = Math.max((double) (WIDTH - label - VALUE_SPACE) * bar.value() / peak, SHORTEST_BAR);
        String style = "font-size=\"10\" fill=\"" + INK + '"';
        return text(label - 8.0, top + BASELINE, bar.label(), style + " text-anchor=\"end\"")
            + new Box(label + 1.0, top, length, THICKNESS).drawn(bar.color())
            + text(label + length + 7, top + BASELINE, grouped(bar.value()), style);
    }

    private static String document(int height, Stream<String> shapes) {
        return "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 " + WIDTH + ' ' + height + "\" width=\"" + WIDTH
            + "\" height=\"" + height + "\" font-family=\"" + SERIF + "\">" + shapes.collect(Collectors.joining())
            + "</svg>\n";
    }

    private static String text(double left, double top, String words, String style) {
        String escaped = words.replace("&", "&amp;").replace("<", "&lt;");
        return "<text x=\"" + decimal(left) + "\" y=\"" + decimal(top) + "\" " + style + '>' + escaped + "</text>";
    }

    private static String decimal(double value) {
        return String.format(Locale.ROOT, "%.2f", value);
    }

    private static String grouped(int value) {
        return String.format(Locale.ENGLISH, "%,d", value);
    }

    /**
     * A rectangle.
     *
     * @param left   its left edge
     * @param top    its upper edge
     * @param width  its width
     * @param height its height
     */
    private record Box(double left, double top, double width, double height) {

        String drawn(String color) {
            return "<rect x=\"" + decimal(this.left) + "\" y=\"" + decimal(this.top) + "\" width=\""
                + decimal(this.width) + "\" height=\"" + decimal(this.height) + "\" fill=\"" + color + "\"/>";
        }
    }
}

package eu.ciechanowiec.airness.governance.software;

/**
 * A bar of a figure.
 *
 * @param label what it stands for
 * @param value its length
 * @param color its color, as SVG writes it
 */
public record Bar(String label, int value, String color) {

    static final String BLUE = "#24508F";
    static final String GREEN = "#5E8FD6";
    static final String AMBER = "#B8871F";
    static final String GRAY = "#9AA5B4";
}

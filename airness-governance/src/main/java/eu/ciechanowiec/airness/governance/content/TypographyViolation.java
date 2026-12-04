package eu.ciechanowiec.airness.governance.content;

/**
 * A single occurrence of a banned typographic code point, located by its one-based line and column.
 *
 * @param lineNumber the one-based line the code point is on
 * @param column     the one-based column the code point is at
 * @param codePoint  the banned code point
 */
public record TypographyViolation(int lineNumber, int column, int codePoint) {
}

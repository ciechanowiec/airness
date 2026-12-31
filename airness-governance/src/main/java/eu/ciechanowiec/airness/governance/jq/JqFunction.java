package eu.ciechanowiec.airness.governance.jq;

/**
 * A function a jq text defines, at the top of the text or inside another function.
 *
 * @param name       the name
 * @param parameters how many parameters it takes
 * @param line       the one-based line its definition starts on
 * @param start      the offset its body starts at
 * @param end        the offset of the semicolon that ends its body
 */
public record JqFunction(String name, int parameters, int line, int start, int end) {

    /**
     * The function as jq itself names it, which tells it from another of the same name.
     *
     * @return the name and the number of parameters, such as {@code clip/1}
     */
    public String signature() {
        return this.name + '/' + this.parameters;
    }

    /**
     * The text that defines the function with another body in place of its own.
     *
     * @param text the text the function was read from
     * @param body the body
     * @return the text, unchanged outside the body
     */
    public String replaced(String text, String body) {
        return text.substring(0, this.start) + ' ' + body + text.substring(this.end);
    }
}

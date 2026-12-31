package eu.ciechanowiec.airness.governance.jq;

/**
 * A change that takes one condition or one listed value out of a jq module.
 *
 * @param line  the one-based line the part it takes out starts on
 * @param what  what is different, such as {@code without `.name`}
 * @param start where the changed part starts
 * @param end   where the changed part ends
 * @param text  what stands in place of that part
 */
public record JqRemoval(int line, String what, int start, int end, String text) {

    /**
     * The module with the change made.
     *
     * @param module the text the change was read from
     * @return the changed text
     */
    public String applied(String module) {
        return module.substring(0, this.start) + ' ' + this.text + ' ' + module.substring(this.end);
    }
}

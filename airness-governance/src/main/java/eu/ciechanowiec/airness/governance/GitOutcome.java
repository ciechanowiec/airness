package eu.ciechanowiec.airness.governance;

/**
 * How a git command ended.
 *
 * @param exit   the exit code
 * @param output the standard output
 * @param error  the end of the standard error after a non-zero exit, otherwise empty
 */
record GitOutcome(int exit, String output, String error) {

    /**
     * Git's reason for a failure, ready to follow a sentence that names the failure.
     *
     * @return {@code ": "} and the reason, or nothing when git gave none
     */
    String explanation() {
        return this.error.isEmpty() ? "" : ": " + this.error;
    }
}

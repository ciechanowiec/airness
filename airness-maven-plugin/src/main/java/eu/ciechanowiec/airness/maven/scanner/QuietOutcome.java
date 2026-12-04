package eu.ciechanowiec.airness.maven.scanner;

/**
 * How a quiet command ended.
 *
 * @param exit  the exit code
 * @param error the end of the command's error output after a non-zero exit, otherwise empty
 */
record QuietOutcome(int exit, String error) {

    /**
     * A failure message followed by what the command reported, when it reported anything.
     *
     * @param message the failure as the build describes it
     * @return the message, and on a line of its own the command's error output
     */
    String explained(String message) {
        return this.error.isEmpty() ? message : message + System.lineSeparator() + "It reported: " + this.error;
    }
}

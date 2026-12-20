package org.sample;

/**
 * Reports a run that could not finish.
 */
public final class BrokenRunException extends RuntimeException {

    /**
     * Reports the failure on its own.
     *
     * @param message what went wrong
     */
    public BrokenRunException(String message) {
        super(message);
    }

    /**
     * Reports the failure together with its cause.
     *
     * @param message what went wrong
     * @param cause   the failure underneath
     */
    public BrokenRunException(String message, Throwable cause) {
        super(message, cause);
    }

    /**
     * Sums the failure up in one line.
     *
     * @return the summary of the failure
     */
    public String summary() {
        return "broken run: " + this.getMessage();
    }
}

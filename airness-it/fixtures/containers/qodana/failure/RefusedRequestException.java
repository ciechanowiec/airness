package org.sample.failure;

/**
 * Reports a request the run refused.
 */
public final class RefusedRequestException extends RuntimeException {

    /**
     * Reports the refusal.
     *
     * @param message why the request was refused
     */
    public RefusedRequestException(String message) {
        super(message);
    }
}

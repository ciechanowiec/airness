package com.example.starter.mail;

import java.io.Serial;

/**
 * Says that a letter was not taken by the server or the service it was sent through, whichever way it went.
 */
public final class MailRefusedException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Says the letter was not taken, for the given reason.
     *
     * @param cause what the server or the service answered, or why it could not be reached
     */
    public MailRefusedException(Throwable cause) {
        super("The letter was not taken: " + cause.getMessage(), cause);
    }
}

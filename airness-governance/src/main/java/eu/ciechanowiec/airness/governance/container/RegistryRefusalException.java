package eu.ciechanowiec.airness.governance.container;

import java.io.Serial;

/**
 * A registry that answered, and refused to let an anonymous reader see an image: it asked for credentials, gave
 * no anonymous token, or named the repository unknown, which is how a registry hides a private one.
 *
 * <p>It is told apart from a registry that could not be reached, or answered with a failure of its own, because
 * the two mean different things to a report. A refusal is an answer about the image, which stays the same on the
 * next run, so a report about images the project names lists the image as unread. A failure says nothing about
 * the image, so a report keeps failing on it rather than reading it as current.
 */
final class RegistryRefusalException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    private final String reason;

    RegistryRefusalException(String reason) {
        super(reason);
        this.reason = reason;
    }

    /**
     * What the registry refused, as the message reads.
     *
     * @return the reason
     */
    String reason() {
        return this.reason;
    }
}

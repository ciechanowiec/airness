package com.example.starter.web;

import java.util.Arrays;
import java.util.Optional;

/**
 * What a page tells a reader it was sent on to after a change, such as that a task was saved or that an
 * email could not be sent. A notice travels in the address of the page as one of these constants, so an
 * address can name only a sentence the application already says.
 */
public enum Notice implements Named {

    /**
     * A record was written.
     */
    CREATED("notice.created"),

    /**
     * A record was changed.
     */
    SAVED("notice.saved"),

    /**
     * A record was removed.
     */
    DELETED("notice.deleted"),

    /**
     * Files were attached to a task.
     */
    ATTACHED("notice.attached"),

    /**
     * A file was taken from a task.
     */
    DETACHED("notice.detached"),

    /**
     * The reader's portrait was changed.
     */
    PORTRAIT_CHANGED("notice.portraitChanged"),

    /**
     * The reader's portrait was removed.
     */
    PORTRAIT_REMOVED("notice.portraitRemoved"),

    /**
     * A test email was sent to the reader's own address.
     */
    TEST_EMAIL_SENT("notice.testEmailSent"),

    /**
     * A test email to the reader's own address could not be sent.
     */
    TEST_EMAIL_FAILED("notice.testEmailFailed", Tone.FAILURE);

    /**
     * The name of the query parameter a notice travels in.
     */
    public static final String PARAMETER = "notice";

    private final String key;

    private final Tone tone;

    Notice(String key) {
        this(key, Tone.SUCCESS);
    }

    Notice(String key, Tone tone) {
        this.key = key;
        this.tone = tone;
    }

    /**
     * Answers the notice a constant name stands for.
     *
     * @param name the name of the constant, as the address carries it
     * @return the notice of that name, and nothing where none carries it
     */
    public static Optional<Notice> named(String name) {
        return Arrays.stream(values()).filter(notice -> notice.name().equals(name)).findFirst();
    }

    /**
     * Answers the redirect that sends a reader on to the given path, telling them this notice.
     *
     * @param path the path of this application the reader is sent on to
     * @return the view name of that redirect
     */
    public String redirect(String path) {
        return "redirect:%s?%s=%s".formatted(path, PARAMETER, this.name());
    }

    /**
     * Answers whether the notice says that what the reader asked for failed, which a page tells them as an
     * alert rather than as a confirmation.
     *
     * @return whether it reports a failure
     */
    public boolean failure() {
        return this.tone == Tone.FAILURE;
    }

    @Override
    public String key() {
        return this.key;
    }

    // Whether a notice confirms what the reader asked for or says it failed.
    private enum Tone {

        SUCCESS,

        FAILURE
    }
}

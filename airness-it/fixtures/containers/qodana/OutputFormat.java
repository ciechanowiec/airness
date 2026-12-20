package org.sample;

/**
 * The shapes a run can report in.
 */
public enum OutputFormat {

    /**
     * Plain text.
     */
    TEXT,

    /**
     * Structured JSON.
     */
    JSON;

    /**
     * Reads a format from its written name.
     *
     * @param name the written name
     * @return the format the name stands for
     */
    public static OutputFormat of(String name) {
        return "json".equals(name) ? JSON : TEXT;
    }
}

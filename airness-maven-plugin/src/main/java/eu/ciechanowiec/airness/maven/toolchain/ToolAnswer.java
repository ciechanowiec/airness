package eu.ciechanowiec.airness.maven.toolchain;

import java.util.Optional;

/**
 * What a tool answered when asked for its release.
 *
 * @param release the release, empty when the tool named none
 * @param reason  why the tool named no release, as it or the attempt to run it said, empty when it named one
 */
record ToolAnswer(Optional<String> release, String reason) {

    /**
     * A tool that named its release.
     *
     * @param release the release
     * @return the answer
     */
    static ToolAnswer named(String release) {
        return new ToolAnswer(Optional.of(release), "");
    }

    /**
     * A tool that named no release.
     *
     * @param reason why, as the tool or the attempt to run it said, or empty when nothing said why
     * @return the answer
     */
    static ToolAnswer silent(String reason) {
        return new ToolAnswer(Optional.empty(), reason);
    }

    /**
     * Ends a sentence about the answer with what the tool said, when it said why it named no release.
     *
     * @param sentence the sentence
     * @return the sentence, followed by the reason when there is one
     */
    String explained(String sentence) {
        return this.reason.isEmpty() ? sentence : sentence + "; it reported: " + this.reason;
    }
}

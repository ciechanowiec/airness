package eu.ciechanowiec.airness.governance.report;

/**
 * The recorded account that covers an advisory: a reason why it doesn't affect the project, or the fact that no release
 * of a container image can fix it yet.
 *
 * @param reason  why the vulnerability can't be exploited in this project, empty for {@link Kind#AWAITING_FIX}
 * @param addedOn the date the account was recorded
 * @param kind    whether the account is a reason at all
 * @param base    the base image the affected package comes from, for {@link Kind#AWAITING_FIX}, and empty otherwise
 * @param fixed   whether the package's distribution has published a fixed version, for {@link Kind#AWAITING_FIX}
 */
public record ReportMitigation(String reason, String addedOn, Kind kind, String base, boolean fixed) {

    /**
     * A reason why the vulnerability can't be exploited in this project.
     *
     * @param reason  the reason
     * @param addedOn the date it was recorded
     */
    public ReportMitigation(String reason, String addedOn) {
        this(reason, addedOn, Kind.RECORDED, "", false);
    }

    /**
     * Reads a reason from the notes of the exception the scanner applied.
     *
     * @param notes the applied exception's notes
     * @return the reason and date the notes record
     */
    public static ReportMitigation of(String notes) {
        SuppressionNotes parsed = SuppressionNotes.parse(notes);
        return new ReportMitigation(parsed.reason(), parsed.addedOn());
    }

    /**
     * A finding no release of an image can fix yet, which the build accepts until one can.
     *
     * @param base    the base image the affected package comes from, empty when the Dockerfile installs it itself
     * @param fixed   whether the package's distribution has published a fixed version
     * @param addedOn the date of the build that found it
     * @return the account
     */
    public static ReportMitigation awaiting(String base, boolean fixed, String addedOn) {
        return new ReportMitigation("", addedOn, Kind.AWAITING_FIX, base, fixed);
    }

    /**
     * Whether an account is a reason.
     */
    public enum Kind {

        /**
         * A recorded reason why the vulnerability doesn't affect the project.
         */
        RECORDED,

        /**
         * No reason: a finding in a container image that no release of the image can fix yet, which the build accepts
         * until one can or its {@link FixDeadline} has passed.
         */
        AWAITING_FIX
    }
}

package eu.ciechanowiec.airness.governance.report;

/**
 * The class the license policy puts a resolved artifact in, from no obligation to none allowed.
 */
public enum LicenseClass {

    /**
     * An admitted license with no copyleft obligation.
     */
    PERMISSIVE,

    /**
     * An admitted license whose copyleft binds only a component used unmodified.
     */
    WEAK_COPYLEFT,

    /**
     * No declared license the policy admits.
     */
    OUTSIDE_POLICY,

    /**
     * The license of a tool the build runs in a container of its own, which the policy doesn't judge.
     */
    NOT_JUDGED
}

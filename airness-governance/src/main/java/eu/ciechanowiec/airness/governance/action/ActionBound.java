package eu.ciechanowiec.airness.governance.action;

import java.time.Duration;
import java.time.Instant;

/**
 * The action freshness bound: how long a newer release may be out, judged at one moment.
 *
 * @param now  the moment every pin of one check is judged at
 * @param days how many days a newer release may be out before a pin fails
 */
record ActionBound(Instant now, int days) {

    // The age floor npm packages wait out too, so no finding asks for a release the public has not seen yet.
    private static final Duration SETTLED = Duration.ofDays(1);

    /**
     * Whether a release has been out longer than the bound allows.
     *
     * @param released when it came out
     * @return whether a pin older than that release fails
     */
    boolean passed(Instant released) {
        return this.deadline(released).isBefore(this.now);
    }

    /**
     * Whether a release has been out long enough to be asked for.
     *
     * @param released when it came out
     * @return whether it is at least a day old
     */
    boolean settled(Instant released) {
        return !released.plus(SETTLED).isAfter(this.now);
    }

    /**
     * Until when a pin older than a release may stay.
     *
     * @param released when the release came out
     * @return the moment after which the pin fails
     */
    Instant deadline(Instant released) {
        return released.plus(Duration.ofDays(this.days));
    }
}

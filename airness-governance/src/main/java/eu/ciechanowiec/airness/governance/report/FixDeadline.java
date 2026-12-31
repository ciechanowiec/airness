package eu.ciechanowiec.airness.governance.report;

import java.time.LocalDate;
import java.util.Optional;
import java.util.Set;
import lombok.experimental.UtilityClass;

/**
 * How long the build accepts a vulnerability in a system package of a container image's base once the distribution has
 * published a fix and no release of the base ships it.
 *
 * <p>The publisher of a base decides when it rebuilds, and one that is slow or has stopped would otherwise keep a
 * known vulnerability accepted forever. The time runs from the day the vulnerability became public, since that is
 * how long an attacker has known it. The age of the base image can't measure it: a reproducible image, such as a
 * distroless one, states 1970 as the time it was made.
 */
@UtilityClass
public final class FixDeadline {

    /**
     * How many days after it became public a vulnerability is still accepted.
     */
    public static final int DAYS = 30;

    /**
     * The severities the limit holds for, as a sentence names them.
     */
    public static final String SEVERITIES = "critical, high or unrated";

    // An unrated vulnerability counts as severe, since nothing says it is harmless.
    private static final Set<ReportSeverity> SEVERE = Set.of(
        ReportSeverity.CRITICAL, ReportSeverity.HIGH, ReportSeverity.UNRATED
    );

    /**
     * The last day a vulnerability is accepted. The day of one without a publication date has always passed, since
     * nothing says it is recent.
     *
     * @param severity  its severity
     * @param published the day it became public, empty when its advisory doesn't say
     * @return the day, empty for a severity without a limit
     */
    public static Optional<LocalDate> of(ReportSeverity severity, Optional<LocalDate> published) {
        return Optional.of(published.map(day -> day.plusDays(DAYS)).orElse(LocalDate.MIN))
            .filter(_ -> SEVERE.contains(severity));
    }
}

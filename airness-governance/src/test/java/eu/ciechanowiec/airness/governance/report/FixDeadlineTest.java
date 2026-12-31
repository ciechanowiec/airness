package eu.ciechanowiec.airness.governance.report;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * A severe vulnerability is accepted until the thirtieth day after it became public, and a milder one without a limit.
 */
class FixDeadlineTest {

    private static final LocalDate PUBLISHED = LocalDate.of(2026, 11, 1);

    @Test
    void endsThirtyDaysAfterASevereVulnerabilityBecamePublic() {
        List.of(ReportSeverity.CRITICAL, ReportSeverity.HIGH, ReportSeverity.UNRATED).forEach(
            severity -> assertEquals(
                Optional.of(LocalDate.of(2026, 12, 1)), FixDeadline.of(severity, Optional.of(PUBLISHED))
            )
        );
    }

    @Test
    void namesEverySeverityWithALimit() {
        List.of(ReportSeverity.values()).forEach(
            severity -> assertEquals(
                FixDeadline.of(severity, Optional.of(PUBLISHED)).isPresent(),
                FixDeadline.SEVERITIES.contains(severity.key())
            )
        );
    }

    @Test
    void hasNoLimitForAMilderVulnerability() {
        List.of(ReportSeverity.MEDIUM, ReportSeverity.LOW).forEach(
            severity -> assertEquals(Optional.empty(), FixDeadline.of(severity, Optional.of(PUBLISHED)))
        );
    }

    @Test
    void hasPassedForAVulnerabilityWithoutAPublicationDate() {
        assertEquals(Optional.of(LocalDate.MIN), FixDeadline.of(ReportSeverity.CRITICAL, Optional.empty()));
    }
}

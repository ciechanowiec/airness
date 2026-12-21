package eu.ciechanowiec.airness.it.browser;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.RepositoryFixtures;
import java.time.Clock;
import java.time.Year;
import java.util.Map;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

// Pages that read the clock, whose specification reads the year it expects from EXPECTED_YEAR: first under the fixed
// verification clock, then under the real one the manifest asks for.
@Tag("browser")
@ResourceLock("browser")
class BrowserClockTest {

    private static final String EXPECTED_YEAR = "EXPECTED_YEAR";
    private static final String FIXED_YEAR = "2100";

    private static final String REAL_CLOCK = """
        import json
        import sys
        from pathlib import Path
        file = Path(sys.argv[1])
        manifest = json.loads(file.read_text())
        manifest['airness']['clock'] = 'real'
        file.write_text(json.dumps(manifest, indent=2) + '\\n')
        """;

    @Test
    void buildServerBrowserAndTestWorkerShareTheFixedYear() {
        assertEquals(0, Fixed.RUN.status(), Fixed.RUN::toString);
    }

    @Test
    void anExplicitRealClockReachesEveryProcess() {
        assertEquals(0, Real.RUN.status(), Real.RUN::toString);
    }

    private static final class Fixed {

        private static final Consumer FIXTURE = BrowserFixtures.committed(
            BrowserFixtures.generated(BrowserFixtures.prepared("browser-clock"), "create-clock-case"),
            "fixed verification clocks"
        );
        private static final Execution RUN = BrowserFixtures.swept(
            FIXTURE, "browser_clock", Map.of(EXPECTED_YEAR, FIXED_YEAR)
        );
    }

    // Reading the fixed fixture initializes its holder whole, so the fixed clock is swept before the manifest asks
    // for the real one.
    private static final class Real {

        private static final Consumer FIXTURE = RepositoryFixtures.required(
            Fixed.FIXTURE, "browser_real_clock_manifest", "python3", "-c", REAL_CLOCK, "package.json"
        );
        private static final Execution RUN = BrowserFixtures.swept(
            BrowserFixtures.committed(FIXTURE, "real verification clocks"), "browser_real_clock",
            Map.of(EXPECTED_YEAR, currentYear())
        );

        // The holder loads right before the real-clock build starts, so the year read here is the year that build
        // runs in, as the specification expects under the real clock.
        private static String currentYear() {
            return String.valueOf(Year.now(Clock.systemUTC()).getValue());
        }
    }
}

package eu.ciechanowiec.airness.maven.npm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.dependency.OwnedCoordinate;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

/**
 * Every resolved release is a day old by its registry, and one that cannot be dated fails rather than passing.
 */
class NpmReleaseAgeTest {

    private static final String WEB = "web";
    private static final String KIT = "kit";
    private static final String FIRST = "1.0.0";
    private static final Instant NOW = Instant.parse("2026-10-24T12:00:00Z");

    private static String ago(Duration age) {
        return NOW.minus(age).toString();
    }

    @Test
    void failsAReleaseYoungerThanADayAndPassesOneOfExactlyADay() {
        Map<String, String> times = Map.of(
            FIRST, ago(Duration.ofDays(1)), "1.0.1", ago(Duration.ofDays(1).minusMillis(1)), "1.0.2",
            ago(Duration.ofHours(5))
        );
        NpmReleaseAge age = NpmReleaseAge.of(
            List.of(
                NpmFreshness.npm(WEB, KIT, FIRST), NpmFreshness.npm(WEB, KIT, "1.0.1"),
                NpmFreshness.npm(WEB, KIT, "1.0.2")
            ), _ -> times, NOW
        );
        assertEquals(3, age.scanned());
        assertEquals(
            List.of(
                "[web] kit@1.0.1 was published 23 hour(s) ago", "[web] kit@1.0.2 was published 5 hour(s) ago"
            ), age.findings().getFirst().offences()
        );
        assertTrue(age.findings().getLast().clean());
    }

    @Test
    void asksOnceForEachPackageOfEachNodeProject() {
        Queue<String> asked = new ConcurrentLinkedQueue<>();
        List<OwnedCoordinate> resolved = List.of(
            NpmFreshness.npm(WEB, KIT, FIRST), NpmFreshness.npm(WEB, KIT, "2.0.0"),
            NpmFreshness.npm(WEB, KIT, "2.0.0"), NpmFreshness.npm("shop", KIT, FIRST)
        );
        NpmReleaseAge age = NpmReleaseAge.of(
            resolved, release -> {
                asked.add(release.owner());
                return Map.of(FIRST, ago(Duration.ofDays(2)), "2.0.0", ago(Duration.ofDays(2)));
            }, NOW
        );
        assertEquals(List.of("shop", WEB), asked.stream().sorted().toList(), "two projects may name two registries");
        assertEquals(3, age.scanned());
        assertTrue(age.findings().stream().allMatch(Findings::clean));
    }

    @Test
    void failsAReleaseItCannotDateWithOneFindingForEachCause() {
        List<OwnedCoordinate> resolved = IntStream.rangeClosed(1, 40)
            .mapToObj(index -> NpmFreshness.npm(WEB, "kit-" + index, FIRST)).toList();
        NpmReleaseAge unreachable = NpmReleaseAge.of(
            resolved, _ -> {
                throw new IllegalStateException("https://npm.corp/ answered 503");
            }, NOW
        );
        assertEquals(
            List.of("[web] kit-1@1.0.0 and 39 more: https://npm.corp/ answered 503"),
            unreachable.findings().getLast().offences()
        );
        NpmReleaseAge undated = NpmReleaseAge.of(
            List.of(NpmFreshness.npm(WEB, "gone", FIRST), NpmFreshness.npm(WEB, "odd", "2.0.0")),
            _ -> Map.of("2.0.0", "yesterday"), NOW
        );
        assertEquals(
            List.of("[web] gone@1.0.0 and 1 more: its registry names no publication time for this version"),
            undated.findings().getLast().offences()
        );
        assertTrue(undated.findings().getFirst().clean(), "a release of no known age is not called young");
        NpmReleaseAge alone = NpmReleaseAge.of(
            List.of(NpmFreshness.npm(WEB, "gone", FIRST)), _ -> Map.of(), NOW
        );
        assertEquals(
            List.of("[web] gone@1.0.0: its registry names no publication time for this version"),
            alone.findings().getLast().offences()
        );
    }

    @Test
    void scansNothingWhereNothingIsResolved() {
        NpmReleaseAge age = NpmReleaseAge.of(List.of(), _ -> Map.of(), NOW);
        assertEquals(0, age.scanned());
        assertTrue(age.findings().stream().allMatch(Findings::clean));
    }
}

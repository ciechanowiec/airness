package eu.ciechanowiec.airness.maven.npm;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.dependency.OwnedCoordinate;
import eu.ciechanowiec.airness.maven.node.project.ReleaseAgeFloor;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Gatherers;

/**
 * The release-age floor over every npm package a node project resolves, dated by the registry pnpm fetched it from.
 *
 * <p>pnpm holds the floor when it resolves a version, and this holds it for the lockfile as it stands, however its
 * versions got there. A release whose publication time cannot be read fails rather than passing as an old one.
 *
 * @param scanned how many releases were asked about
 * @param young   every release younger than the floor
 * @param unread  every reason a publication time could not be read, with the releases it left undated
 */
record NpmReleaseAge(int scanned, List<String> young, List<String> unread) {

    private static final String YOUNG = "npm releases younger than " + ReleaseAgeFloor.AGE.toHours()
        + " hours (pin an older version or wait)";
    private static final String UNREAD = "Publication times that could not be read, so the release-age floor fails"
        + " rather than passing without them";

    NpmReleaseAge {
        young = List.copyOf(young);
        unread = List.copyOf(unread);
    }

    /**
     * Asks when every resolved release was published.
     *
     * @param resolved the resolved releases, each with the node project that resolves it
     * @param times    the publication time of every version of a release's package, throwing when it cannot be read
     * @param now      the instant to measure against
     * @return the result
     */
    static NpmReleaseAge of(
        Collection<OwnedCoordinate> resolved, Function<OwnedCoordinate, Map<String, String>> times, Instant now
    ) {
        Collection<List<OwnedCoordinate>> packages = resolved.stream().distinct().collect(
            Collectors.groupingBy(
                release -> List.of(release.owner(), release.coordinate().artifactId()), LinkedHashMap::new,
                Collectors.toList()
            )
        ).values();
        // The registries bound how many requests are under way at once, so every package is asked about at once.
        List<Dated> dated = packages.stream()
            .gather(Gatherers.mapConcurrent(Math.max(1, packages.size()), releases -> Dated.of(releases, times)))
            .flatMap(List::stream).toList();
        List<String> young = dated.stream().flatMap(release -> release.young(now).stream()).toList();
        Map<String, List<Dated>> undated = dated.stream().filter(release -> release.published().isEmpty())
            .collect(Collectors.groupingBy(Dated::problem, LinkedHashMap::new, Collectors.toList()));
        return new NpmReleaseAge(
            dated.size(), young,
            undated.entrySet().stream().map(entry -> undated(entry.getKey(), entry.getValue())).toList()
        );
    }

    /**
     * The two verdicts: the releases younger than the floor, and the ones that could not be dated.
     *
     * @return the verdicts
     */
    List<Findings> findings() {
        return List.of(new Findings(YOUNG, this.young), new Findings(UNREAD, this.unread));
    }

    // One finding per cause rather than per release, so a registry that cannot be reached reads as one problem.
    private static String undated(String problem, List<Dated> releases) {
        return releases.getFirst().named() + (releases.size() == 1 ? "" : " and " + (releases.size() - 1) + " more")
            + ": " + problem;
    }

    /**
     * One resolved release with its publication time, or why there is none.
     *
     * @param release   the release
     * @param published when its registry says it was published, empty when that could not be read
     * @param problem   why it could not be read, blank when it could
     */
    private record Dated(OwnedCoordinate release, Optional<Instant> published, String problem) {

        static List<Dated> of(List<OwnedCoordinate> releases, Function<OwnedCoordinate, Map<String, String>> times) {
            try {
                Map<String, String> published = times.apply(releases.getFirst());
                return releases.stream().map(release -> of(release, published)).toList();
            } catch (IllegalStateException exception) {
                String problem = String.valueOf(exception.getMessage());
                return releases.stream().map(release -> new Dated(release, Optional.empty(), problem)).toList();
            }
        }

        private static Dated of(OwnedCoordinate release, Map<String, String> published) {
            Optional<Instant> instant = Optional.ofNullable(published.get(release.coordinate().version()))
                .flatMap(Dated::instant);
            return new Dated(
                release, instant, instant.isPresent() ? "" : "its registry names no publication time for this version"
            );
        }

        private static Optional<Instant> instant(String written) {
            try {
                return Optional.of(Instant.parse(written));
            } catch (DateTimeParseException _) {
                return Optional.empty();
            }
        }

        Optional<String> young(Instant now) {
            return this.published.map(instant -> Duration.between(instant, now))
                .filter(age -> age.compareTo(ReleaseAgeFloor.AGE) < 0)
                .map(age -> this.named() + " was published " + age.toHours() + " hour(s) ago");
        }

        String named() {
            return "[%s] %s@%s".formatted(
                this.release.owner(), this.release.coordinate().artifactId(), this.release.coordinate().version()
            );
        }
    }
}

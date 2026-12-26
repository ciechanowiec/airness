package eu.ciechanowiec.airness.maven.cloud;

import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Judges a version of one engine by the support its listing gives the releases.
 *
 * @param engine   the engine
 * @param releases the releases the listing names
 * @param today    the day the build runs on
 */
record EngineSupport(AwsEngine engine, List<ListedRelease> releases, LocalDate today) {

    /**
     * How many months of standard support a version still has to have.
     */
    static final int MONTHS = 6;

    private static final String OPEN = ".x";
    private static final char LEVEL = '.';

    /**
     * Copies the releases, so the judgement cannot change with them.
     *
     * @param engine   the engine
     * @param releases the releases the listing names
     * @param today    the day the build runs on
     */
    EngineSupport {
        releases = List.copyOf(releases);
    }

    /**
     * Judges the support of a version.
     *
     * @param version the version one resource names
     * @return why it fails, what is worth noting about it, or neither
     */
    Verdict judge(EngineVersion version) {
        String subject = "%s: %s %s".formatted(version.location(), this.engine.title(), version.version());
        return this.release(version.listed()).map(release -> this.judge(subject, release)).orElseGet(
            () -> Verdict.noted(subject + ": endoflife.date lists no such version, so its support is unread")
        );
    }

    private Verdict judge(String subject, ListedRelease release) {
        if (this.lasts(release)) {
            return Verdict.PASSED;
        }
        boolean over = !release.beyond(this.today);
        String line = subject + ": standard support " + (over ? "ended" : "ends")
            + release.end().map(day -> " on " + day).orElse("");
        List<String> later = this.later(release);
        return later.isEmpty() ? Verdict.unanswered(over, line + "; no later version is listed yet")
            : Verdict.failed(line + this.repair(later));
    }

    private String repair(List<String> later) {
        return this.engine.offered() ? "; move to " + String.join(" or ", later)
            : "; these are the dates of Valkey itself, so move to a later version ElastiCache offers";
    }

    private boolean lasts(ListedRelease release) {
        return release.beyond(this.today.plusMonths(MONTHS));
    }

    // The major versions a project can move to, the oldest first.
    private List<String> later(ListedRelease release) {
        return this.releases.stream()
            .filter(other -> this.lasts(other) && other.replaces(release))
            .sorted(ListedRelease::compare)
            .map(other -> this.engine.product().flatMap(product -> product.major(other.name())).orElse(other.name()))
            .distinct()
            .toList();
    }

    // The release a version is of: the one it names, the longest listed name it starts with, or else the newest one of
    // the line it names, as 9 names the newest 9.x of a serverless cache.
    private Optional<ListedRelease> release(String version) {
        String line = (version.endsWith(OPEN) ? version.substring(0, version.length() - OPEN.length()) : version)
            + LEVEL;
        return this.releases.stream().filter(release -> release.name().equals(version)).findFirst()
            .or(
                () -> this.releases.stream().filter(release -> line.startsWith(release.name() + LEVEL))
                    .max(Comparator.comparingInt(release -> release.name().length()))
            ).or(
                () -> this.releases.stream().filter(release -> release.name().startsWith(line))
                    .max(ListedRelease::compare)
            );
    }

    /**
     * The verdict over the support of one version.
     *
     * @param offence why it fails
     * @param note    what is worth knowing about it when it doesn't
     */
    record Verdict(Optional<String> offence, Optional<String> note) {

        private static final Verdict PASSED = new Verdict(Optional.empty(), Optional.empty());

        private static Verdict failed(String line) {
            return new Verdict(Optional.of(line), Optional.empty());
        }

        private static Verdict noted(String line) {
            return new Verdict(Optional.empty(), Optional.of(line));
        }

        // Nobody can take a version that isn't offered, so support that only ends soon is noted until one is.
        private static Verdict unanswered(boolean over, String line) {
            return over ? failed(line) : noted(line);
        }
    }
}

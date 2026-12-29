package eu.ciechanowiec.airness.maven.node.project;

import eu.ciechanowiec.airness.maven.HarnessVersions;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;

/**
 * The release-age floor and the settings of a {@code pnpm-workspace.yaml} that make pnpm hold it at install time.
 *
 * <p>No release is installed until it has been public for a day, so a compromised one is usually pulled before
 * anything installs it. A harness package is the exception, because it is the same release as the Maven plugin that
 * runs the build and pins it, so its age adds no protection.
 */
@UtilityClass
public final class ReleaseAgeFloor {

    /**
     * How long a release is public before it is installed.
     */
    public static final Duration AGE = Duration.ofDays(1);

    private static final String MINIMUM = "minimumReleaseAge";
    private static final String STRICT = "minimumReleaseAgeStrict";
    private static final String EXCLUDED = "minimumReleaseAgeExclude";

    /**
     * Every way the workspace file of a node project weakens the floor pnpm holds.
     *
     * @param directory the node project directory, whose workspace file may be missing
     * @return one problem per defect
     */
    public static List<String> problems(Path directory) {
        Path file = directory.resolve(PnpmWorkspace.FILE);
        Map<?, ?> settings = Files.isRegularFile(file) ? PnpmWorkspace.settings(file) : Map.of();
        boolean aged = settings.get(MINIMUM) instanceof Number minutes && minutes.doubleValue() >= AGE.toMinutes();
        boolean strict = Boolean.TRUE.equals(settings.get(STRICT));
        Stream<String> floor = Optional.of(
            MINIMUM + ": must be at least " + AGE.toMinutes() + " (a day, in minutes), so pnpm refuses a release"
                + " younger than that"
        ).filter(_ -> !aged).stream();
        Stream<String> leniency = Optional.of(
            STRICT + ": must be true; without it pnpm installs a release younger than the floor and writes an"
                + " exclusion for it rather than refusing"
        ).filter(_ -> !strict).stream();
        return Stream.of(floor, leniency, exclusions(settings)).flatMap(problems -> problems)
            .map(problem -> PnpmWorkspace.FILE + ' ' + problem).toList();
    }

    private static Stream<String> exclusions(Map<?, ?> settings) {
        Collection<?> excluded = settings.get(EXCLUDED) instanceof Collection<?> entries ? entries : List.of();
        return excluded.stream().map(String::valueOf)
            .filter(entry -> !HarnessVersions.harnessPackage(named(entry)))
            .map(
                entry -> EXCLUDED + ": names " + entry + "; only a harness package may be excluded from the floor, so"
                    + " wait for the release to age instead"
            );
    }

    // An exclusion names a package or one of its versions, name@version, and a scoped name starts with an at sign.
    private static String named(String entry) {
        int version = entry.lastIndexOf('@');
        return version > 0 ? entry.substring(0, version) : entry;
    }
}

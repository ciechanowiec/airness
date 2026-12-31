package eu.ciechanowiec.airness.maven.toolchain;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.maven.toolchain.manifest.ToolchainManifest;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.apache.maven.artifact.versioning.ComparableVersion;

/**
 * The freshness of the toolchain one Airness release pins, against the releases each tool's publisher lists.
 *
 * <p>A release is on a line, the number before its first dot: a Temurin feature, a major release of Maven, Node,
 * pnpm, jq and Docker, a year of Ubuntu. Every tool reports the newest release of its own line and the newest of all,
 * when they are newer than the pin. A pin fails the bound once two newer lines than its own are listed. Temurin, Node
 * and Ubuntu list only their long-term-support lines, so for them that is two newer long-term-support releases. A
 * listing that cannot be read fails the bound for its tool rather than passing it.
 *
 * @param updates  every newer release found, one line each
 * @param trailing every pin the bound fails
 * @param unread   every tool whose listing could not be read, with the reason
 */
public record ToolchainFreshness(List<String> updates, List<String> trailing, List<String> unread) {

    private static final Pattern STABLE = Pattern.compile("\\d+(?:\\.\\d+)*(?:\\+\\d+)?");
    private static final int BOUND = 2;
    private static final String HEADLINE = "Toolchain pins trailing by two newer release lines";
    private static final String UNREAD = "Toolchain release listings that could not be read, so the freshness bound"
        + " fails rather than passing without them";

    /**
     * Copies every list, so the verdict cannot change after it was reached.
     *
     * @param updates  the newer releases
     * @param trailing the pins the bound fails
     * @param unread   the unreadable listings
     */
    public ToolchainFreshness {
        updates = List.copyOf(updates);
        trailing = List.copyOf(trailing);
        unread = List.copyOf(unread);
    }

    /**
     * Holds every tool of the manifest to the releases its publisher lists.
     *
     * @param manifest the toolchain manifest
     * @param releases the releases a tool's publisher lists from its pinned line on, throwing
     *                 {@link IllegalStateException} when the listing cannot be read
     * @return the result
     */
    public static ToolchainFreshness of(
        ToolchainManifest manifest, BiFunction<String, String, List<String>> releases
    ) {
        List<Reading> readings = manifest.tools().stream()
            .map(tool -> Reading.of(tool, manifest.version(tool), releases))
            .toList();
        return new ToolchainFreshness(
            readings.stream().flatMap(reading -> reading.updates().stream()).toList(),
            readings.stream().flatMap(reading -> reading.trailing().stream()).toList(),
            readings.stream().flatMap(reading -> reading.unread().stream()).toList()
        );
    }

    /**
     * The two verdicts: the pins trailing by the bound, and the listings that could not be read.
     *
     * @return the verdicts
     */
    public List<Findings> findings() {
        return List.of(new Findings(HEADLINE, this.trailing), new Findings(UNREAD, this.unread));
    }

    /**
     * The order of a tool's releases: a Temurin build by the JDK's own version order, which places a build number
     * after a plus sign, and every other release as Maven orders versions.
     *
     * @param tool the tool
     * @return the order
     */
    static Comparator<String> order(String tool) {
        return "jdk".equals(tool) ? Comparator.comparing(Runtime.Version::parse)
            : Comparator.comparing(ComparableVersion::new);
    }

    /**
     * The newest stable release on the pin's own line that is newer than the pin.
     *
     * @param tool   the tool
     * @param pinned the pinned release
     * @param listed the releases the tool's publisher lists
     * @return the release, empty when the pin is the newest of its line
     */
    static Optional<String> newestOfLine(String tool, String pinned, List<String> listed) {
        int own = line(pinned);
        return newer(tool, pinned, listed).stream().filter(release -> line(release) == own).max(order(tool));
    }

    private static List<String> newer(String tool, String pinned, List<String> listed) {
        Comparator<String> order = order(tool);
        return listed.stream()
            .filter(release -> STABLE.matcher(release).matches())
            .filter(release -> order.compare(release, pinned) > 0)
            .toList();
    }

    /**
     * The line of a release, the number before its first dot.
     *
     * @param release the release
     * @return the line
     */
    static int line(String release) {
        return Integer.parseInt(release.split("\\D", 2)[0]);
    }

    /**
     * What one tool's listing says about its pin.
     *
     * @param updates  the newer releases, the newest of the pin's line and the newest of all
     * @param trailing the bound's verdict on the pin, empty within it
     * @param unread   why the listing could not be read, empty when it was
     */
    private record Reading(List<String> updates, List<String> trailing, List<String> unread) {

        static Reading of(String tool, String pinned, BiFunction<String, String, List<String>> releases) {
            try {
                return listed(tool, pinned, releases.apply(tool, pinned));
            } catch (IllegalStateException exception) {
                return new Reading(List.of(), List.of(), List.of(tool + ": " + exception.getMessage()));
            }
        }

        private static Reading listed(String tool, String pinned, List<String> listed) {
            List<String> newer = newer(tool, pinned, listed);
            Optional<String> latest = newer.stream().max(order(tool));
            List<String> updates = Stream.concat(newestOfLine(tool, pinned, listed).stream(), latest.stream())
                .distinct()
                .map(release -> "%s %s -> %s".formatted(tool, pinned, release))
                .toList();
            int own = line(pinned);
            long lines = newer.stream().map(ToolchainFreshness::line).filter(other -> other > own).distinct().count();
            List<String> trailing = lines < BOUND ? List.of() : List.of(
                "%s %s trails %d newer release lines, the newest being %s".formatted(
                    tool, pinned, lines, latest.orElseThrow()
                )
            );
            return new Reading(updates, trailing, List.of());
        }
    }
}

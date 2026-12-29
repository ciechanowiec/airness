package eu.ciechanowiec.airness.maven.scanner;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.maven.artifact.versioning.ComparableVersion;

/**
 * The templates the {@code image} gate scans a booted application with, pinned by release and commit.
 *
 * <p>They are no image of a registry, so the report of container updates never sees them, and they are released more
 * often than the engine that runs them, so its updates announce none of theirs.
 *
 * @param release the release, without the {@code v} its tag starts with
 * @param commit  the commit of that release, which is what the gate fetches
 */
public record NucleiTemplates(String release, String commit) {

    /**
     * The name {@code tools.properties} and the release listing know the templates by.
     */
    public static final String NAME = "nuclei-templates";

    private static final Pattern PIN = Pattern.compile("v(\\d+(?:\\.\\d+)+)@([0-9a-f]{40})");

    /**
     * The templates the installed harness pins.
     *
     * @return the pin
     */
    public static NucleiTemplates pinned() {
        return of(ScannerTools.pin(NAME));
    }

    /**
     * Reads a pin.
     *
     * @param pin the pin, such as {@code v10.5.5@<commit>}
     * @return the templates it names
     * @throws IllegalArgumentException when it does not name a release and a full commit
     */
    static NucleiTemplates of(String pin) {
        Matcher matcher = PIN.matcher(pin);
        if (!matcher.matches()) {
            throw new IllegalArgumentException("Not a release of the Nuclei templates and its full commit: " + pin);
        }
        return new NucleiTemplates(matcher.group(1), matcher.group(2));
    }

    /**
     * The update the listed releases offer.
     *
     * @param listed the releases the publisher lists
     * @return the update as the report prints it, empty when the pin is the newest
     */
    public Optional<String> update(List<String> listed) {
        return listed.stream()
            .max(Comparator.comparing(ComparableVersion::new))
            .filter(latest -> new ComparableVersion(latest).compareTo(new ComparableVersion(this.release)) > 0)
            .map(latest -> "nuclei.templates v%s -> v%s".formatted(this.release, latest));
    }
}

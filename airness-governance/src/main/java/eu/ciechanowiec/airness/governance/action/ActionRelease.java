package eu.ciechanowiec.airness.governance.action;

import java.util.Comparator;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.maven.artifact.versioning.ComparableVersion;

/**
 * One stable release of an action, as the tag that names it.
 *
 * <p>A release is a tag that ends in a version of numbers alone, with or without a {@code v}: {@code v6.1.0},
 * {@code 0.33.1}, or {@code setup/v1.2.0} in a repository that releases several actions apart. What stands before
 * the version is its series, and only releases of one series are compared. A tag with anything after the numbers,
 * such as {@code v6-beta} or {@code v2.0.0-rc.1}, is a prerelease or no version, and is no release here. Neither is a
 * tag with a character a name or a path is not written in, because a finding prints a tag for a reader to paste.
 *
 * @param tag     the tag as the repository names it
 * @param commit  the commit the tag points to
 * @param series  what stands before the version, empty for most actions
 * @param version the version, without its {@code v}
 */
public record ActionRelease(String tag, String commit, String series, String version) {

    /**
     * From the oldest version to the newest, and by the tag where one version is tagged twice.
     */
    static final Comparator<ActionRelease> ORDER = Comparator
        .comparing((ActionRelease release) -> new ComparableVersion(release.version()))
        .thenComparing(ActionRelease::tag);

    // A series that starts with a version, or holds one, would make a series of its own out of a prerelease such as
    // v2.0.0-rc-1.
    private static final Pattern RELEASE = Pattern.compile(
        "(?<series>|(?!v?\\d)(?!.*\\d\\.\\d.*[_@+/-])[0-9A-Za-z_.@+/-]*[_@+/-])v?(?<version>\\d+(?:\\.\\d+)*)"
    );

    /**
     * Reads a tag as a release.
     *
     * @param tag    the tag
     * @param commit the commit it points to
     * @return the release, empty when the tag names no stable version
     */
    static Optional<ActionRelease> of(String tag, String commit) {
        Matcher matched = RELEASE.matcher(tag);
        return matched.matches()
            ? Optional.of(new ActionRelease(tag, commit, matched.group("series"), matched.group("version")))
            : Optional.empty();
    }

    /**
     * Whether another release refines this one and was made of the same commit, which makes this tag an alias its
     * publisher moves from release to release, as {@code v6} is moved once {@code v6.1.0} is out. A refinement of
     * another commit, such as {@code v1.2.4.1} after {@code v1.2.4}, leaves this tag a release of its own.
     *
     * @param other the other release
     * @return whether this tag only repeats the other release
     */
    boolean aliasOf(ActionRelease other) {
        return this.series.equals(other.series()) && this.commit.equals(other.commit())
            && other.version().startsWith(this.version + '.');
    }
}

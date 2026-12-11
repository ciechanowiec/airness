package eu.ciechanowiec.airness.governance.container;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.maven.artifact.versioning.ComparableVersion;

/**
 * A base-image tag read as a version and the variant written after it, as {@code 26.13.1-alpine},
 * {@code 25.0.5_8-jre-alpine-3.24} or {@code 3.13.2-slim-bookworm} are.
 *
 * <p>A newer release of a base is the same variant at a higher version within the same major version: the
 * variant decides the distribution and what the image holds, and a new major version is a change somebody
 * decides on rather than a repair. A build number written after an underscore, as Temurin's {@code _8}, is part
 * of the version.
 *
 * @param raw     the tag as written
 * @param version the version, with any build number
 * @param variant everything after the version, empty for a bare version
 */
record VariantTag(String raw, String version, String variant) {

    private static final Pattern TAG = Pattern.compile(
        "^(?<version>v?[0-9]+(?:[.][0-9]+)*(?:_[0-9]+)?)(?<variant>(?:[-_][^0-9].*)?)$"
    );
    private static final Pattern MAJOR = Pattern.compile("^v?(?<major>[0-9]+)");
    private static final char LEVEL = '.';
    private static final char BUILD = '_';
    private static final String PREFIX = "v";
    private static final String CENTURY = "20";
    private static final int YEAR_LENGTH = 4;

    /**
     * Reads a tag that starts with a version.
     *
     * @param raw the tag
     * @return the tag, empty for one that starts with no version, such as {@code bookworm}
     */
    static Optional<VariantTag> from(String raw) {
        Matcher matched = TAG.matcher(raw);
        return matched.matches()
            ? Optional.of(new VariantTag(raw, matched.group("version"), matched.group("variant")))
            : Optional.empty();
    }

    /**
     * Whether the tag names one release rather than a line that moves, which a newer release can replace: a
     * version with a minor level or a build number, as {@code 26.8.2-alpine}, where {@code 26-alpine} moves.
     *
     * @return whether the version has more than its major level
     */
    boolean release() {
        return this.version.indexOf(LEVEL) >= 0 || this.version.indexOf(BUILD) >= 0;
    }

    /**
     * Whether the other tag is a newer release of the same variant within this tag's major version.
     *
     * @param other a tag the registry holds
     * @return whether it can replace this one as a repair
     */
    boolean replacedBy(VariantTag other) {
        return this.variant.equals(other.variant()) && this.sameMajor(other)
            && this.prefixed() == other.prefixed() && this.compareVersion(other) < 0;
    }

    /**
     * Whether the other tag is written in this tag's scheme: the same variant, the same {@code v} prefix, as many
     * version levels, a build number where this one has one, and a leading year where this one leads with one.
     *
     * <p>The scheme keeps a release apart from the moving tags a registry publishes beside it: {@code 7.2} moves
     * with every {@code 7.2.x}, so it is no release that replaces {@code 7.2.5}.
     *
     * @param other a tag the registry holds
     * @return whether the two are releases of one line of tags
     */
    boolean sameScheme(VariantTag other) {
        return this.variant.equals(other.variant()) && this.prefixed() == other.prefixed() && this.sameDigits(other);
    }

    // Whether the version numbers of the two tags are written alike: as many levels, a build number or none, and
    // a calendar year or none.
    private boolean sameDigits(VariantTag other) {
        return this.levels() == other.levels() && this.built() == other.built() && this.calendar() == other.calendar();
    }

    /**
     * Whether the other tag shares this tag's major version.
     *
     * @param other a tag the registry holds
     * @return whether both lead with the same major version
     */
    boolean sameMajor(VariantTag other) {
        return this.major().equals(other.major());
    }

    /**
     * Orders two tags by their versions alone.
     *
     * @param other the other tag
     * @return a negative number when this version is lower
     */
    int compareVersion(VariantTag other) {
        return comparable(this.version).compareTo(comparable(other.version()));
    }

    private boolean prefixed() {
        return this.version.startsWith(PREFIX);
    }

    private long levels() {
        String numbered = this.built() ? this.version.substring(0, this.version.indexOf(BUILD)) : this.version;
        return numbered.chars().filter(character -> character == LEVEL).count();
    }

    private boolean built() {
        return this.version.indexOf(BUILD) >= 0;
    }

    private boolean calendar() {
        String major = this.major();
        return major.length() == YEAR_LENGTH && major.startsWith(CENTURY);
    }

    private String major() {
        Matcher matched = MAJOR.matcher(this.version);
        return matched.find() ? matched.group("major") : this.version;
    }

    private static ComparableVersion comparable(String version) {
        return new ComparableVersion(version.replace(BUILD, LEVEL));
    }
}

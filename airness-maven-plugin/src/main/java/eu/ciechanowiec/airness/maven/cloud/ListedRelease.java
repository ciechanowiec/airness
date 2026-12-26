package eu.ciechanowiec.airness.maven.cloud;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.LocalDate;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.maven.artifact.versioning.ComparableVersion;

/**
 * One release of an engine as endoflife.date lists it.
 *
 * @param name  the release, such as {@code 18}, {@code 1.37} or {@code nodejs26.x}
 * @param end   the last day of standard support, empty when none is announced
 * @param ended whether standard support is over
 */
record ListedRelease(String name, Optional<LocalDate> end, boolean ended) {

    private static final Pattern PARTS = Pattern.compile("^(?<family>[a-z]*)[^\\d]*(?<number>\\d+(?:\\.\\d+)*)?");

    /**
     * Reads a release of a listing.
     *
     * @param release the release
     * @param support the field that holds its support, as {@link AwsEngine#support()} names it
     * @return the release
     */
    static ListedRelease from(JsonNode release, String support) {
        String title = support.substring(0, 1).toUpperCase(Locale.ROOT) + support.substring(1);
        return new ListedRelease(
            release.path("name").asText(),
            Optional.of(release.path(support + "From")).filter(JsonNode::isTextual).map(JsonNode::asText)
                .map(LocalDate::parse),
            release.path("is" + title).asBoolean()
        );
    }

    /**
     * Whether standard support lasts beyond a day.
     *
     * @param day the day
     * @return whether it does, as far as anything is announced
     */
    boolean beyond(LocalDate day) {
        return !this.ended && this.end.filter(last -> !last.isAfter(day)).isEmpty();
    }

    /**
     * Whether a project can move from another release to this one: it is of the same language, for a Lambda runtime,
     * and not older.
     *
     * @param other the release the project names
     * @return whether this one can replace it
     */
    boolean replaces(ListedRelease other) {
        return !this.name.equals(other.name) && this.part("family").equals(other.part("family"))
            && this.compare(other) >= 0;
    }

    /**
     * Orders two releases by their numbers.
     *
     * @param other the other release
     * @return a negative number when this one is lower
     */
    int compare(ListedRelease other) {
        return new ComparableVersion(this.part("number")).compareTo(new ComparableVersion(other.part("number")));
    }

    private String part(String group) {
        Matcher parts = PARTS.matcher(this.name);
        return parts.find() ? Optional.ofNullable(parts.group(group)).orElse("0") : "";
    }
}

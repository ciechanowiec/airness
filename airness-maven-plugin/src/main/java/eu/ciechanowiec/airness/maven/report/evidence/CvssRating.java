package eu.ciechanowiec.airness.maven.report.evidence;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;
import us.springett.cvss.Cvss;
import us.springett.cvss.MalformedVectorException;

/**
 * The qualitative severity a CVSS 3.0, 3.1 or 4.0 vector rates.
 *
 * <p>An advisory database that publishes only a vector, as a distribution's tracker does, still rates the
 * advisory: the base metrics of the vector determine the base score, and the score the rating.
 */
@UtilityClass
final class CvssRating {

    // Every version from 3.0 on opens its vectors with its name. A version 2 vector has no such prefix, and its scale
    // knows no critical rating.
    private static final String PREFIX = "CVSS:";
    // The base metrics of version 4. Its score, unlike that of version 3, also counts the optional metrics a vector
    // carries, such as that no exploit was known when it was written, which goes stale.
    private static final String VERSION_4 = "CVSS:4.0";
    private static final Set<String> BASE_4 = Set.of(
        "AV", "AC", "AT", "PR", "UI", "VC", "VI", "VA", "SC", "SI", "SA"
    );
    private static final String METRIC = "/";
    private static final double CRITICAL = 9.0;
    private static final double HIGH = 7.0;
    private static final double MEDIUM = 4.0;
    private static final double LOW = 0.1;
    // Each rating with the lowest score it starts at, highest first.
    private static final List<Map.Entry<Double, String>> RATINGS = List.of(
        Map.entry(CRITICAL, "CRITICAL"), Map.entry(HIGH, "HIGH"), Map.entry(MEDIUM, "MEDIUM"), Map.entry(LOW, "LOW")
    );

    /**
     * Rates a vector.
     *
     * @param vector such as {@code CVSS:3.1/AV:N/AC:L/PR:N/UI:N/S:U/C:H/I:H/A:H}
     * @return {@code CRITICAL}, {@code HIGH}, {@code MEDIUM}, {@code LOW} or {@code NONE}, or empty for a vector
     *         that is not a complete one of these versions
     */
    static Optional<String> of(String vector) {
        return Optional.of(vector).filter(text -> text.startsWith(PREFIX)).flatMap(CvssRating::score)
            .map(CvssRating::qualitative);
    }

    private static Optional<Double> score(String vector) {
        try {
            return Optional.of(Cvss.fromVector(base(vector)).calculateScore().getBaseScore());
        } catch (MalformedVectorException _) {
            return Optional.empty();
        }
    }

    private static String base(String vector) {
        return vector.startsWith(VERSION_4) ? Stream.of(vector.split(METRIC, -1))
            .filter(part -> VERSION_4.equals(part) || BASE_4.contains(part.split(":", 2)[0]))
            .collect(Collectors.joining(METRIC)) : vector;
    }

    private static String qualitative(double score) {
        return RATINGS.stream().filter(rating -> score >= rating.getKey()).map(Map.Entry::getValue).findFirst()
            .orElse("NONE");
    }
}

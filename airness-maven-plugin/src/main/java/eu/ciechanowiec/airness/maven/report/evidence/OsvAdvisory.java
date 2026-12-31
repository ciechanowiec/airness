package eu.ciechanowiec.airness.maven.report.evidence;

import com.fasterxml.jackson.databind.JsonNode;
import eu.ciechanowiec.airness.governance.report.ReportAdvisory;
import eu.ciechanowiec.airness.governance.report.ReportSeverity;
import eu.ciechanowiec.airness.governance.report.SuppressionNotes;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * An OSV finding with the canonical identifier and aliases its database actually supplied.
 *
 * @param advisory    the report finding
 * @param identifiers the canonical identifier and its aliases
 * @param fixed       whether the database names a version that fixes the package asked about
 * @param published   the day the advisory became public, empty when the database doesn't say
 */
public record OsvAdvisory(
    ReportAdvisory advisory, Set<String> identifiers, boolean fixed, Optional<LocalDate> published
) {

    private static final Pattern LEAD_IN = Pattern.compile("^(?:Issue|Problem) (?:summary|description):\\s*");

    public OsvAdvisory {
        identifiers = Set.copyOf(identifiers);
    }

    /**
     * Reads an advisory OSV reported for a package named by its package URL.
     *
     * @param vulnerability the advisory as OSV wrote it
     * @param purl          the package URL of the affected package
     * @param module        the module the package belongs to
     * @return the advisory
     */
    public static OsvAdvisory of(JsonNode vulnerability, String purl, String module) {
        return of(vulnerability, OsvQuery.purl(purl), module);
    }

    /**
     * Reads an advisory OSV reported for the package a query named.
     *
     * @param vulnerability the advisory as OSV wrote it
     * @param query         the query that found it
     * @param module        the module the package belongs to
     * @return the advisory
     */
    public static OsvAdvisory of(JsonNode vulnerability, OsvQuery query, String module) {
        String identity = ReportJson.required(vulnerability, "id");
        String summary = vulnerability.path("summary").asText();
        String description = summary.isBlank() ? details(vulnerability.path("details").asText()) : summary;
        String severity = Optional.of(vulnerability.path("database_specific").path("severity").asText())
            .filter(text -> !text.isBlank()).or(() -> distribution(vulnerability)).or(() -> vector(vulnerability))
            .orElse("Unknown");
        // A distribution's advisory names the CVEs it answers as upstream advisories rather than as aliases.
        Set<String> identifiers = Stream.concat(
            Stream.of(identity), Stream.concat(
                vulnerability.path("aliases").valueStream(), vulnerability.path("upstream").valueStream()
            ).filter(JsonNode::isTextual).map(JsonNode::asText)
        ).collect(Collectors.toUnmodifiableSet());
        return new OsvAdvisory(
            new ReportAdvisory(
                identity, severity, query.artifact(), List.of(module), description, Optional.empty(),
                identifiers.stream().filter(name -> !name.equals(identity)).sorted().toList()
            ),
            identifiers, query.fixedIn(vulnerability), published(vulnerability)
        );
    }

    /**
     * This finding with a rating, where its own advisory has none and another one rates the same vulnerability. A
     * distribution's notice, such as a USN or a DSA, carries no rating and names the vulnerabilities it answers, each
     * of which has an advisory of its own that does.
     *
     * @param findings the findings of the same package
     * @return this finding, rated as the most severe of the findings it shares an identifier with
     */
    OsvAdvisory rated(Collection<OsvAdvisory> findings) {
        if (this.advisory.level() != ReportSeverity.UNRATED) {
            return this;
        }
        return findings.stream().filter(other -> !Collections.disjoint(other.identifiers, this.identifiers))
            .map(OsvAdvisory::advisory).filter(other -> other.level() != ReportSeverity.UNRATED)
            .min(Comparator.comparing(ReportAdvisory::level)).map(this::rated).orElse(this);
    }

    private OsvAdvisory rated(ReportAdvisory rating) {
        return new OsvAdvisory(
            new ReportAdvisory(
                this.advisory.identity(), rating.severity(), this.advisory.artifact(), this.advisory.modules(),
                this.advisory.description(), this.advisory.mitigation(), this.advisory.aliases()
            ), this.identifiers, this.fixed, this.published
        );
    }

    private static Optional<LocalDate> published(JsonNode vulnerability) {
        return Optional.of(vulnerability.path("published").asText()).filter(moment -> !moment.isBlank())
            .map(moment -> Instant.parse(moment).atZone(ZoneOffset.UTC).toLocalDate());
    }

    // An advisory without a summary describes itself in its details, wrapped at a fixed width as a terminal shows
    // it. The lines are joined into the text they wrap, and a lead-in such as "Issue summary:" is dropped, so the
    // first sentence reads whole.
    private static String details(String details) {
        String joined = SuppressionNotes.normalized(details);
        return LEAD_IN.matcher(joined).replaceFirst("");
    }

    // A distribution's tracker publishes a CVSS vector rather than a rating, and the vector determines the rating. Of
    // vectors of several versions, the most severe rating counts.
    private static Optional<String> vector(JsonNode vulnerability) {
        return vulnerability.path("severity").valueStream().map(entry -> entry.path("score").asText())
            .map(CvssRating::of).flatMap(Optional::stream).min(Comparator.comparing(ReportSeverity::of));
    }

    // Ubuntu rates its own advisories, as low, medium, high or critical, under a severity of its own type.
    private static Optional<String> distribution(JsonNode vulnerability) {
        return vulnerability.path("severity").valueStream()
            .filter(entry -> "Ubuntu".equals(entry.path("type").asText()))
            .map(entry -> entry.path("score").asText().toUpperCase(Locale.ROOT)).filter(score -> !score.isBlank())
            .findFirst();
    }
}

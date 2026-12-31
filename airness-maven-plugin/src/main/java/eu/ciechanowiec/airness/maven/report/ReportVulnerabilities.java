package eu.ciechanowiec.airness.maven.report;

import com.fasterxml.jackson.databind.JsonNode;
import eu.ciechanowiec.airness.governance.report.ReportAdvisory;
import eu.ciechanowiec.airness.governance.report.ReportMitigation;
import eu.ciechanowiec.airness.maven.report.evidence.ReportJson;
import eu.ciechanowiec.airness.maven.report.evidence.ReportLicenses;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;

/**
 * Reads Dependency-Check's evaluated findings, including the exceptions it actually applied.
 */
@UtilityClass
final class ReportVulnerabilities {

    private static final String MODIFIED = "NVD API Last Modified";
    private static final String ERRORS = "analysisExceptions";

    static List<ReportAdvisory> read(Path file, Instant started) {
        JsonNode document = ReportJson.read(file);
        JsonNode project = document.path("projectInfo");
        ReportLicenses.current(ReportJson.required(project, "reportDate"), started);
        JsonNode scan = document.path("scanInfo");
        JsonNode dependencies = document.path("dependencies");
        if (!dependencies.isArray() || !scan.path(ERRORS).isEmpty()) {
            throw new IllegalStateException("Incomplete vulnerability evidence: " + file);
        }
        return dependencies.valueStream().flatMap(ReportVulnerabilities::advisories).toList();
    }

    /**
     * The state of the National Vulnerability Database a scan read, which is when that database last changed before it,
     * rather than when the scan ran.
     *
     * @param file the scan
     * @return the moment, as ISO 8601 writes it
     * @throws IllegalStateException when the scan doesn't state it
     */
    static String state(Path file) {
        return ReportJson.read(file).path("scanInfo").path("dataSource").valueStream()
            .filter(source -> MODIFIED.equals(source.path("name").asText())).map(source -> source.path("timestamp"))
            .map(JsonNode::asText).filter(moment -> !moment.isBlank()).findFirst().orElseThrow(
                () -> new IllegalStateException("The vulnerability scan doesn't state the age of its data: " + file)
            );
    }

    private static Stream<ReportAdvisory> advisories(JsonNode dependency) {
        String artifact = dependency.path("packages").valueStream().map(entry -> entry.path("id").asText())
            .findFirst().orElseGet(() -> ReportJson.required(dependency, "fileName"));
        return Stream.concat(
            dependency.path("vulnerabilities").valueStream().map(
                entry -> advisory(entry, artifact, Optional.empty())
            ),
            dependency.path("suppressedVulnerabilities").valueStream().map(
                entry -> advisory(entry, artifact, Optional.of(ReportMitigation.of(entry.path("notes").asText())))
            )
        );
    }

    private static String severity(JsonNode entry) {
        JsonNode fourth = entry.path("cvssv4");
        JsonNode third = entry.path("cvssv3");
        JsonNode second = entry.path("cvssv2");
        return Stream.of(
            entry.path("severity"), fourth.path("baseSeverity"), third.path("baseSeverity"), second.path("severity")
        ).filter(JsonNode::isTextual).map(JsonNode::asText).filter(value -> !value.isBlank())
            .findFirst().orElse("Unknown");
    }

    private static ReportAdvisory advisory(JsonNode entry, String artifact, Optional<ReportMitigation> mitigation) {
        return new ReportAdvisory(
            ReportJson.required(entry, "name"), severity(entry), artifact, entry.path("description").asText(),
            mitigation, List.of()
        );
    }
}

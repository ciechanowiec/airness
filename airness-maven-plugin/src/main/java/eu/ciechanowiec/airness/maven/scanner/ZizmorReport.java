package eu.ciechanowiec.airness.maven.scanner;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import lombok.experimental.UtilityClass;

/**
 * Reads the JSON report of zizmor and keeps the findings of the audits the harness enforces.
 *
 * <p>The audits are chosen by name, because a confidence threshold would drop most findings of {@code artipacked},
 * which zizmor rates as low confidence unless a later step uploads the workspace. Those left out repeat a rule of the
 * harness, as the audits of action pins do, or report correct workflows, and no project can suppress a finding.
 */
@UtilityClass
final class ZizmorReport {

    /**
     * The audits whose findings fail the build.
     */
    static final Set<String> ENFORCED = Set.of(
        "artipacked", "bot-conditions", "dangerous-triggers", "excessive-permissions", "secrets-inherit"
    );
    /**
     * The codes zizmor exits with when it has findings, one for each severity. Neither its own failures, which
     * exit with 1, 2 and 3, nor a failure of Docker uses any of them.
     */
    static final Set<Integer> FINDINGS_CODES = Set.of(11, 12, 13, 14);
    private static final String SYMBOLIC = "symbolic";
    private static final String KIND = "kind";
    private static final String PRIMARY = "Primary";

    /**
     * The enforced findings of one report.
     *
     * @param report the report zizmor wrote
     * @param exit   the code zizmor exited with, which agrees with the report or the scan did not complete
     * @return one line per finding, as path, line, audit, description and annotation
     * @throws IOException when the report is missing or malformed, or disagrees with the exit code
     */
    static List<String> read(Path report, int exit) throws IOException {
        List<String> findings = new ArrayList<>();
        for (JsonNode finding : evidence(report, exit)) {
            String audit = ScannerJson.text(finding, "ident");
            if (ENFORCED.contains(audit)) {
                findings.add(line(finding, audit));
            }
        }
        return List.copyOf(findings);
    }

    private static JsonNode evidence(Path report, int exit) throws IOException {
        boolean clean = exit == 0;
        boolean completed = clean || FINDINGS_CODES.contains(exit);
        if (!completed) {
            throw new IOException("zizmor failed with exit " + exit + "; see " + report + ".log");
        }
        JsonNode findings = ScannerJson.read(report);
        boolean agrees = findings.isArray() && findings.isEmpty() == clean;
        if (!agrees) {
            throw new IOException("zizmor exit " + exit + " disagrees with evidence at " + report);
        }
        return findings;
    }

    private static String line(JsonNode finding, String audit) throws IOException {
        JsonNode location = primary(finding);
        JsonNode symbolic = location.path(SYMBOLIC);
        // zizmor counts rows from zero.
        int row = ScannerJson.integer(location.path("concrete").path("location").path("start_point"), "row") + 1;
        return "%s:%d [%s] %s: %s".formatted(
            ScannerJson.text(symbolic.path("key").path("Local"), "verbatim_path"), row, audit,
            ScannerJson.text(finding, "desc"), ScannerJson.text(symbolic, "annotation")
        );
    }

    private static JsonNode primary(JsonNode finding) throws IOException {
        for (JsonNode location : ScannerJson.array(finding, "locations")) {
            if (PRIMARY.equals(location.path(SYMBOLIC).path(KIND).asText())) {
                return location;
            }
        }
        throw new IOException("A zizmor finding names no primary location: " + finding.path("ident"));
    }
}

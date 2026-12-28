package eu.ciechanowiec.airness.maven.scanner;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Verifies which zizmor findings fail a build, and that a scan that did not complete never reads as clean.
 */
class ZizmorReportTest {

    private static final int FINDINGS = 13;
    private static final String FINDING = """
        {"ident":"%s","desc":"spoofable check","locations":[
          {"symbolic":{"key":{"Local":{"verbatim_path":".github/workflows/ci.yml"}},"annotation":"this job",
                       "kind":"Related"},
           "concrete":{"location":{"start_point":{"row":3,"column":2}}}},
          {"symbolic":{"key":{"Local":{"verbatim_path":".github/workflows/ci.yml"}},"annotation":"may be spoofed",
                       "kind":"%s"},
           "concrete":{"location":{"start_point":{"row":5,"column":8}}}}]}
        """;

    @Test
    void namesTheLineThePrimaryLocationOfAFindingStandsOn(@TempDir Path directory) {
        assertEquals(
            List.of(".github/workflows/ci.yml:6 [bot-conditions] spoofable check: may be spoofed"),
            read(directory, "[" + FINDING.formatted("bot-conditions", "Primary") + "]", FINDINGS),
            "zizmor counts rows from zero, and a related location is only context"
        );
    }

    @Test
    void keepsOnlyTheFindingsOfTheEnforcedAudits(@TempDir Path directory) {
        String findings = String.join(
            ",", FINDING.formatted("self-repository", "Primary"), FINDING.formatted("secrets-inherit", "Primary")
        );
        assertEquals(
            List.of(".github/workflows/ci.yml:6 [secrets-inherit] spoofable check: may be spoofed"),
            read(directory, "[" + findings + "]", FINDINGS)
        );
        assertEquals(
            Set.of("artipacked", "bot-conditions", "dangerous-triggers", "excessive-permissions", "secrets-inherit"),
            ZizmorReport.ENFORCED
        );
    }

    @Test
    void readsAnEmptyReportOfASuccessfulScanAsClean(@TempDir Path directory) {
        assertEquals(List.of(), read(directory, "[]", 0));
    }

    @Test
    void acceptsNoCodeOfAFailureAsFindings(@TempDir Path directory) {
        String finding = "[" + FINDING.formatted("bot-conditions", "Primary") + "]";
        assertAll(
            IntStream.of(1, 2, 3, 125, 126, 127).mapToObj(
                exit -> () -> assertThrows(IOException.class, () -> read(directory, finding, exit), "exit " + exit)
            )
        );
        assertEquals(Set.of(11, 12, 13, 14), ZizmorReport.FINDINGS_CODES, "one code for each severity");
    }

    @Test
    void refusesAReportThatDisagreesWithTheExitCode(@TempDir Path directory) {
        String finding = "[" + FINDING.formatted("bot-conditions", "Primary") + "]";
        assertThrows(IOException.class, () -> read(directory, finding, 0), "findings under a success");
        assertThrows(IOException.class, () -> read(directory, "[]", FINDINGS), "no finding under a findings code");
    }

    @Test
    void refusesAMisshapenReport(@TempDir Path directory) {
        assertThrows(IOException.class, () -> read(directory, "{\"findings\":[]}", FINDINGS), "an object is no report");
        assertThrows(
            IOException.class, () -> read(directory, "[{\"desc\":\"unnamed\"}]", FINDINGS), "no audit, no finding"
        );
        assertThrows(
            IOException.class,
            () -> read(directory, "[" + FINDING.formatted("bot-conditions", "Related") + "]", FINDINGS),
            "a finding without a primary location names no line"
        );
    }

    @Test
    void scansOfflineAndReadsNothingThatSilencesAFinding() {
        assertTrue(
            ZizmorMojo.OPTIONS.containsAll(List.of("--offline", "--no-config", "--no-ignores", "--strict-collection"))
        );
    }

    @Test
    void scansUnderThePersonaThatReportsTheBroadPermissionsOfASingleJob() {
        assertTrue(ZizmorMojo.OPTIONS.contains("--persona=pedantic"));
    }

    @SneakyThrows
    private static List<String> read(Path directory, String report, int exit) {
        return ZizmorReport.read(Files.writeString(directory.resolve("report.json"), report), exit);
    }
}

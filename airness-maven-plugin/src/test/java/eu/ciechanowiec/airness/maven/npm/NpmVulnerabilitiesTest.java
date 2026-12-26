package eu.ciechanowiec.airness.maven.npm;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import eu.ciechanowiec.airness.maven.NpmFixture;
import eu.ciechanowiec.airness.maven.report.evidence.OsvScan;
import eu.ciechanowiec.airness.maven.report.evidence.OsvStub;
import eu.ciechanowiec.airness.maven.report.evidence.ReportJson;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A vulnerable npm package fails under the node project that resolves it unless that project explains the advisory,
 * and an explanation that covers nothing yet is left to the compliance report.
 */
class NpmVulnerabilitiesTest {

    private static final String LEFT_PAD = "pkg:npm/left-pad@1.3.0";
    private static final String ID = "GHSA-0000-0000-0001";

    @TempDir
    private Path directory;
    private final OsvStub osv;

    NpmVulnerabilitiesTest() {
        this.osv = new OsvStub();
    }

    @BeforeEach
    void list() {
        this.osv.lists(
            LEFT_PAD, ID,
            "{\"id\": \"GHSA-0000-0000-0001\", \"summary\": \"Prototype pollution\","
                + " \"database_specific\": {\"severity\": \"HIGH\"}}"
        );
    }

    @AfterEach
    void stop() {
        this.osv.close();
    }

    private List<NpmEvidence> evidence() {
        return NpmEvidence.of(NpmFixture.module(this.directory, true));
    }

    private List<String> offences(List<NpmEvidence> evidence) {
        return NpmVulnerabilities.of(evidence, this.osv.scan(), "shop").findings().getFirst().offences();
    }

    @Test
    void namesThePackageAndTheAdvisoryUnderItsNodeProject() {
        List<NpmEvidence> evidence = this.evidence();
        assertAll(
            () -> assertEquals(
                List.of(
                    "com.example:shop:pom:1 node project web: pkg:npm/left-pad@1.3.0: GHSA-0000-0000-0001 (HIGH):"
                        + " Prototype pollution"
                ),
                this.offences(evidence)
            ),
            () -> assertEquals(
                List.of("pkg:npm/%40esbuild/linux-x64@0.25.0", "pkg:npm/%40scope/kit@2.0.0", LEFT_PAD), this.osv
                    .asked(),
                "every resolved package is asked about, one limited to another platform included"
            )
        );
    }

    @Test
    @SneakyThrows
    void passesAnExplainedAdvisoryAndLeavesAnUnusedEntryToTheReport() {
        List<NpmEvidence> evidence = this.evidence();
        List<Map<String, String>> entries = Stream.of(ID, "CVE-2026-0001").map(
            advisory -> Map.of(
                "package", "left-pad", "advisory", advisory, "reason", "Only the build pads.",
                "mitigation", "Remove it with the next release.", "addedOn", "2026-12-26"
            )
        ).toList();
        Files.writeString(
            this.directory.resolve("web/package.json"),
            ReportJson.encode(Map.of("airness", Map.of("vulnerabilityAllowlist", entries)))
        );
        assertEquals(List.of(), this.offences(evidence));
    }

    @Test
    void failsWithoutAnInventoryOrADatabase() {
        List<NpmEvidence> evidence = this.evidence();
        OsvScan unreachable = OsvScan.of("http://127.0.0.1:9/");
        NpmEvidence web = evidence.getFirst();
        List<NpmEvidence> bare = List.of(
            new NpmEvidence(web.module(), web.key(), web.directory(), this.directory.resolve("bare"))
        );
        assertAll(
            () -> assertThrows(IllegalStateException.class, () -> NpmVulnerabilities.of(evidence, unreachable, "shop")),
            () -> assertThrows(IllegalStateException.class, () -> this.offences(bare))
        );
    }
}

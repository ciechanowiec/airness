package eu.ciechanowiec.airness.maven.report;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.report.ReportAdvisory;
import eu.ciechanowiec.airness.governance.report.SuppressionEntry;
import eu.ciechanowiec.airness.maven.image.DevContainer;
import eu.ciechanowiec.airness.maven.image.ImageInventory;
import eu.ciechanowiec.airness.maven.report.evidence.ImageDocuments;
import eu.ciechanowiec.airness.maven.report.evidence.OsvStub;
import eu.ciechanowiec.airness.maven.report.evidence.ReportModule;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The dev container is judged where the repository runs the one Airness lists, an entry of the document at the root
 * excusing a finding, and its findings join the first module's.
 */
class DevContainerReportTest {

    private static final String IMAGE = "ghcr.io/ciechanowiec/airness-devcontainer:0123456789abcdef";
    private static final String UNDICI_URL = "pkg:npm/undici@6.28.0";
    private static final String GLOB_URL = "pkg:npm/glob@13.0.6";
    private static final String UNDICI_ADVISORY = "GHSA-undici";
    private static final String GLOB_ADVISORY = "GHSA-glob";
    private static final DevContainer CONTAINER = new DevContainer(
        IMAGE, ImageInventory.of(
            ImageDocuments.document(
                "alpine", "3.24.1", ImageDocuments.npm("undici", "6.28.0"),
                ImageDocuments.npm("glob", "13.0.6")
            )
        ), List.of(
            new SuppressionEntry(
                Optional.of(UNDICI_URL), List.of("GHSA-gone"),
                "Fixed by the refresh. Added 2026-12-13. Mitigation: The refresh installed the fix."
            )
        )
    );
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 13);
    private static final String ENTRY = """
        <suppress>
            <notes>Only the build runs it. Added 2026-12-13. Mitigation: The next release.</notes>
            <packageUrl>%s</packageUrl>
            <cve>%s</cve>
        </suppress>
        """;

    @TempDir
    private Path root;

    @Test
    void leavesARepositoryWithoutADevContainerOrWithAnotherOneUnjudged() {
        List<String> logged = new ArrayList<>();
        try (OsvStub osv = new OsvStub()) {
            DevContainerReport.Sources sources = new DevContainerReport.Sources(CONTAINER, osv.scan(), TODAY);
            DevContainerReport none = DevContainerReport.read(this.root, false, sources, logged::add);
            this.configure("ghcr.io/example/own:1");
            DevContainerReport other = DevContainerReport.read(this.root, false, sources, logged::add);
            assertAll(
                () -> assertEquals(List.of(), none.advisories()),
                () -> assertEquals(List.of(), other.findings()),
                () -> assertEquals(2, logged.size()),
                () -> assertTrue(logged.get(1).contains("ghcr.io/example/own:1")),
                () -> assertEquals(List.of(), osv.asked())
            );
        }
    }

    @Test
    void failsTheOpenFindingsWithTheirRemedyAndTheEntriesThatExcuseNothing() {
        this.configure(IMAGE);
        this.suppress(ENTRY.formatted(GLOB_URL, GLOB_ADVISORY) + ENTRY.formatted("pkg:npm/undici@6.0.0", "GHSA-old"));
        try (OsvStub osv = new OsvStub()) {
            listing(osv);
            DevContainerReport governed = DevContainerReport.read(
                this.root, false, new DevContainerReport.Sources(CONTAINER, osv.scan(), TODAY), _ -> {
                }
            );
            DevContainerReport self = DevContainerReport.read(
                this.root, true, new DevContainerReport.Sources(CONTAINER, osv.scan(), TODAY), _ -> {
                }
            );
            Findings open = governed.findings().getFirst();
            assertAll(
                () -> assertEquals(List.of(UNDICI_ADVISORY + " in " + UNDICI_URL), open.offences()),
                () -> assertTrue(open.headline().contains("upgrade Airness")),
                () -> assertTrue(self.findings().getFirst().headline().contains("mvn airness:toolchain-refresh")),
                () -> assertEquals(
                    List.of("pkg:npm/undici@6.0.0 [GHSA-old]"), governed.findings().get(1).offences()
                ),
                () -> assertEquals(List.of(), governed.findings().get(2).offences()),
                () -> assertEquals(List.of(UNDICI_URL + " [GHSA-gone]"), self.findings().get(2).offences()),
                () -> assertTrue(
                    governed.advisories().stream().filter(advisory -> GLOB_URL.equals(advisory.artifact()))
                        .allMatch(ReportAdvisory::mitigated)
                )
            );
        }
    }

    @Test
    void joinsItsFindingsToTheFirstModule() {
        this.configure(IMAGE);
        try (OsvStub osv = new OsvStub()) {
            listing(osv);
            DevContainerReport report = DevContainerReport.read(
                this.root, false, new DevContainerReport.Sources(CONTAINER, osv.scan(), TODAY), _ -> {
                }
            );
            ReportModule first = new ReportModule("com.example:first:1", List.of(), List.of(), Map.of());
            ReportModule second = new ReportModule("com.example:second:1", List.of(), List.of(), Map.of());
            List<ReportModule> joined = report.joined(List.of(first, second));
            List<ReportModule> unjoined = List.of(first);
            assertAll(
                () -> assertEquals(2, joined.getFirst().advisories().size()),
                () -> assertEquals(List.of(), joined.get(1).advisories()),
                () -> assertEquals(List.of(), report.joined(List.of())),
                () -> assertSame(unjoined, new DevContainerReport(List.of(), List.of()).joined(unjoined))
            );
        }
    }

    private static void listing(OsvStub osv) {
        osv.lists(UNDICI_URL, UNDICI_ADVISORY, "{\"id\": \"GHSA-undici\", \"summary\": \"defect\"}")
            .lists(GLOB_URL, GLOB_ADVISORY, "{\"id\": \"GHSA-glob\", \"summary\": \"defect\"}");
    }

    @SneakyThrows
    private void configure(String image) {
        Files.createDirectories(this.root.resolve(".devcontainer"));
        Files.writeString(this.root.resolve(".devcontainer/devcontainer.json"), "{\"image\": \"" + image + "\"}\n");
    }

    @SneakyThrows
    private void suppress(String entries) {
        Files.createDirectories(this.root.resolve(".airness"));
        Files.writeString(
            this.root.resolve(DevContainerReport.DOCUMENT),
            "<suppressions xmlns=\"https://jeremylong.github.io/DependencyCheck/dependency-suppression.1.3.xsd\">"
                + entries + "</suppressions>\n"
        );
    }
}

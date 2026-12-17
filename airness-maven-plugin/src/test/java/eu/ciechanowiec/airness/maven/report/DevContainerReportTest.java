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
 * The dev container is judged only in the Airness repository while it runs the one Airness lists, a governed
 * repository never asking about it, and its findings join the first module's.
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

    @TempDir
    private Path root;

    @Test
    void neverJudgesNorLooksUpAnythingForAGovernedRepository() {
        this.configure(IMAGE);
        List<String> logged = new ArrayList<>();
        try (OsvStub osv = new OsvStub()) {
            listing(osv);
            DevContainerReport governed = DevContainerReport.read(
                this.root, false, new DevContainerReport.Sources(CONTAINER, osv.scan(), TODAY), logged::add
            );
            assertAll(
                () -> assertEquals(List.of(), governed.advisories()),
                () -> assertEquals(List.of(), governed.findings()),
                () -> assertEquals(List.of(), logged),
                () -> assertEquals(List.of(), osv.asked()),
                () -> assertEquals(
                    List.of(), DevContainerReport.read(this.root, false, logged::add).findings()
                )
            );
        }
    }

    @Test
    void leavesAirnessWithoutADevContainerOrWithAnotherOneUnjudged() {
        List<String> logged = new ArrayList<>();
        try (OsvStub osv = new OsvStub()) {
            DevContainerReport.Sources sources = new DevContainerReport.Sources(CONTAINER, osv.scan(), TODAY);
            DevContainerReport none = DevContainerReport.read(this.root, true, sources, logged::add);
            this.configure("ghcr.io/example/own:1");
            DevContainerReport other = DevContainerReport.read(this.root, true, sources, logged::add);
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
    void failsTheOpenFindingsWithTheRefreshAndTheEntriesOfAirnessThatExcuseNothing() {
        this.configure(IMAGE);
        try (OsvStub osv = new OsvStub()) {
            listing(osv);
            DevContainerReport self = DevContainerReport.read(
                this.root, true, new DevContainerReport.Sources(CONTAINER, osv.scan(), TODAY), _ -> {
                }
            );
            Findings open = self.findings().getFirst();
            assertAll(
                () -> assertEquals(
                    List.of(GLOB_ADVISORY + " in " + GLOB_URL, UNDICI_ADVISORY + " in " + UNDICI_URL),
                    open.offences().stream().sorted().toList()
                ),
                () -> assertTrue(open.headline().contains("mvn airness:toolchain-refresh")),
                () -> assertTrue(open.headline().contains("airness/devcontainer/suppressions.xml")),
                () -> assertEquals(List.of(UNDICI_URL + " [GHSA-gone]"), self.findings().get(1).offences()),
                () -> assertTrue(self.advisories().stream().allMatch(ReportAdvisory::open))
            );
        }
    }

    @Test
    void joinsItsFindingsToTheFirstModule() {
        this.configure(IMAGE);
        try (OsvStub osv = new OsvStub()) {
            listing(osv);
            DevContainerReport report = DevContainerReport.read(
                this.root, true, new DevContainerReport.Sources(CONTAINER, osv.scan(), TODAY), _ -> {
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
}

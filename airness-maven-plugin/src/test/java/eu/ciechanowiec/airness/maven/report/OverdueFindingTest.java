package eu.ciechanowiec.airness.maven.report;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import eu.ciechanowiec.airness.maven.image.ImageLookups;
import eu.ciechanowiec.airness.maven.report.evidence.ImageDocuments;
import eu.ciechanowiec.airness.maven.report.evidence.OsvStub;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.SneakyThrows;
import org.apache.maven.project.MavenProject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A finding of a base image whose fix no release ships in time fails the build until the module records an exception,
 * which excuses that finding and no other.
 */
class OverdueFindingTest {

    private static final String TAG = "node:26.8.2-alpine";
    private static final String BASE = TAG + "@sha256:" + "a".repeat(64);
    private static final JsonNode SBOM = ImageDocuments.document(
        "alpine", "3.24.1", ImageDocuments.apk("libcrypto3", "openssl", "3.5.7-r0")
    );
    private static final String ADVISORY = """
        {"id": "CVE-2026-7000", "published": "2026-11-01T10:00:00Z", "summary": "Heap overflow",
         "affected": [{"package": {"ecosystem": "Alpine:v3.24", "name": "openssl"},
         "ranges": [{"type": "ECOSYSTEM", "events": [{"introduced": "0"}, {"fixed": "3.5.8-r0"}]}]}]}
        """;
    private static final String EXCEPTION = """
        <suppressions xmlns="https://jeremylong.github.io/DependencyCheck/dependency-suppression.1.3.xsd">
            <suppress until="2999-01-01Z">
                <notes>Added 2026-12-10. Nothing calls it. Mitigation: The base moves.</notes>
                <packageUrl>pkg:apk/alpine/libcrypto3@3.5.7-r0</packageUrl>
                <cve>CVE-2026-7000</cve>
            </suppress>
        </suppressions>
        """;

    private final List<String> log;
    @TempDir
    private Path directory;

    OverdueFindingTest() {
        this.log = new ArrayList<>();
    }

    @Test
    void failsUntilTheModuleRecordsAnException() {
        ImageReportInputs open = this.read(LocalDate.of(2026, 12, 2));
        this.except();
        ImageReportInputs excused = this.read(LocalDate.of(2026, 12, 2));
        assertAll(
            () -> assertTrue(open.system().getFirst().open()),
            () -> assertEquals(List.of(), this.log, "an open finding is not accepted for now"),
            () -> assertTrue(
                open.needed(open.system()).getFirst().contains("public for more than 30 days"),
                open.needed(open.system())::toString
            ),
            () -> assertTrue(excused.system().getFirst().mitigated()),
            () -> assertEquals(List.of(), excused.needed(excused.system()))
        );
    }

    @Test
    void refusesAnExceptionForAFindingThatStillAwaitsItsFix() {
        this.except();
        LocalDate last = LocalDate.of(2026, 12, 1);
        IllegalStateException refusal = assertThrows(IllegalStateException.class, () -> this.read(last));
        assertTrue(
            String.valueOf(refusal.getMessage()).contains("system package of an"),
            refusal.getMessage()
        );
    }

    @SneakyThrows
    private void except() {
        Files.writeString(this.directory.resolve("exceptions.xml"), EXCEPTION);
    }

    private ImageReportInputs read(LocalDate today) {
        MavenProject project = ImageFixture.module(this.directory, SBOM, "FROM " + BASE + '\n');
        project.getProperties().setProperty("airness.dependency-check.suppression.file", "exceptions.xml");
        ListedImages docker = new ListedImages(Map.of(BASE, SBOM), Map.of(TAG, BASE));
        try (OsvStub osv = new OsvStub().lists("Alpine:v3.24 openssl 3.5.7-r0", "CVE-2026-7000", ADVISORY)) {
            return ImageReportInputs.read(
                project, new ImageLookups(osv.scan(), docker.images(), _ -> Optional.empty(), today, this.log::add)
            );
        }
    }
}

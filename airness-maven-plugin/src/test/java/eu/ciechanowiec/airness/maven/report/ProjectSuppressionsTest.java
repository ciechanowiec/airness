package eu.ciechanowiec.airness.maven.report;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.report.SuppressionEntry;
import java.nio.file.Files;
import java.nio.file.Path;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The scan reads the document at the repository root as a copy without the dev container's entries, and every other
 * document the setting names as it is.
 */
class ProjectSuppressionsTest {

    private static final String DOCUMENT = """
        <suppressions xmlns="https://jeremylong.github.io/DependencyCheck/dependency-suppression.1.3.xsd">
            <suppress>
                <notes>Only the build runs it. Added 2026-12-13. Mitigation: The next release.</notes>
                <packageUrl>pkg:deb/ubuntu/curl@8.18.0-1ubuntu2.8</packageUrl>
                <cve>CVE-2026-1000</cve>
            </suppress>
            <suppress>
                <notes>Only the build runs it. Added 2026-12-13. Mitigation: The next release.</notes>
                <gav>org.example:kept:1.0</gav>
                <cve>CVE-2026-3000</cve>
            </suppress>
        </suppressions>
        """;

    @TempDir
    private Path root;

    @Test
    @SneakyThrows
    void readsTheRootDocumentAsACopyWithoutTheEntriesOfTheContainer() {
        Path document = this.root.resolve(DevContainerReport.DOCUMENT);
        Files.createDirectories(this.root.resolve(".airness"));
        Files.writeString(document, DOCUMENT);
        Path build = this.root.resolve("target");
        String read = new ProjectSuppressions(this.root, build, () -> ProjectSuppressionsTest::deb).read(
            document.toString(), this.root
        );
        Path copy = build.resolve("airness/dependency-check-suppressions.xml");
        assertAll(
            () -> assertEquals(copy.toString(), read),
            () -> assertFalse(Files.readString(copy).contains("curl")),
            () -> assertTrue(Files.readString(copy).contains("org.example:kept:1.0"))
        );
    }

    @Test
    @SneakyThrows
    void readsEveryOtherDocumentAsTheSettingNamesIt() {
        Path module = this.root.resolve("service");
        Files.createDirectories(module.resolve(".airness"));
        Files.writeString(module.resolve(DevContainerReport.DOCUMENT), DOCUMENT);
        ProjectSuppressions suppressions = new ProjectSuppressions(
            this.root, module.resolve("target"), () -> {
                throw new AssertionError("only the root document is copied");
            }
        );
        assertAll(
            () -> assertEquals(
                DevContainerReport.DOCUMENT + ",missing.xml",
                suppressions.read(DevContainerReport.DOCUMENT + ", missing.xml", module)
            ),
            () -> assertEquals("", suppressions.read(null, module)),
            () -> assertFalse(Files.exists(module.resolve("target")))
        );
    }

    private static boolean deb(SuppressionEntry entry) {
        return entry.packageUrl().filter(url -> url.startsWith("pkg:deb/")).isPresent();
    }
}

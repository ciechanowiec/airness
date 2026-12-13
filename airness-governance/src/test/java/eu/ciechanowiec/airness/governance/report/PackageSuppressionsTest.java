package eu.ciechanowiec.airness.governance.report;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * An entry is read as the package URL it names literally and the advisories it names, and the document is written
 * out again without the entries a test picks, every other entry and the namespace kept.
 */
class PackageSuppressionsTest {

    private static final String CURL = "pkg:deb/ubuntu/curl@8.18.0-1ubuntu2.8?arch=amd64";
    private static final String NOTES = "Only the build runs it. Added 2026-12-13. Mitigation: The next release.";
    private static final String DOCUMENT = """
        <?xml version="1.0" encoding="UTF-8"?>
        <suppressions xmlns="https://jeremylong.github.io/DependencyCheck/dependency-suppression.1.3.xsd">
            <suppress>
                <notes>%1$s</notes>
                <packageUrl>%2$s</packageUrl>
                <cve>CVE-2026-1000</cve>
                <vulnerabilityName>UBUNTU-CVE-2026-1000</vulnerabilityName>
            </suppress>
            <suppress>
                <notes>%1$s</notes>
                <packageUrl regex="true">^pkg:maven/org\\.example/.*$</packageUrl>
                <cve>CVE-2026-2000</cve>
            </suppress>
            <suppress>
                <notes>%1$s</notes>
                <gav>org.example:kept:1.0</gav>
                <cve>CVE-2026-3000</cve>
            </suppress>
        </suppressions>
        """.formatted(NOTES, CURL);

    @TempDir
    private Path directory;

    @Test
    void readsTheLiteralPackageUrlAndTheAdvisoriesOfEveryEntry() {
        List<SuppressionEntry> entries = new PackageSuppressions(this.document()).entries();
        assertEquals(
            List.of(
                new SuppressionEntry(Optional.of(CURL), List.of("CVE-2026-1000", "UBUNTU-CVE-2026-1000"), NOTES),
                new SuppressionEntry(Optional.empty(), List.of("CVE-2026-2000"), NOTES),
                new SuppressionEntry(Optional.empty(), List.of("CVE-2026-3000"), NOTES)
            ), entries
        );
    }

    @Test
    @SneakyThrows
    void readsTheSameEntriesFromTheTextOfADocument() {
        assertEquals(
            new PackageSuppressions(this.document()).entries(), PackageSuppressions.parsed(DOCUMENT.strip()).entries()
        );
    }

    @Test
    @SneakyThrows
    void writesTheDocumentWithoutThePickedEntries() {
        Path document = this.document();
        String remaining = new PackageSuppressions(document).without(entry -> entry.packageUrl().isPresent());
        Path written = Files.writeString(this.directory.resolve("written.xml"), remaining);
        List<SuppressionEntry> entries = new PackageSuppressions(written).entries();
        assertAll(
            () -> assertEquals(2, entries.size()),
            () -> assertFalse(remaining.contains(CURL)),
            () -> assertTrue(remaining.contains("dependency-suppression.1.3.xsd")),
            () -> assertTrue(remaining.contains("org.example:kept:1.0")),
            () -> assertEquals(3, new PackageSuppressions(document).entries().size())
        );
    }

    @Test
    @SneakyThrows
    void readsAnEmptySelectorAsNoneAndALiteralRegexFlagAsLiteral() {
        String selectors = """
            <suppressions xmlns="https://jeremylong.github.io/DependencyCheck/dependency-suppression.1.3.xsd">
                <suppress>
                    <notes>%1$s</notes>
                    <packageUrl> </packageUrl>
                    <cve> </cve>
                    <cve>CVE-2026-4000</cve>
                </suppress>
                <suppress>
                    <notes>%1$s</notes>
                    <packageUrl regex="false">%2$s</packageUrl>
                    <cve>CVE-2026-5000</cve>
                </suppress>
            </suppressions>
            """.formatted(NOTES, CURL);
        Path document = Files.writeString(this.directory.resolve("selectors.xml"), selectors);
        assertEquals(
            List.of(
                new SuppressionEntry(Optional.empty(), List.of("CVE-2026-4000"), NOTES),
                new SuppressionEntry(Optional.of(CURL), List.of("CVE-2026-5000"), NOTES)
            ), new PackageSuppressions(document).entries()
        );
    }

    @SneakyThrows
    private Path document() {
        return Files.writeString(this.directory.resolve("suppressions.xml"), DOCUMENT);
    }
}

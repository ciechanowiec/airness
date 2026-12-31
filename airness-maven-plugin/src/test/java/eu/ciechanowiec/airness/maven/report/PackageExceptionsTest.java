package eu.ciechanowiec.airness.maven.report;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.report.PackageSuppressions;
import eu.ciechanowiec.airness.governance.report.ReportAdvisory;
import eu.ciechanowiec.airness.governance.report.ReportMitigation;
import eu.ciechanowiec.airness.maven.report.evidence.OsvAdvisory;
import eu.ciechanowiec.airness.maven.report.evidence.ReportJson;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import org.apache.maven.project.MavenProject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * An entry of a module's suppression document that names a runtime or a system package is kept from Dependency-Check,
 * which would refuse it as unused, and excuses that package's finding in the compliance report under the same rules.
 */
class PackageExceptionsTest {

    private static final String JAVA = "pkg:generic/openjdk@25.0.5.1%2B2";
    private static final String MAVEN = "pkg:generic/toolchain/maven@3.10.3";
    private static final String LIBRARY = "pkg:maven/org.example/parser@1.0";
    private static final String ZLIB = "pkg:apk/alpine/zlib@1.3.2-r0";
    private static final String CVE = "CVE-2026-114820";
    private static final String ENTRY = """
        <suppress>
            <notes>Added 2026-12-30. The product never opens fonts. Mitigation: The next Airness release.</notes>
            <packageUrl>%s</packageUrl>
            <cve>%s</cve>
        </suppress>
        """;

    @TempDir
    private Path directory;

    @Test
    void handsDependencyCheckTheDocumentWithoutTheEntriesOfARuntimeOrASystemPackage() {
        this.document(
            "mixed.xml", ENTRY.formatted(JAVA, CVE), ENTRY.formatted(MAVEN, CVE), ENTRY.formatted(ZLIB, CVE),
            ENTRY.formatted(LIBRARY, "CVE-2026-9")
        );
        Path untouched = this.document("libraries.xml", ENTRY.formatted(LIBRARY, "CVE-2026-9"));
        Path absent = this.directory.resolve("absent.xml");
        List<Path> scanned = Stream.of(
            PackageExceptions.scanned("mixed.xml," + untouched + ',' + absent, this.directory, this.directory)
                .split(",", -1)
        ).map(Path::of).toList();
        assertAll(
            () -> assertEquals(
                List.of("CVE-2026-9"),
                new PackageSuppressions(scanned.getFirst()).entries().getFirst().advisories()
            ),
            () -> assertEquals(1, new PackageSuppressions(scanned.getFirst()).entries().size()),
            () -> assertEquals(List.of(untouched, absent), scanned.subList(1, scanned.size()))
        );
    }

    @Test
    void excusesTheNamedAdvisoryOfTheNamedRuntimeAloneWithItsNotes() {
        PackageExceptions exceptions = this.exceptions(ENTRY.formatted(JAVA, CVE));
        List<ReportAdvisory> judged = exceptions.apply(
            List.of(finding(JAVA, CVE), finding(JAVA, "CVE-2026-5"), finding("pkg:npm/glob@1.0.0", CVE)), true
        );
        ReportMitigation mitigation = judged.getFirst().mitigation().orElseThrow();
        assertAll(
            () -> assertEquals(List.of(false, true, true), judged.stream().map(ReportAdvisory::open).toList()),
            () -> assertTrue(mitigation.reason().contains("never opens fonts"), mitigation.reason()),
            () -> assertEquals("2026-12-30", mitigation.addedOn())
        );
    }

    @Test
    void keepsAnExceptionForTheToolchainFromTheSameReleaseInAnImage() {
        String toolchain = JAVA.replace("generic/", "generic/toolchain/");
        List<OsvAdvisory> both = List.of(finding(toolchain, CVE), finding(JAVA, CVE));
        assertAll(
            () -> assertEquals(
                List.of(false, true), this.exceptions(ENTRY.formatted(toolchain, CVE)).apply(both, true).stream()
                    .map(ReportAdvisory::open).toList()
            ),
            () -> assertEquals(
                List.of(true, false), this.exceptions(ENTRY.formatted(JAVA, CVE)).apply(both, true).stream()
                    .map(ReportAdvisory::open).toList()
            )
        );
    }

    @Test
    void excusesAFindingOfTheToolchainsMaven() {
        List<ReportAdvisory> judged = this.exceptions(ENTRY.formatted(MAVEN, CVE)).apply(
            List.of(finding(MAVEN, CVE), finding(MAVEN, "CVE-2026-5")), true
        );
        assertEquals(List.of(false, true), judged.stream().map(ReportAdvisory::open).toList());
    }

    @Test
    void readsTheEntriesOfRuntimesAndOfSystemPackagesApart() {
        this.document("both.xml", ENTRY.formatted(JAVA, CVE), ENTRY.formatted(ZLIB, CVE));
        MavenProject module = this.module("both.xml");
        assertAll(
            () -> assertEquals(
                List.of(JAVA), PackageExceptions.runtimes(module).entries().stream()
                    .map(entry -> entry.packageUrl().orElseThrow()).toList()
            ),
            () -> assertEquals(
                List.of(ZLIB), PackageExceptions.system(module).entries().stream()
                    .map(entry -> entry.packageUrl().orElseThrow()).toList()
            )
        );
    }

    @Test
    void refusesAnEntryThatExcusesNothing() {
        PackageExceptions exceptions = this.exceptions(ENTRY.formatted("pkg:generic/openjdk@25.0.5%2B9", CVE));
        IllegalStateException refusal = assertThrows(
            IllegalStateException.class, () -> exceptions.apply(List.of(finding(JAVA, CVE)), true)
        );
        assertTrue(String.valueOf(refusal.getMessage()).contains("unused entries"), refusal.getMessage());
    }

    @Test
    void leavesAnEntryThatExcusesNothingWhereNotEverythingWasLookedUp() {
        PackageExceptions exceptions = this.exceptions(ENTRY.formatted("pkg:generic/openjdk@25.0.5%2B9", CVE));
        assertTrue(exceptions.apply(List.of(finding(JAVA, CVE)), false).getFirst().open());
    }

    @Test
    void readsNoEntryThatHasExpiredAndNoneWhereTheModuleKeepsNoDocument() {
        String expired = ENTRY.formatted(JAVA, CVE).replace("<suppress>", "<suppress until=\"2020-01-01Z\">");
        assertAll(
            () -> assertEquals(List.of(), this.exceptions(expired).entries()),
            () -> assertEquals(1, this.exceptions(ENTRY.formatted(JAVA, CVE)).entries().size()),
            () -> assertEquals(List.of(), PackageExceptions.runtimes(this.module("absent.xml")).entries())
        );
    }

    private PackageExceptions exceptions(String entry) {
        this.document("declared.xml", entry);
        return PackageExceptions.runtimes(this.module("declared.xml"));
    }

    private MavenProject module(String document) {
        MavenProject project = new MavenProject();
        project.setGroupId("org.sample");
        project.setArtifactId("shop");
        project.setVersion("1.0");
        project.setFile(this.directory.resolve("pom.xml").toFile());
        project.getProperties().setProperty("airness.dependency-check.suppression.file", document);
        return project;
    }

    @SneakyThrows
    private Path document(String name, String... entries) {
        return Files.writeString(
            this.directory.resolve(name),
            "<suppressions xmlns=\"https://jeremylong.github.io/DependencyCheck/dependency-suppression.1.3.xsd\">"
                + String.join("", entries) + "</suppressions>"
        );
    }

    private static OsvAdvisory finding(String purl, String alias) {
        return OsvAdvisory.of(
            ReportJson.parse(
                ReportJson.encode(Map.of("id", "UBUNTU-" + alias, "upstream", List.of(alias), "summary", "Overflow"))
            ), purl, "shop"
        );
    }
}

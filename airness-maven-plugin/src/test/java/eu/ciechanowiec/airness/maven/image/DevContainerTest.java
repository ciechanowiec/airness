package eu.ciechanowiec.airness.maven.image;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import eu.ciechanowiec.airness.governance.report.ReportAdvisory;
import eu.ciechanowiec.airness.governance.report.ReportMitigation;
import eu.ciechanowiec.airness.governance.report.SuppressionEntry;
import eu.ciechanowiec.airness.maven.report.evidence.ImageDocuments;
import eu.ciechanowiec.airness.maven.report.evidence.OsvAdvisory;
import eu.ciechanowiec.airness.maven.report.evidence.OsvQuery;
import eu.ciechanowiec.airness.maven.report.evidence.OsvStub;
import eu.ciechanowiec.airness.maven.report.evidence.ReportJson;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * The dev container is listed once per image, each package once and without its architecture, and its findings are
 * judged as those of packages a Dockerfile installs itself, an entry naming the package and the advisory excusing
 * one.
 */
class DevContainerTest {

    private static final String IMAGE = "ghcr.io/ciechanowiec/airness-devcontainer:0123456789abcdef";
    private static final String OPENSSL = ImageDocuments.apk("libcrypto3", "openssl", "3.5.7-r0");
    private static final String ZLIB = ImageDocuments.apk("zlib", "zlib", "1.3.2-r0");
    private static final String UNDICI = ImageDocuments.npm("undici", "6.28.0");
    private static final String OPENSSL_URL = "pkg:apk/alpine/libcrypto3@3.5.7-r0?distro=3.24.1";
    private static final String ZLIB_URL = "pkg:apk/alpine/zlib@1.3.2-r0?distro=3.24.1";
    private static final String UNDICI_URL = "pkg:npm/undici@6.28.0";
    private static final String OPENSSL_CVE = "CVE-2026-14456";
    private static final String ZLIB_CVE = "CVE-2026-4738";
    private static final String UNDICI_ADVISORY = "GHSA-undici";
    private static final String NOTES = "Only the build runs it. Added 2026-12-13. Mitigation: The next release.";
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 13);
    private static final DevContainer CONTAINER = DevContainer.of(
        ReportJson.parse(
            DevContainer.listed(IMAGE, ImageDocuments.document("alpine", "3.24.1", ZLIB, OPENSSL, UNDICI, OPENSSL))
        )
    );

    @Test
    void listsEveryPackageOnceInTheOrderOfItsUrlWithoutItsArchitecture() {
        JsonNode list = ReportJson.parse(
            DevContainer.listed(IMAGE, ImageDocuments.document("alpine", "3.24.1", ZLIB, OPENSSL, UNDICI, OPENSSL))
        );
        List<String> urls = list.path("components").valueStream().map(component -> component.path("purl").asText())
            .toList();
        List<String> properties = list.path("components").valueStream()
            .flatMap(component -> component.path("properties").valueStream())
            .map(property -> property.path("name").asText()).distinct().sorted().toList();
        assertAll(
            () -> assertEquals(IMAGE, list.path("image").asText()),
            () -> assertEquals("operating-system", list.path("components").get(0).path("type").asText()),
            () -> assertEquals(List.of("", OPENSSL_URL, ZLIB_URL, UNDICI_URL), urls),
            () -> assertEquals(List.of("aquasecurity:trivy:SrcName", "aquasecurity:trivy:SrcVersion"), properties)
        );
    }

    @Test
    void readsTheListBackAsTheImageAndItsPackages() {
        assertAll(
            () -> assertEquals(IMAGE, CONTAINER.image()),
            () -> assertEquals("alpine", CONTAINER.inventory().distribution()),
            () -> assertEquals(
                List.of(OPENSSL_URL, ZLIB_URL, UNDICI_URL),
                CONTAINER.inventory().packages().stream().map(ImagePackage::purl).toList()
            ),
            () -> assertEquals("openssl", CONTAINER.inventory().packages().getFirst().source())
        );
    }

    @Test
    void asksOsvAboutEverySystemAndLanguagePackage() {
        try (
            OsvStub osv = new OsvStub().lists(
                "Alpine:v3.24 openssl 3.5.7-r0", OPENSSL_CVE, advisory(OPENSSL_CVE, "openssl", true)
            ).lists(UNDICI_URL, UNDICI_ADVISORY, "{\"id\": \"GHSA-undici\", \"summary\": \"undici defect\"}")
        ) {
            List<OsvAdvisory> findings = CONTAINER.findings(osv.scan());
            assertAll(
                () -> assertEquals(
                    List.of(OPENSSL_CVE, UNDICI_ADVISORY),
                    findings.stream().map(finding -> finding.advisory().identity()).sorted().toList()
                ),
                () -> assertTrue(
                    findings.stream().allMatch(finding -> finding.advisory().modules().equals(List.of("dev container")))
                ),
                () -> assertTrue(osv.asked().contains("Alpine:v3.24 zlib 1.3.2-r0"))
            );
        }
    }

    @Test
    void holdsAFixedOrLanguageFindingOpenAndAnUnfixedSystemOneAwaitingAFixUnlessAnEntryExcusesIt() {
        List<OsvAdvisory> findings = List.of(
            system(OPENSSL_URL, "openssl", OPENSSL_CVE, true), system(ZLIB_URL, "zlib", ZLIB_CVE, false),
            undici()
        );
        List<ReportAdvisory> open = CONTAINER.judged(findings, List.of(), TODAY);
        List<ReportAdvisory> excused = CONTAINER.judged(
            findings, List.of(entry(UNDICI_URL, UNDICI_ADVISORY), entry(ZLIB_URL, ZLIB_CVE)), TODAY
        );
        ReportMitigation awaiting = open.get(1).mitigation().orElseThrow();
        assertAll(
            () -> assertTrue(open.getFirst().open()),
            () -> assertTrue(open.get(1).awaitingFix()),
            () -> assertEquals(
                "Alpine has published no fixed version of zlib, so no dev container can hold one.", awaiting.reason()
            ),
            () -> assertEquals(TODAY.toString(), awaiting.addedOn()),
            () -> assertTrue(open.get(2).open()),
            () -> assertTrue(excused.getFirst().open()),
            () -> assertTrue(excused.get(1).mitigated()),
            () -> assertTrue(excused.get(2).mitigated()),
            () -> assertEquals(ReportMitigation.Kind.PROJECT, excused.get(2).mitigation().orElseThrow().kind())
        );
    }

    @Test
    void lendsAnAdvisoryTheNotesOfAirnessUnlessTheProjectRecordedItsOwn() {
        DevContainer assessed = new DevContainer(
            IMAGE, CONTAINER.inventory(), List.of(entry(UNDICI_URL, UNDICI_ADVISORY), entry(ZLIB_URL, "CVE-gone"))
        );
        List<OsvAdvisory> findings = List.of(undici());
        ReportMitigation airness = assessed.judged(findings, List.of(), TODAY).getFirst().mitigation().orElseThrow();
        ReportMitigation project = assessed.judged(findings, List.of(entry(UNDICI_URL, UNDICI_ADVISORY)), TODAY)
            .getFirst().mitigation().orElseThrow();
        assertAll(
            () -> assertEquals(ReportMitigation.Kind.HARNESS, airness.kind()),
            () -> assertEquals(ReportMitigation.Kind.PROJECT, project.kind()),
            () -> assertEquals(List.of(ZLIB_URL + " [CVE-gone]"), assessed.stale(findings)),
            () -> assertEquals(
                List.of("[CVE-gone]"),
                new DevContainer(
                    IMAGE, CONTAINER.inventory(),
                    List.of(new SuppressionEntry(Optional.empty(), List.of("CVE-gone"), NOTES))
                ).stale(findings)
            )
        );
    }

    @Test
    void namesTheEntriesOfItsPackagesThatExcuseNothing() {
        List<OsvAdvisory> findings = List.of(system(OPENSSL_URL, "openssl", OPENSSL_CVE, true));
        SuppressionEntry used = entry(OPENSSL_URL, OPENSSL_CVE);
        SuppressionEntry replaced = entry("pkg:apk/alpine/zlib@1.3.1-r0", ZLIB_CVE);
        SuppressionEntry maven = entry("pkg:maven/org.example/lib@1.0", ZLIB_CVE);
        assertEquals(
            List.of("pkg:apk/alpine/zlib@1.3.1-r0 [" + ZLIB_CVE + "]"),
            CONTAINER.unused(findings, List.of(used, replaced, maven))
        );
    }

    @Test
    void namesAPackageByItsUrlWithAnyVersion() {
        assertAll(
            () -> assertTrue(CONTAINER.names(entry("pkg:apk/alpine/zlib@1.3.1-r0?arch=x86_64", ZLIB_CVE))),
            () -> assertTrue(CONTAINER.names(entry("pkg:npm/undici", UNDICI_ADVISORY))),
            () -> assertFalse(CONTAINER.names(entry("pkg:npm/glob@13.0.6", UNDICI_ADVISORY))),
            () -> assertFalse(CONTAINER.names(new SuppressionEntry(Optional.empty(), List.of(ZLIB_CVE), NOTES)))
        );
    }

    @Test
    void readsTheListAndTheEntriesThisReleaseCarries() {
        DevContainer shipped = DevContainer.shipped();
        assertAll(
            () -> assertTrue(shipped.image().startsWith("ghcr.io/ciechanowiec/airness-devcontainer:")),
            () -> assertTrue(shipped.assessed().stream().allMatch(shipped::names))
        );
    }

    private static SuppressionEntry entry(String purl, String advisory) {
        return new SuppressionEntry(Optional.of(purl), List.of(advisory), NOTES);
    }

    private static OsvAdvisory system(String purl, String source, String id, boolean fixed) {
        String version = CONTAINER.inventory().held(purl).orElseThrow().sourceVersion();
        return OsvAdvisory.of(
            ReportJson.parse(advisory(id, source, fixed)), OsvQuery.system(purl, "Alpine:v3.24", source, version),
            DevContainer.MODULE
        );
    }

    private static OsvAdvisory undici() {
        return OsvAdvisory.of(
            ReportJson.parse("{\"id\": \"" + UNDICI_ADVISORY + "\", \"summary\": \"defect\"}"), UNDICI_URL,
            DevContainer.MODULE
        );
    }

    private static String advisory(String id, String source, boolean fixed) {
        String event = fixed ? ", {\"fixed\": \"99-r0\"}" : "";
        return "{\"id\": \"" + id + "\", \"summary\": \"" + source + " defect\", \"affected\": [{\"package\":"
            + " {\"ecosystem\": \"Alpine:v3.24\", \"name\": \"" + source + "\"}, \"ranges\": [{\"type\": \"ECOSYSTEM\","
            + " \"events\": [{\"introduced\": \"0\"}" + event + "]}]}]}";
    }
}

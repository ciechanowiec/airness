package eu.ciechanowiec.airness.maven.npm;

import static eu.ciechanowiec.airness.maven.npm.CarriedFixture.BUSBOY;
import static eu.ciechanowiec.airness.maven.npm.CarriedFixture.LICENSE;
import static eu.ciechanowiec.airness.maven.npm.CarriedFixture.MIT;
import static eu.ciechanowiec.airness.maven.npm.CarriedFixture.build;
import static eu.ciechanowiec.airness.maven.npm.CarriedFixture.busboy;
import static eu.ciechanowiec.airness.maven.npm.CarriedFixture.component;
import static eu.ciechanowiec.airness.maven.npm.CarriedFixture.copy;
import static eu.ciechanowiec.airness.maven.npm.CarriedFixture.mit;
import static eu.ciechanowiec.airness.maven.npm.CarriedFixture.named;
import static eu.ciechanowiec.airness.maven.npm.CarriedFixture.noticed;
import static eu.ciechanowiec.airness.maven.npm.CarriedFixture.text;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import eu.ciechanowiec.airness.governance.report.ReportLicensePolicy;
import eu.ciechanowiec.airness.maven.ArchiveServer;
import eu.ciechanowiec.airness.maven.NpmFixture;
import eu.ciechanowiec.airness.maven.report.evidence.OsvScan;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.SneakyThrows;
import org.apache.maven.plugin.logging.SystemStreamLog;
import org.apache.maven.project.MavenProject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The packages another npm package carries join the inventory, the bill of materials and the license check as
 * dependencies of their carrier, each under a license something settles or refused.
 */
class CarriedPackagesTest {

    private static final ReportLicensePolicy POLICY = new ReportLicensePolicy(
        Set.of(MIT, "Apache-2.0", "MPL-2.0", "SSPL-1.0", "LGPL-3.0"), Map.of("LGPL-3.0-only", "LGPL-3.0")
    );
    private static final String CARRIER_URL = "pkg:npm/left-pad@1.3.0";
    private static final String OG = "pkg:npm/%40vercel/og@1.0.1";
    private static final String PART = "pkg:npm/left-pad@1.3.0#dist/%40vercel/og/satori";
    private static final int REFUSED = 2;
    private static final int UNUSED = 4;

    @TempDir
    private Path directory;

    @Test
    void listsEachOnceBeneathItsCarrierUnderTheIdentityItStates() {
        NpmEvidence web = this.fixture().evidence(
            copy("@vercel/og", "1.0.1", "MPL-2.0", "dist/@vercel/og"), busboy(mit()),
            noticed(copy("", "", "", "dist/@vercel/og/satori"), text("MPL-2.0"))
        );
        List<NpmPackage> packages = web.packages();
        assertAll(
            () -> assertEquals(
                Set.of("pkg:npm/%40scope/kit@2.0.0", OG, BUSBOY, PART),
                Set.copyOf(packages.getFirst().edges().requires())
            ),
            () -> assertEquals(
                List.of(OG, BUSBOY, PART), packages.stream().filter(each -> each.edges().carried().isPresent())
                    .map(NpmPackage::purl).toList()
            ),
            () -> assertEquals("", named(packages, BUSBOY).version(), "no version is made up"),
            () -> assertEquals(MIT, named(packages, BUSBOY).license()),
            () -> assertTrue(named(packages, BUSBOY).edges().carried().orElseThrow().concluded()),
            () -> assertFalse(named(packages, OG).edges().carried().orElseThrow().concluded()),
            () -> assertEquals("left-pad/dist/@vercel/og/satori", named(packages, PART).name()),
            () -> assertEquals(List.of(), new NpmLicenses(POLICY).findings(List.of(web)).get(REFUSED).offences())
        );
    }

    @Test
    void completesTheBillOfMaterialsWithTheSamePackages() {
        JsonNode sbom = this.fixture().evidence(
            copy("@vercel/og", "1.0.1", "MPL-2.0", "dist/@vercel/og"), busboy(mit())
        ).sbom();
        JsonNode busboy = component(sbom, BUSBOY);
        assertAll(
            () -> assertEquals("@vercel", component(sbom, OG).path("group").asText()),
            () -> assertEquals("og", component(sbom, OG).path("name").asText()),
            () -> assertFalse(busboy.has("version")),
            () -> assertEquals("concluded", busboy.path("licenses").path(0).path("acknowledgement").asText()),
            () -> assertEquals(
                List.of("pkg:npm/%40scope/kit@2.0.0", OG, BUSBOY), sbom.path("dependencies").valueStream()
                    .filter(entry -> CARRIER_URL.equals(entry.path("ref").asText()))
                    .flatMap(entry -> entry.path("dependsOn").valueStream()).map(JsonNode::asText).toList()
            )
        );
    }

    @Test
    void takesOneTheLockfileResolvesForThatPackageWhichThenShips() {
        NpmEvidence web = this.fixture().evidence(
            noticed(copy("@scope/kit", "2.0.0", "(MIT OR Apache-2.0)", "dist/kit"), "The kit's terms.")
        );
        List<NpmPackage> packages = web.packages();
        NpmPackage kit = named(packages, "pkg:npm/%40scope/kit@2.0.0");
        assertAll(
            () -> assertEquals(3, packages.size()), () -> assertTrue(kit.production()),
            () -> assertEquals(Map.of(LICENSE, "The kit's terms."), kit.notices()),
            () -> assertEquals("(MIT OR Apache-2.0)", kit.license()),
            () -> assertEquals(List.of("pkg:npm/%40scope/kit@2.0.0"), packages.getFirst().edges().requires()),
            () -> assertEquals(2, web.sbom().path("components").size())
        );
    }

    @Test
    void joinsTheCopiesOfOneReleaseAndKeepsTheUnversionedOnesApart() {
        List<NpmPackage> packages = this.fixture().evidence(
            noticed(copy("ws", "8.0.0", MIT, "a/ws"), "First."),
            noticed(copy("ws", "8.0.0", MIT, "b/ws"), "Second."),
            copy("schema", "", MIT, "schema2"), copy("schema", "", MIT, "schema3")
        ).packages();
        assertEquals(MIT, named(packages, "pkg:npm/ws@8.0.0").license());
        assertEquals(
            Map.of(LICENSE, "First.", "LICENSE (carried at left-pad@1.3.0/b/ws)", "Second."),
            named(packages, "pkg:npm/ws@8.0.0").notices(), "no copy's text hides another's"
        );
        assertEquals(2L, packages.stream().filter(each -> "schema".equals(each.name())).count());
    }

    @Test
    void asksTheVulnerabilityDatabaseAboutNoPackageWithoutAVersion() {
        MavenProject project = this.fixture().module(copy("ws", "8.0.0", MIT, "dist/ws"), busboy(mit()));
        try (ArchiveServer server = new ArchiveServer()) {
            server.serve(
                "/v1/querybatch", "{\"results\": [{}, {}, {}, {}]}".getBytes(StandardCharsets.UTF_8)
            );
            NpmVulnerabilities found = NpmVulnerabilities.of(
                NpmEvidence.of(project), OsvScan.of(server.uri("/").toString()), "module"
            );
            assertTrue(found.findings().getFirst().clean(), "four packages were asked about, and four answered");
        }
    }

    @Test
    void shipsThemWithTheirLegalFilesAndReportsAnApplicationNotBuiltYet() {
        MavenProject project = this.fixture().module(busboy(mit()));
        List<ShippedPackage> shipped = ShippedPackage.of(project, false, new SystemStreamLog());
        assertEquals(List.of(CARRIER_URL, BUSBOY), shipped.stream().map(ShippedPackage::purl).toList());
        assertEquals(Map.of(LICENSE, mit()), shipped.getLast().notices());
        assertFalse(NpmEvidence.built(project));
        assertEquals(List.of(), NpmReportInputs.qualifications(List.of(project)));
        this.fixture().write(evidence -> evidence.putArray("pending").add("apps/shop"));
        assertEquals(1, NpmReportInputs.qualifications(List.of(project)).size());
        assertEquals(1, ShippedPackage.of(project, false, new SystemStreamLog()).size());
    }

    @Test
    void readsWhatAProductionBuildShippedAndWhereItsNoticesTravel() {
        Path standalone = this.directory.resolve(".next/standalone");
        MavenProject project = this.fixture().module();
        this.fixture().write(
            evidence -> {
                ArrayNode builds = evidence.putArray("builds");
                builds.add(build(".", standalone.toString())).add(build("docs", ""));
                ((ObjectNode) builds.get(0)).withArrayProperty("packages").add(busboy(mit()));
            }
        );
        assertTrue(NpmEvidence.built(project));
        assertEquals(List.of(standalone), NpmEvidence.outputs(project));
        assertEquals(BUSBOY, NpmEvidence.of(project).getFirst().packages().getLast().purl());
        assertTrue(NpmEvidence.licenses(project).get(UNUSED).clean());
    }

    @Test
    @SneakyThrows
    void refusesEvidenceThatIsMissingIncompleteOrOfAnotherLockfile() {
        NpmEvidence web = this.fixture().evidence(busboy(mit()));
        for (String field : List.of("name", "version", "license", "carrier", "path", "merged", "notices")) {
            ObjectNode copy = busboy(mit());
            copy.remove(field);
            this.fixture().write(copy);
            assertThrows(IllegalStateException.class, web::packages, "without " + field);
        }
        this.fixture().write(evidence -> evidence.put("lockfile", "another"));
        assertThrows(IllegalStateException.class, web::packages);
        this.fixture().write(evidence -> evidence.remove("pending"));
        assertThrows(IllegalStateException.class, web::packages);
        Files.delete(web.results().resolve(CarriedPackages.FILE));
        assertThrows(IllegalStateException.class, web::packages, "absent evidence never reads as nothing carried");
        assertThrows(IllegalStateException.class, web::sbom);
        assertEquals(
            List.of(), ShippedPackage.of(NpmFixture.module(this.fixture().base(), false), true, new SystemStreamLog()),
            "a build that skips the gates passes over what an earlier harness left"
        );
        assertFalse(NpmEvidence.built(NpmFixture.module(this.fixture().base().resolve("other"), false)));
    }

    private CarriedFixture fixture() {
        return new CarriedFixture(this.directory);
    }
}

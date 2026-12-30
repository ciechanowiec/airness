package eu.ciechanowiec.airness.maven.npm;

import static eu.ciechanowiec.airness.maven.npm.CarriedFixture.LICENSE;
import static eu.ciechanowiec.airness.maven.npm.CarriedFixture.MIT;
import static eu.ciechanowiec.airness.maven.npm.CarriedFixture.busboy;
import static eu.ciechanowiec.airness.maven.npm.CarriedFixture.component;
import static eu.ciechanowiec.airness.maven.npm.CarriedFixture.copy;
import static eu.ciechanowiec.airness.maven.npm.CarriedFixture.mit;
import static eu.ciechanowiec.airness.maven.npm.CarriedFixture.named;
import static eu.ciechanowiec.airness.maven.npm.CarriedFixture.noticed;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.node.ObjectNode;
import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.report.ReportLicensePolicy;
import eu.ciechanowiec.airness.maven.FixtureGit;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The license policy over packages other packages carry: each copy settles its own license by what it states, by the
 * exact text of its license file or by a declaration, and nothing else passes.
 */
class CarriedLicensesTest {

    private static final ReportLicensePolicy POLICY = new ReportLicensePolicy(
        Set.of(MIT, "Apache-2.0", "MPL-2.0", "SSPL-1.0", "LGPL-3.0"), Map.of("LGPL-3.0-only", "LGPL-3.0")
    );
    private static final String UNREAD = "pkg:npm/unread@1.0.0";
    private static final int REFUSED = 2;
    private static final int MERGED = 3;
    private static final int UNUSED = 4;

    @TempDir
    private Path directory;

    @Test
    void letsNoCopyAnswerForAnotherOrForAnInstalledPackage() {
        NpmEvidence web = this.fixture().evidence(
            noticed(copy("foo", "", "a/foo"), "Proprietary. Pay us."),
            copy("foo", MIT, "b/foo"), copy("@scope/kit", "2.0.0", "GPL-3.0-only", "c/kit")
        );
        List<NpmPackage> packages = web.packages();
        List<String> refused = new NpmLicenses(POLICY).findings(List.of(web)).get(REFUSED).offences();
        assertAll(
            () -> assertEquals("", named(packages, "pkg:npm/foo@1.0.0").license()),
            () -> assertEquals(2, refused.size(), refused::toString),
            () -> assertTrue(
                refused.getFirst().contains("@scope/kit@2.0.0, which left-pad@1.3.0 carries at c/kit"),
                refused::toString
            ),
            () -> assertEquals(
                "((MIT OR Apache-2.0)) AND (GPL-3.0-only)", component(web.sbom(), "pkg:npm/%40scope/kit@2.0.0")
                    .path("licenses").path(0).path("expression").asText()
            )
        );
    }

    @Test
    void requiresEveryLicenseTheCopiesOfOneReleaseState() {
        NpmEvidence web = this.fixture().evidence(
            copy("ws", "8.0.0", MIT, "a/ws"), copy("ws", "8.0.0", "GPL-3.0-only", "b/ws")
        );
        assertEquals("(GPL-3.0-only) AND (MIT)", named(web.packages(), "pkg:npm/ws@8.0.0").license());
        assertEquals(1, new NpmLicenses(POLICY).findings(List.of(web)).get(REFUSED).offences().size());
    }

    @Test
    void refusesOneWhoseLicenseNothingSettlesAndNamesTheDeclarationToCommit() {
        List<String> refused = new NpmLicenses(POLICY).findings(
            List.of(
                this.fixture().evidence(
                    copy("@acme/bare", "", "", "dist/bare"),
                    copy("vague", "SEE LICENSE IN TERMS", "dist/vague"),
                    busboy(mit().replace("free of charge", "for a charge")), copy("shut", "", "UNLICENSED", "dist/shut")
                )
            )
        ).get(REFUSED).offences();
        assertAll(
            () -> assertEquals(4, refused.size(), refused::toString),
            () -> assertTrue(
                refused.stream().anyMatch(
                    line -> line.contains(
                        ": @acme/bare, which left-pad@1.3.0 carries at dist/bare, declares no license and no license"
                    ) && line.contains("src/main/embedded/left-pad@1.3.0+dist+bare.npm.license")
                ), refused::toString
            ),
            () -> assertTrue(refused.stream().anyMatch(line -> line.contains("vague@1.0.0, which"))),
            () -> assertTrue(refused.stream().anyMatch(line -> line.endsWith("dist/shut, declares UNLICENSED")))
        );
    }

    @Test
    @SneakyThrows
    void takesTheLicenseTheModuleDeclaresAndReportsADeclarationNothingNeeds() {
        String declared = "SPDX-FileCopyrightText: 2020 Acme\nSPDX-License-Identifier: MIT\n";
        Path embedded = Files.createDirectories(this.fixture().base().resolve("src/main/embedded"));
        Files.writeString(embedded.resolve("left-pad@1.3.0+dist+bare.npm.license"), declared);
        Files.writeString(embedded.resolve("left-pad@1.3.0+dist+busboy.npm.license"), declared);
        FixtureGit.run(this.fixture().base(), "init", "--quiet");
        NpmEvidence web = this.fixture().evidence(copy("@acme/bare", "", "", "dist/bare"), busboy(mit()));
        NpmPackage bare = web.packages().stream().filter(each -> "@acme/bare".equals(each.name())).findFirst()
            .orElseThrow();
        List<Findings> findings = new NpmLicenses(POLICY).findings(List.of(web));
        assertAll(
            () -> assertEquals(MIT, bare.license()),
            () -> assertEquals(Map.of("left-pad@1.3.0+dist+bare.npm.license", declared), bare.notices()),
            () -> assertEquals(List.of(), findings.get(REFUSED).offences()),
            () -> assertEquals(
                List.of("src/main/embedded/left-pad@1.3.0+dist+busboy.npm.license"), findings.get(UNUSED).offences(),
                "its own license file settles it"
            )
        );
        this.fixture().write(evidence -> evidence.putArray("pending").add("."), busboy(mit()));
        assertTrue(
            new NpmLicenses(POLICY).findings(List.of(web)).get(UNUSED).clean(),
            "an application no build answered for can need any declaration"
        );
    }

    @Test
    void refusesByNameWhateverCarriesIt() {
        List<String> refused = new NpmLicenses(POLICY).findings(
            List.of(this.fixture().evidence(copy("puppeteer", "24.0.0", "Apache-2.0", "dist/puppeteer")))
        ).getLast().offences();
        assertEquals(1, refused.size());
        assertTrue(refused.getFirst().contains(" (carried at left-pad@1.3.0/dist/puppeteer)"), refused::toString);
    }

    @Test
    void readsLicenseFilesOnlyWhereTheManifestLeavesTheLicenseToThem() {
        List<NpmPackage> packages = this.fixture().evidence(
            noticed(copy("points", "SEE LICENSE IN ./LICENSE", "a"), mit()),
            noticed(copy("elsewhere", "SEE LICENSE IN EULA.txt", "b"), mit()),
            noticed(copy("vague", "GPL", "c"), mit()),
            unreadable(copy("unread", "", "d"))
        ).packages();
        assertAll(
            () -> assertEquals(MIT, named(packages, "pkg:npm/points@1.0.0").license()),
            () -> assertEquals("SEE LICENSE IN EULA.txt", named(packages, "pkg:npm/elsewhere@1.0.0").license()),
            () -> assertEquals("GPL", named(packages, "pkg:npm/vague@1.0.0").license()),
            () -> assertEquals("", named(packages, UNREAD).license(), "a file nothing could read settles nothing"),
            () -> assertEquals(Set.of(LICENSE), named(packages, UNREAD).notices().keySet())
        );
    }

    @Test
    void tellsWhichDeclarationsAnotherPlatformCanNeed() {
        List<String> carriers = List.of("@sass/darwin@1.0.0");
        assertTrue(CarriedLicense.elsewhere("@sass+darwin@1.0.0+src.npm", carriers));
        assertTrue(CarriedLicense.elsewhere("@acme+kit@2.0.0.npm", carriers), "its carrier is not known");
        assertFalse(CarriedLicense.elsewhere("next@16.5.3+dist+busboy.npm", carriers));
        assertFalse(CarriedLicense.elsewhere("@acme+kit@2.0.0.npm", List.of()));
    }

    @Test
    void refusesLgplCodeMergedIntoAnotherFile() {
        List<Findings> findings = new NpmLicenses(POLICY).findings(
            List.of(
                this.fixture().evidence(
                    copy("kept", "LGPL-3.0-only", "dist/kept"),
                    copy("merged", "LGPL-3.0-only", "dist/merged").put("merged", true)
                )
            )
        );
        assertEquals(1, findings.get(MERGED).offences().size());
        assertTrue(findings.get(MERGED).offences().getFirst().contains("merged@1.0.0"));
    }

    // A copy with one license file nothing could read beside one that states the MIT license.
    private static ObjectNode unreadable(ObjectNode copy) {
        noticed(copy, mit()).withObjectProperty("notices").put("GPL-LICENSE.txt", "");
        return copy;
    }

    private CarriedFixture fixture() {
        return new CarriedFixture(this.directory);
    }
}

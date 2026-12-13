package eu.ciechanowiec.airness.maven.report.evidence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * An npm declaration is judged by SPDX identifiers only, regardless of case, and a known exception leaves its
 * license to be judged alone.
 */
class SpdxLicensesTest {

    @Test
    void spellsAnIdentifierTheSpdxWay() {
        assertEquals("BlueOak-1.0.0", SpdxLicenses.spelling("blueoak-1.0.0"));
        assertEquals("Apache-2.0", SpdxLicenses.spelling("apache-2.0+"), "or later reaches the license itself");
        assertEquals("CC0-1.0", SpdxLicenses.spelling("cc0-1.0"));
        assertEquals(
            List.of("Ruby", "GPL-2.0", "GPL-3.0"), SpdxLicenses.alternatives("RUBY OR GPL-2.0 OR GPL-3.0"),
            "a gem's declaration names the Ruby license by its SPDX identifier"
        );
    }

    @Test
    void neverReadsAFreeTextNameAsALicense() {
        assertTrue(SpdxLicenses.spelling("BSD").startsWith("not an SPDX license"), "BSD may be the 4-clause BSD");
        assertTrue(SpdxLicenses.spelling("Public").startsWith("not an SPDX license"));
        assertEquals(List.of("not an SPDX license: Bouncy"), SpdxLicenses.alternatives("Bouncy"));
    }

    @Test
    void normalizesOnlyTheReviewedZeroClauseBsdSpelling() {
        assertEquals(List.of("0BSD"), SpdxLicenses.alternatives("BSD-0-Clause"));
        assertEquals("0BSD", SpdxLicenses.spelling("bsd-0-clause"));
        assertEquals("BSD-3-Clause", SpdxLicenses.spelling("BSD-3-Clause"));
        assertTrue(SpdxLicenses.spelling("BSD-0-Clause-extra").startsWith("not an SPDX license"));
    }

    @Test
    void judgesALicenseWithAKnownExceptionAsTheLicense() {
        assertTrue(SpdxLicenses.exception("llvm-exception"));
        assertFalse(SpdxLicenses.exception("Made-Up-exception"));
        assertEquals(List.of("Apache-2.0"), SpdxLicenses.alternatives("Apache-2.0 WITH LLVM-exception"));
        assertEquals(
            List.of("Apache-2.0 WITH Made-Up-exception"), SpdxLicenses.alternatives(
                "Apache-2.0 WITH Made-Up-exception"
            ),
            "an unknown exception keeps the declaration whole, which nothing admits"
        );
    }

    @Test
    void listsOnlyTheIdentifiersTheListStillRecommends() {
        assertTrue(SpdxLicenses.current().identifiers().containsAll(List.of("MIT-0", "Unlicense", "GPL-2.0-only")));
        assertFalse(SpdxLicenses.current().identifiers().contains("GPL-2.0"), "a deprecated identifier is left out");
        assertTrue(SpdxLicenses.current().version().matches("\\d+\\.\\d+(\\.\\d+)?"));
    }

    @Test
    void readsTheCanonicalTextOfALicenseOnTheList() {
        assertEquals(
            Optional.of("MIT No Attribution"),
            SpdxLicenses.text("MIT-0").map(text -> text.lines().findFirst().orElse(""))
        );
    }

    @Test
    void readsNoTextOfANameOffTheListOrOutsideIt() {
        assertEquals(Optional.empty(), SpdxLicenses.text("LicenseRef-Proprietary"));
        assertEquals(Optional.empty(), SpdxLicenses.text("../licenses"));
    }
}

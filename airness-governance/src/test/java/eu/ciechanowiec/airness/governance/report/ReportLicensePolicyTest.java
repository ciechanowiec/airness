package eu.ciechanowiec.airness.governance.report;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * One allowlist judges a Maven declaration and an npm expression: an alternative joining licenses with AND is
 * admitted only when every one of them is, and an SPDX identifier is matched however it is cased.
 */
class ReportLicensePolicyTest {

    private static final ReportLicensePolicy POLICY = new ReportLicensePolicy(
        Set.of("MIT", "Apache-2.0", "LGPL-2.1", "BlueOak-1.0.0"), Map.of(
            "LGPL-2.1+", "LGPL-2.1", "MIT License", "MIT", "COMMON DEVELOPMENT AND DISTRIBUTION LICENSE", "LGPL-2.1"
        )
    );

    @Test
    void admitsAConjunctionOnlyWhenItAdmitsEveryLicenseInIt() {
        assertEquals(LicenseClass.PERMISSIVE, POLICY.classification(List.of("MIT AND Apache-2.0")));
        assertEquals(LicenseClass.OUTSIDE_POLICY, POLICY.classification(List.of("MIT AND GPL-3.0-only")));
        assertEquals(LicenseClass.PERMISSIVE, POLICY.classification(List.of("MIT AND GPL-3.0-only", "Apache-2.0")));
        assertEquals(
            LicenseClass.WEAK_COPYLEFT, POLICY.classification(List.of("MIT AND LGPL-2.1")),
            "an alternative carrying a weak copyleft license carries its condition"
        );
    }

    @Test
    void keepsALicenseNameContainingAndWhole() {
        assertEquals(
            LicenseClass.WEAK_COPYLEFT, POLICY.classification(List.of("COMMON DEVELOPMENT AND DISTRIBUTION LICENSE")),
            "a spelling the merges carry is one license, not a conjunction of two names"
        );
    }

    @Test
    void shipsADualLicensedPackageUnderItsPermissiveChoice() {
        assertEquals("Apache-2.0", POLICY.chosen(List.of("LGPL-2.1+", "Apache-2.0")));
        assertEquals("MIT", POLICY.chosen(List.of("GPL-3.0-only", "MIT License")));
        assertEquals("LGPL-2.1", POLICY.chosen(List.of("LGPL-2.1+")), "a copyleft-only package keeps its license");
        assertEquals("MIT AND Apache-2.0", POLICY.chosen(List.of("MIT AND Apache-2.0")));
    }

    @Test
    void refusesToChooseAmongAlternativesTheAllowlistRefuses() {
        assertThrows(IllegalArgumentException.class, () -> POLICY.chosen(List.of("SSPL-1.0")));
    }

    @Test
    void tellsAnLgplOnlyPackageFromOneWithAnotherChoice() {
        assertTrue(POLICY.lgplOnly(List.of("LGPL-2.1+")));
        assertTrue(POLICY.lgplOnly(List.of("MIT AND LGPL-2.1")), "a conjunction carries its LGPL condition");
        assertTrue(POLICY.lgplOnly(List.of("LGPL-2.1", "SSPL-1.0")), "a refused alternative offers no choice");
        assertFalse(POLICY.lgplOnly(List.of("LGPL-2.1", "Apache-2.0")));
        assertFalse(POLICY.lgplOnly(List.of("MIT")));
        assertFalse(POLICY.lgplOnly(List.of("SSPL-1.0")), "a refused package is the allowlist's to fail");
    }

    @Test
    void refusesWhatTheAllowlistDoesNotAdmit() {
        assertTrue(POLICY.refuses(new ReportPackage("pkg:npm/x@1", List.of("SSPL-1.0"), List.of(), Map.of())));
        assertFalse(POLICY.refuses(new ReportPackage("pkg:npm/y@1", List.of("MIT License"), List.of(), Map.of())));
    }
}

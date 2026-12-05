package eu.ciechanowiec.airness.governance.notices;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * Every admitted license has its canonical text bundled, a license without one is declared so, and a license the
 * harness bundles nothing for is refused rather than shipped without its text.
 */
class LicenseTextsTest {

    @Test
    void readsTheBundledTextOfALicenseWhoseIdentifierHoldsSpaces() {
        assertAll(
            () -> assertTrue(LicenseTexts.of("Apache-2.0").orElseThrow().contains("Apache License")),
            () -> assertTrue(LicenseTexts.of("Bouncy Castle Licence").orElseThrow().contains("Bouncy Castle"))
        );
    }

    @Test
    void namesALicenseWithoutATextAndRefusesOneTheHarnessDoesNotBundle() {
        assertAll(
            () -> assertEquals(Optional.empty(), LicenseTexts.of("Public Domain")),
            () -> assertThrows(IllegalStateException.class, () -> LicenseTexts.of("SSPL-1.0"))
        );
    }
}

package eu.ciechanowiec.airness.governance.version;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * One npm package is declared in one version, and jest-dom in the major version that fits the pinned Vitest.
 */
class PackageAgreementCheckTest {

    private static final String JEST_DOM = "@testing-library/jest-dom";

    @Test
    void namesEveryVersionOfAPackage() {
        PackageAgreementCheck check = new PackageAgreementCheck(
            List.of(
                new NamedPackage("react", "19.2.0", "web/package.json:4"),
                new NamedPackage("react", "19.1.0", "admin/package.json:6"),
                new NamedPackage("zod", "4.1.0", "web/package.json:5"),
                new NamedPackage("zod", "4.1.0", "admin/package.json:7")
            )
        );
        assertAll(
            () -> assertEquals(4, check.scanned()),
            () -> assertEquals(
                List.of("react differs: 19.2.0 in web/package.json:4, 19.1.0 in admin/package.json:6"),
                check.findings().getFirst().offences()
            ),
            () -> assertEquals(List.of(), check.findings().getLast().offences())
        );
    }

    @Test
    void holdsJestDomToTheMajorVersionThatFitsVitest() {
        PackageAgreementCheck check = new PackageAgreementCheck(
            List.of(
                new NamedPackage(JEST_DOM, "7.0.1", "web/package.json:4"),
                new NamedPackage(JEST_DOM, "8.0.0", "admin/package.json:4")
            )
        );
        assertEquals(
            List.of("web/package.json:4: @testing-library/jest-dom 7.0.1; use major version 8"),
            check.findings().getLast().offences()
        );
    }
}

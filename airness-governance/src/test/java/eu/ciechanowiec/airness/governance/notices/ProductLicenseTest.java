package eu.ciechanowiec.airness.governance.notices;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * The product's own license, written from what the project's model states.
 */
class ProductLicenseTest {

    private static final String RULE = "=".repeat(78);

    @Test
    void writesTheProductItsCopyrightAndTheCanonicalTextOfItsLicense() {
        ProductLicense license = new ProductLicense(
            "sample-tool 1.0", List.of("MIT-0"), "Sample Organization", "2026", Map.of(
                "MIT-0", "MIT No Attribution\n\n"
            )
        );
        assertEquals(
            "sample-tool 1.0\n\nLicensed under MIT-0.\nCopyright 2026 Sample Organization.\n\n" + RULE
                + "\n--- MIT-0 ---\n\nMIT No Attribution\n",
            license.text()
        );
    }

    @Test
    void reservesEveryRightOfAProprietaryProductAndNamesEveryLicenseOfADualOne() {
        ProductLicense proprietary = new ProductLicense(
            "task-tracker 2.1", List.of("LicenseRef-Proprietary"), "Sample Organization", "2025", Map.of()
        );
        assertEquals(
            "task-tracker 2.1\n\nLicensed under LicenseRef-Proprietary.\nCopyright 2025 Sample Organization.\n\n" + RULE
                + "\n--- LicenseRef-Proprietary ---\n\nAll rights reserved.\n",
            proprietary.text()
        );
        assertEquals(
            "library 3.0 is licensed under Apache-2.0 and MIT",
            new ProductLicense("library 3.0", List.of("Apache-2.0", "MIT"), "", "", Map.of()).described()
        );
    }

    @Test
    void leavesOutACopyrightNobodyIsNamedForAndPointsAtATextItDoesNotHold() {
        assertEquals(
            "tool 0.1\n\nLicensed under 0BSD.\n\n" + RULE
                + "\n--- 0BSD ---\n\nThe text of this license is published at https://spdx.org/licenses/0BSD.html\n",
            new ProductLicense("tool 0.1", List.of("0BSD"), "", "2024", Map.of()).text()
        );
        assertEquals(
            "tool 0.1\n\nLicensed under 0BSD.\nCopyright Sample Organization.\n\n" + RULE
                + "\n--- 0BSD ---\n\nZero-clause\n",
            new ProductLicense("tool 0.1", List.of("0BSD"), "Sample Organization", "", Map.of("0BSD", "Zero-clause"))
                .text()
        );
    }
}

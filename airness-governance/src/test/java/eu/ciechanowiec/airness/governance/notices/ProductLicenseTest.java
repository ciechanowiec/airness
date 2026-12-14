package eu.ciechanowiec.airness.governance.notices;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * The product's own license, written from what the project's model states, with the copyright template of its
 * canonical text filled in.
 */
class ProductLicenseTest {

    private static final String HEAVY = "=".repeat(80);
    private static final String LIGHT = "-".repeat(80);
    private static final String HOLDER = "Sample Organization";

    @Test
    void writesTheProductItsCopyrightAndTheCanonicalTextOfItsLicenseFilledIn() {
        ProductLicense license = new ProductLicense(
            "sample-tool", "1.0", List.of("MIT-0"), HOLDER, "2026",
            Map.of("MIT-0", "MIT No Attribution  \r\n\r\nCopyright <YEAR> <COPYRIGHT HOLDER>\r\n\r\nPermission\r\n")
        );
        assertEquals(
            HEAVY + "\n" + " ".repeat(32) + "PRODUCT LICENSE\n" + " ".repeat(32) + "sample-tool 1.0\n" + HEAVY + "\n\n"
                + """
                    sample-tool is licensed under MIT-0.
                    Copyright 2026 Sample Organization.

                    The full license text follows. The third-party components sample-tool includes
                    stay under their own licenses; THIRD-PARTY-NOTICES.txt, next to this file, lists
                    them.

                    """ + LIGHT + "\nMIT-0\n" + LIGHT + "\n\n" + """
                    MIT No Attribution

                    Copyright 2026 Sample Organization

                    Permission
                    """,
            license.text()
        );
    }

    @Test
    void fillsTheTemplateBeforeWrappingAWideParagraphOfTheText() {
        String permission = "Permission is hereby granted, free of charge, to any person obtaining a copy of this"
            + " software and associated documentation files";
        String text = new ProductLicense(
            "tool", "1.0", List.of("MIT-0"), HOLDER, "2026",
            Map.of("MIT-0", "    MIT No Attribution\n\nCopyright <YEAR> <COPYRIGHT HOLDER>\n\n" + permission)
        ).text();
        assertTrue(
            text.endsWith(
                """
                    -

                        MIT No Attribution

                    Copyright 2026 Sample Organization

                    Permission is hereby granted, free of charge, to any person obtaining a copy of
                    this software and associated documentation files
                    """
            ),
            text
        );
    }

    @Test
    void reservesEveryRightOfAProprietaryProduct() {
        ProductLicense proprietary = new ProductLicense(
            "task-tracker", "2.1", List.of("LicenseRef-Proprietary"), HOLDER, "2025", Map.of()
        );
        String text = proprietary.text();
        assertAll(
            () -> assertEquals("task-tracker is licensed under LicenseRef-Proprietary", proprietary.described()),
            () -> assertTrue(text.contains("\ntask-tracker is licensed under LicenseRef-Proprietary.\n")),
            () -> assertTrue(text.contains("\nCopyright 2025 Sample Organization.\n")),
            () -> assertTrue(
                text.endsWith(LIGHT + "\nLicenseRef-Proprietary\n" + LIGHT + "\n\nAll rights reserved.\n")
            ),
            () -> assertFalse(text.contains("follows"), "a proprietary product quotes no license text"),
            () -> assertTrue(text.contains("The third-party components task-tracker includes stay under their own"))
        );
    }

    @Test
    void quotesEveryLicenseOfADualLicensedProductInItsOrder() {
        ProductLicense dual = new ProductLicense(
            "library", "3.0", List.of("Apache-2.0", "MIT"), HOLDER, "2024",
            Map.of("Apache-2.0", "Apache text", "MIT", "MIT License\n\nCopyright (c) <year> <copyright holders>")
        );
        String text = dual.text();
        assertAll(
            () -> assertEquals("library is licensed under Apache-2.0 and MIT", dual.described()),
            () -> assertEquals("library 3.0", dual.product()),
            () -> assertTrue(text.contains("\nThe full license texts follow. ")),
            () -> assertTrue(text.indexOf("\nApache-2.0\n") < text.indexOf("\nMIT\n")),
            () -> assertTrue(text.endsWith("Copyright (c) 2024 Sample Organization\n"))
        );
    }

    @Test
    void leavesOutWhatTheModelDoesNotStateAndPointsAtATextItDoesNotHold() {
        String anonymous = new ProductLicense("tool", "0.1", List.of("0BSD"), "", "2024", Map.of()).text();
        String undated = new ProductLicense(
            "tool", "0.1", List.of("MIT-0"), HOLDER, "", Map.of("MIT-0", "Copyright <YEAR> <COPYRIGHT HOLDER>")
        ).text();
        assertAll(
            () -> assertFalse(anonymous.contains("Copyright"), "nobody is named, so no copyright is stated"),
            () -> assertTrue(
                anonymous.endsWith("The text of this license is published at https://spdx.org/licenses/0BSD.html\n")
            ),
            () -> assertTrue(undated.contains("\nCopyright Sample Organization.\n")),
            () -> assertTrue(undated.endsWith("\nCopyright <YEAR> Sample Organization\n"))
        );
    }

    @Test
    void refersToAProductWithoutANameAsThisProduct() {
        ProductLicense unnamed = new ProductLicense("", "", List.of("0BSD"), "", "", Map.of("0BSD", "Zero-clause"));
        assertAll(
            () -> assertEquals("", unnamed.product()),
            () -> assertTrue(
                unnamed.text().startsWith(
                    HEAVY + "\n" + " ".repeat(32) + "PRODUCT LICENSE\n" + HEAVY + "\n\nThis product is licensed under"
                        + " 0BSD.\n\nThe full license text follows. The third-party components this product includes"
                )
            )
        );
    }
}

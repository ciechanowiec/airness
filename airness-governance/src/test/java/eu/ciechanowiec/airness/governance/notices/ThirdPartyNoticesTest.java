package eu.ciechanowiec.airness.governance.notices;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.report.ReportLicensePolicy;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * The notices name every component with the license the product ships it under and the files it carries, list the
 * LGPL components with the permission their license asks for, and close with each license's canonical text once.
 */
class ThirdPartyNoticesTest {

    private static final ReportLicensePolicy POLICY = new ReportLicensePolicy(
        Set.of("Apache-2.0", "MIT", "LGPL-2.1", "EPL-1.0", "Public Domain"),
        Map.of("The Apache Software License, Version 2.0", "Apache-2.0", "LGPL-2.1-or-later", "LGPL-2.1")
    );
    private static final NoticeComponent PLAIN = new NoticeComponent(
        "org.example:plain:jar:1.0", List.of("The Apache Software License, Version 2.0"), "", Map.of()
    );
    private static final NoticeComponent CARRYING = new NoticeComponent(
        "org.example:carrying:jar:2.0", List.of("MIT"), "",
        Map.of("META-INF/LICENSE.txt", "Copyright (c) 2020 Example\r\nPermission is hereby granted   \r\n")
    );
    private static final NoticeComponent DUAL = new NoticeComponent(
        "ch.qos.logback:logback-core:jar:1.5.0", List.of("EPL-1.0", "LGPL-2.1-or-later"), "", Map.of()
    );
    private static final NoticeComponent LESSER = new NoticeComponent(
        "pkg:npm/%40img/sharp-libvips-linuxmusl-x64@1.3.3", List.of("LGPL-2.1-or-later"),
        "https://www.npmjs.com/package/@img/sharp-libvips-linuxmusl-x64/v/1.3.3", Map.of()
    );

    @Test
    void namesEachComponentWithItsChosenLicenseAndItsOwnFiles() {
        String text = new ThirdPartyNotices(POLICY, List.of(PLAIN, CARRYING, DUAL)).text();
        assertAll(
            () -> assertTrue(text.contains("org.example:plain:jar:1.0\nLicense: Apache-2.0\n")),
            () -> assertTrue(
                text.contains(
                    "--- META-INF/LICENSE.txt ---\n\nCopyright (c) 2020 Example\nPermission is hereby granted\n"
                ),
                "a carried file keeps its name and loses its carriage returns and trailing spaces"
            ),
            () -> assertTrue(
                text.contains("License: EPL-1.0\nOffered under a choice of: EPL-1.0 | LGPL-2.1-or-later\n"),
                "a dual-licensed component records the choice the product made"
            ),
            () -> assertFalse(text.contains("GNU Lesser"), "a component with a permissive choice is no LGPL one")
        );
    }

    @Test
    void closesWithTheTextOfEveryLicenseNamedOnce() {
        String text = new ThirdPartyNotices(POLICY, List.of(PLAIN, CARRYING, DUAL)).text();
        assertAll(
            () -> assertEquals(1, occurrences(text, "\n--- Apache-2.0 ---\n")),
            () -> assertEquals(1, occurrences(text, "\n--- MIT ---\n")),
            () -> assertEquals(1, occurrences(text, "\n--- EPL-1.0 ---\n")),
            () -> assertTrue(text.contains("Apache License"), "the Apache text answers for a component without one"),
            () -> assertFalse(text.contains("--- LGPL-2.1 ---"), "an unchosen alternative's text is not shipped")
        );
    }

    @Test
    void listsTheLgplComponentsWithTheirSourceAndThePermissionTheirLicenseAsks() {
        String text = new ThirdPartyNotices(POLICY, List.of(LESSER, PLAIN)).text();
        assertAll(
            () -> assertTrue(text.contains("Source: https://www.npmjs.com/package/@img/sharp-libvips-linuxmusl-x64")),
            () -> assertTrue(text.contains("reverse\nengineer this product to debug such modifications")),
            () -> assertTrue(text.contains("- pkg:npm/%40img/sharp-libvips-linuxmusl-x64@1.3.3\n")),
            () -> assertTrue(text.contains("\n--- LGPL-2.1 ---\n"))
        );
    }

    @Test
    void writesTheSameBytesWhateverOrderTheComponentsCameIn() {
        assertEquals(
            new ThirdPartyNotices(POLICY, List.of(PLAIN, CARRYING, DUAL, LESSER)).text(),
            new ThirdPartyNotices(POLICY, List.of(LESSER, DUAL, CARRYING, PLAIN, PLAIN)).text()
        );
    }

    @Test
    void statesThatALicenseWithoutATextHasNone() {
        NoticeComponent dedicated = new NoticeComponent(
            "org.example:free:jar:1", List.of("Public Domain"), "", Map.of()
        );
        assertTrue(
            new ThirdPartyNotices(POLICY, List.of(dedicated)).text()
                .contains("--- Public Domain ---\n\nThis license has no text.\n")
        );
    }

    @Test
    void namesARefusedComponentByItsDeclarationsWithoutFailingTheBuildThatShipsIt() {
        NoticeComponent refused = new NoticeComponent("org.example:server:jar:1", List.of("SSPL-1.0"), "", Map.of());
        String text = new ThirdPartyNotices(POLICY, List.of(refused)).text();
        assertAll(
            () -> assertTrue(text.contains("License: Not admitted: SSPL-1.0\n")),
            () -> assertFalse(text.contains("--- SSPL-1.0 ---"))
        );
    }

    private static int occurrences(String text, String part) {
        return text.split(Pattern.quote(part), -1).length - 1;
    }

    @Test
    void opensWithTheProductAndWhereItsOwnLicenseIs() {
        String named = new ThirdPartyNotices(POLICY, List.of(PLAIN), "sample-tool 1.0 is licensed under MIT-0").text();
        String unnamed = new ThirdPartyNotices(POLICY, List.of(PLAIN)).text();
        assertEquals(
            """
                THIRD-PARTY NOTICES

                sample-tool 1.0 is licensed under MIT-0, as PRODUCT-LICENSE.txt beside this file states.

                This product includes the third-party components listed below.""",
            named.substring(0, named.indexOf(" Each is named"))
        );
        assertEquals(
            "THIRD-PARTY NOTICES\n\nThis product includes the third-party components listed below.",
            unnamed.substring(0, unnamed.indexOf(" Each is named"))
        );
    }
}

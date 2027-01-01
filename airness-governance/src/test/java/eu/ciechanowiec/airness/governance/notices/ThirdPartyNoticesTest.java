package eu.ciechanowiec.airness.governance.notices;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.report.ReportLicensePolicy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

/**
 * The notices open by saying what they are and how to find one's way, sum up and index every component under one
 * number, give each a section with its license and the files it carries, list the LGPL components with the
 * permission their license asks for, and close with each license's canonical text once.
 */
class ThirdPartyNoticesTest {

    private static final ReportLicensePolicy POLICY = new ReportLicensePolicy(
        Set.of("Apache-2.0", "MIT", "LGPL-2.1", "EPL-1.0", "Public Domain", "BSD-3-Clause"),
        Map.of("The Apache Software License, Version 2.0", "Apache-2.0", "LGPL-2.1-or-later", "LGPL-2.1")
    );
    private static final NoticeComponent PLAIN = new NoticeComponent(
        "org.example:plain:jar:1.0", List.of("The Apache Software License, Version 2.0"), "", Map.of()
    );
    private static final NoticeComponent CARRYING = new NoticeComponent(
        "org.example:carrying:jar:2.0", List.of("MIT"), "", Map.of(
            "META-INF/LICENSE.txt", "Copyright (c) 2020 Example\r\nPermission is hereby granted   \r\n",
            "META-INF/NOTICE", "Notice text"
        )
    );
    private static final NoticeComponent DUAL = new NoticeComponent(
        "ch.qos.logback:logback-core:jar:1.5.0", List.of("EPL-1.0", "LGPL-2.1-or-later"), "", Map.of()
    );
    private static final NoticeComponent LESSER = new NoticeComponent(
        "pkg:npm/%40img/sharp-libvips-linuxmusl-x64@1.3.3", List.of("LGPL-2.1-or-later"),
        "https://www.npmjs.com/package/@img/sharp-libvips-linuxmusl-x64/v/1.3.3", Map.of()
    );
    private static final NoticeComponent GEM = new NoticeComponent(
        "Ascii85-2.0.1.gem", List.of("MIT"), "", Map.of("Ascii85-2.0.1.gem.license", "SPDX-License-Identifier: MIT")
    );
    private static final NoticeComponent FONT = new NoticeComponent(
        "src/main/resources/fonts/Serif-Regular.ttf", List.of("Apache-2.0"), "", Map.of()
    );
    private static final NoticeComponent LONG = new NoticeComponent(
        "com.example.very.long.group:an-artifact-with-a-long-name:jar:1.0.0", List.of("Apache-2.0"), "", Map.of()
    );
    private static final NoticeComponent SOURCED = new NoticeComponent(
        "org.example:sourced:jar:3.0", List.of("BSD-3-Clause"), "", Map.of(
            NoticeComponent.SOURCE_COPYRIGHTS, """
                Stated in the leading comments of the source files in \
                org.example:sourced:jar:sources:3.0:

                Copyright 2001 Holder
                Copyright 2002 Other"""
        )
    );
    private static final List<NoticeComponent> ALL = List.of(PLAIN, CARRYING, DUAL, LESSER, GEM, FONT, LONG, SOURCED);
    private static final ProductLicense PRODUCT = new ProductLicense(
        "sample-tool", "1.0", List.of("MIT-0"), "Sample Organization", "2026", Map.of()
    );
    private static final String LIGHT = "-".repeat(80);

    @Test
    void opensBySayingWhatTheFileIsAndHowToFindOnesWay() {
        String text = new ThirdPartyNotices(POLICY, ALL, PRODUCT).text();
        assertEquals(
            """
                ================================================================================
                                              THIRD-PARTY NOTICES
                                                sample-tool 1.0
                ================================================================================

                WHAT THIS FILE IS

                  sample-tool is built partly from software that other people and organizations
                  wrote: its third-party components. Their licenses allow this on conditions,
                  most often that their copyright notices and license texts travel with the
                  product. This file carries them.

                  sample-tool is licensed under MIT-0, as PRODUCT-LICENSE.txt, next to this
                  file, states. Each component below stays under its own license, which this
                  file names. When sample-tool ships as a container image, the components of its
                  base image are not listed in this file; they stay under the licenses that the
                  base image carries.

                  If you pass sample-tool on to others, pass this file on with it.

                HOW TO FIND YOUR WAY

                  Part 1  Summary        how many components, under which licenses
                  Part 2  Index          every component with its number, version and license
                  Part 3  Components     one section per component: its license, its copyright
                                         notices and the license files it carries itself
                  Part 4  LGPL rights    what you may do with the components under the GNU
                                         Lesser General Public License
                  Part 5  License texts  the full text of every license named in this file

                  To jump to a component, search for its number in brackets, such as "[8]".
                  To jump to a license text, search for "LICENSE TEXT: " and its identifier,
                  such as "LICENSE TEXT: Apache-2.0".

                ================================================================================
                PART 1  SUMMARY
                """,
            text.substring(0, text.indexOf("PART 1  SUMMARY") + "PART 1  SUMMARY".length() + 1)
        );
    }

    @Test
    void sumsUpAndIndexesEveryComponentByKindInAlignedColumns() {
        String text = new ThirdPartyNotices(POLICY, ALL, PRODUCT).text();
        assertEquals(
            """
                PART 1  SUMMARY
                ================================================================================

                  8 components under 5 licenses:

                    Apache-2.0 .................................................... 3 components
                    MIT ........................................................... 2 components
                    BSD-3-Clause .................................................. 1 component
                    EPL-1.0 ....................................................... 1 component
                    LGPL-2.1 ...................................................... 1 component

                  Where a component is offered under a choice of licenses, the license shown is
                  the one sample-tool uses; its section names the others.

                ================================================================================
                PART 2  INDEX
                ================================================================================

                  Java libraries (Maven)
                    [1]  ch.qos.logback:logback-core ....................... 1.5.0  EPL-1.0
                    [2]  com.example.very.long.group:an-artifact-with-a-long-name
                         ................................................... 1.0.0  Apache-2.0
                    [3]  org.example:carrying .............................. 2.0    MIT
                    [4]  org.example:plain ................................. 1.0    Apache-2.0
                    [5]  org.example:sourced ............................... 3.0    BSD-3-Clause

                  Ruby gems
                    [6]  Ascii85 ........................................... 2.0.1  MIT

                  JavaScript packages (npm)
                    [7]  @img/sharp-libvips-linuxmusl-x64 .................. 1.3.3  LGPL-2.1

                  Other bundled files
                    [8]  Serif-Regular.ttf ................................. -      Apache-2.0

                ================================================================================
                PART 3  COMPONENTS
                """,
            text.substring(text.indexOf("PART 1  SUMMARY"), text.indexOf("PART 3  COMPONENTS") + 19)
        );
    }

    @Test
    void namesEachComponentByTheSameNumberInTheIndexItsSectionAndTheLgplPart() {
        String text = new ThirdPartyNotices(POLICY, List.of(PLAIN, LESSER, GEM, FONT), PRODUCT).text();
        List<String> titles = List.of(
            "org.example:plain 1.0", "Ascii85 2.0.1", "@img/sharp-libvips-linuxmusl-x64 1.3.3", "Serif-Regular.ttf"
        );
        List<Runnable> checks = new ArrayList<>();
        IntStream.range(0, titles.size()).forEach(
            index -> {
                String mark = "[" + (index + 1) + "]";
                String display = titles.get(index).replaceFirst(" [^ ]+$", "");
                checks.add(() -> assertTrue(text.contains("    " + mark + "  " + display + " ."), mark));
                checks.add(() -> assertTrue(text.contains(LIGHT + '\n' + mark + ' ' + titles.get(index) + '\n')));
            }
        );
        assertAll(
            () -> checks.forEach(Runnable::run),
            () -> assertTrue(text.contains("\n    [3]  @img/sharp-libvips-linuxmusl-x64 1.3.3\n")),
            () -> assertTrue(text.contains("\nUsed by: [3]\n"))
        );
    }

    @Test
    void givesEachComponentItsLicenseChoiceAndTheFilesItCarries() {
        String text = new ThirdPartyNotices(POLICY, ALL, PRODUCT).text();
        assertAll(
            () -> assertTrue(
                text.contains(
                    """
                        [1] ch.qos.logback:logback-core 1.5.0
                        --------------------------------------------------------------------------------
                          Kind:       Java library (Maven)
                                      ch.qos.logback:logback-core:jar:1.5.0
                          License:    EPL-1.0, full text under "LICENSE TEXT: EPL-1.0"
                          Also offered under:  LGPL-2.1-or-later

                          It carries no license file of its own; its license text is in part 5.
                        """
                ),
                "a dual-licensed component records the choice the product made"
            ),
            () -> assertTrue(
                text.contains(
                    """
                          Files the component carries:

                          ---- begin META-INF/LICENSE.txt ----
                        Copyright (c) 2020 Example
                        Permission is hereby granted
                          ---- end META-INF/LICENSE.txt ----

                          ---- begin META-INF/NOTICE ----
                        Notice text
                          ---- end META-INF/NOTICE ----
                        """
                ),
                "a carried file keeps its name and loses its carriage returns and trailing spaces"
            )
        );
    }

    @Test
    void quotesATextThatSeveralFilesShareOnceAndPointsTheLaterFilesToIt() {
        NoticeComponent first = new NoticeComponent(
            "org.example:first:jar:1.0", List.of("MIT"), "", Map.of("LICENSE", "Shared terms\n", "NOTICE", "First")
        );
        NoticeComponent second = new NoticeComponent(
            "org.example:second:jar:1.0", List.of("MIT"), "",
            Map.of("META-INF/LICENSE", "Shared terms  \r\n", "NOTICE", "Second")
        );
        String text = new ThirdPartyNotices(POLICY, List.of(second, first), PRODUCT).text();
        assertAll(
            () -> assertEquals(text.indexOf("\nShared terms\n"), text.lastIndexOf("\nShared terms\n")),
            () -> assertTrue(
                text.contains(
                    """
                        [2] org.example:second 1.0
                        --------------------------------------------------------------------------------
                          Kind:       Java library (Maven)
                                      org.example:second:jar:1.0
                          License:    MIT, full text under "LICENSE TEXT: MIT"

                          Files the component carries:

                          META-INF/LICENSE: the same text as LICENSE of [1].

                          ---- begin NOTICE ----
                        Second
                          ---- end NOTICE ----
                        """
                )
            )
        );
    }

    @Test
    void presentsTheCopyrightsReadFromTheSourceTheSourceAddressAndTheKindOfEachComponent() {
        String text = new ThirdPartyNotices(POLICY, ALL, PRODUCT).text();
        assertAll(
            () -> assertTrue(
                text.contains(
                    """
                          Copyright notices found in the component's source files:

                            Stated in the leading comments of the source files in
                            org.example:sourced:jar:sources:3.0:

                            Copyright 2001 Holder
                            Copyright 2002 Other

                          It carries no license file of its own; its license text is in part 5.
                        """
                )
            ),
            () -> assertTrue(
                text.contains(
                    """
                          Kind:       JavaScript package (npm)
                                      pkg:npm/%40img/sharp-libvips-linuxmusl-x64@1.3.3
                          License:    LGPL-2.1, full text under "LICENSE TEXT: LGPL-2.1"
                          Source:     https://www.npmjs.com/package/@img/sharp-libvips-linuxmusl-x64/v/1.3.3
                        """
                )
            ),
            () -> assertTrue(text.contains("  Kind:       Ruby gem\n              Ascii85-2.0.1.gem\n")),
            () -> assertTrue(
                text.contains("  Kind:       Other bundled file\n              src/main/resources/fonts/")
            ),
            () -> assertFalse(text.contains("Also offered under:  Apache-2.0"), "one license offers no choice")
        );
    }

    @Test
    void listsTheLgplComponentsWithThePermissionTheirLicenseAsks() {
        String text = new ThirdPartyNotices(POLICY, List.of(LESSER, PLAIN)).text();
        assertAll(
            () -> assertTrue(text.contains("\nPART 4  LGPL RIGHTS\n")),
            () -> assertTrue(text.contains("versions, and reverse engineer this product to debug such modifications,")),
            () -> assertTrue(text.contains("\n    [2]  @img/sharp-libvips-linuxmusl-x64 1.3.3\n")),
            () -> assertTrue(text.contains("\nPART 5  LICENSE TEXTS\n")),
            () -> assertTrue(
                text.contains("  Part 4  LGPL rights    what you may do with the components under the GNU\n")
            )
        );
    }

    @Test
    void leavesOutTheLgplPartWhenNoComponentNeedsItAndNumbersTheTextsPartFourth() {
        String text = new ThirdPartyNotices(POLICY, List.of(PLAIN, DUAL)).text();
        assertAll(
            () -> assertFalse(text.contains("LGPL RIGHTS")),
            () -> assertFalse(text.contains("GNU Lesser"), "a component with a permissive choice is no LGPL one"),
            () -> assertTrue(
                text.contains("\n  Part 4  License texts  the full text of every license named in this file\n")
            ),
            () -> assertTrue(text.contains("\nPART 4  LICENSE TEXTS\n")),
            () -> assertTrue(text.contains("its license text is in part 4.")),
            () -> assertFalse(text.contains("Part 5"))
        );
    }

    @Test
    void closesWithTheTextOfEveryLicenseNamedOnceUnderASearchableAnchor() {
        List<NoticeComponent> many = IntStream.rangeClosed(1, 7).mapToObj(
            index -> new NoticeComponent(
                "org.example:many%d:jar:1".formatted(index), List.of("Apache-2.0"), "", Map.of()
            )
        ).toList();
        List<NoticeComponent> components = new ArrayList<>(many);
        components.addAll(List.of(CARRYING, DUAL, GEM));
        String text = new ThirdPartyNotices(POLICY, components).text();
        assertAll(
            () -> assertEquals(1, occurrences(text, "\nLICENSE TEXT: Apache-2.0\nUsed by: 7 components\n" + LIGHT)),
            () -> assertEquals(1, occurrences(text, "\nLICENSE TEXT: MIT\nUsed by: [2] and [10]\n" + LIGHT)),
            () -> assertEquals(1, occurrences(text, "\nLICENSE TEXT: EPL-1.0\nUsed by: [1]\n" + LIGHT)),
            () -> assertTrue(text.contains("Apache License"), "the Apache text answers for a component without one"),
            () -> assertFalse(text.contains("LICENSE TEXT: LGPL-2.1"), "an unchosen alternative's text is not shipped"),
            () -> assertTrue(text.indexOf("LICENSE TEXT: Apache-2.0") < text.indexOf("LICENSE TEXT: EPL-1.0")),
            () -> assertTrue(text.indexOf("LICENSE TEXT: EPL-1.0") < text.indexOf("LICENSE TEXT: MIT")),
            () -> assertTrue(text.contains("such as \"LICENSE TEXT: Apache-2.0\".")),
            () -> assertTrue(text.contains("placeholders such as <YEAR> or\n  <COPYRIGHT HOLDER>; each")),
            () -> assertTrue(text.endsWith("\n") && !text.endsWith("\n\n"))
        );
    }

    @Test
    void writesTheSameBytesWhateverOrderTheComponentsCameIn() {
        List<NoticeComponent> reversed = new ArrayList<>(ALL.reversed());
        reversed.add(PLAIN);
        assertEquals(
            new ThirdPartyNotices(POLICY, ALL, PRODUCT).text(), new ThirdPartyNotices(POLICY, reversed, PRODUCT).text()
        );
    }

    @Test
    void statesThatALicenseWithoutATextHasNone() {
        NoticeComponent dedicated = new NoticeComponent(
            "org.example:free:jar:1", List.of("Public Domain"), "", Map.of()
        );
        String text = new ThirdPartyNotices(POLICY, List.of(dedicated)).text();
        assertAll(
            () -> assertTrue(
                text.contains(
                    "\nLICENSE TEXT: Public Domain\nUsed by: [1]\n" + LIGHT + "\n\nThis license has no text.\n"
                )
            ),
            () -> assertTrue(text.contains("  License:    Public Domain\n\n  It carries no license file of its own.\n"))
        );
    }

    @Test
    void namesARefusedComponentByItsDeclarationsWithoutFailingTheBuildThatShipsIt() {
        NoticeComponent refused = new NoticeComponent("org.example:server:jar:1", List.of("SSPL-1.0"), "", Map.of());
        NoticeComponent undeclared = new NoticeComponent("org.example:bare:jar:1", List.of(), "", Map.of());
        ThirdPartyNotices notices = new ThirdPartyNotices(POLICY, List.of(refused, undeclared));
        String text = notices.text();
        assertAll(
            () -> assertTrue(text.contains("  License:    Not admitted: SSPL-1.0\n")),
            () -> assertEquals("Not admitted: none declared", notices.license(undeclared)),
            () -> assertTrue(
                text.contains("  A component marked \"Not admitted\" declares no license that the license policy\n")
            ),
            () -> assertTrue(text.contains("\n  of this product admits.\n")),
            () -> assertFalse(text.contains("LICENSE TEXT")),
            () -> assertFalse(text.contains("License texts"))
        );
    }

    @Test
    void refersToAProductWithoutANameAsThisProduct() {
        String text = new ThirdPartyNotices(POLICY, List.of(PLAIN, LONG)).text();
        assertAll(
            () -> assertTrue(
                text.startsWith(
                    "=".repeat(80) + "\n" + " ".repeat(30) + "THIRD-PARTY NOTICES\n" + "=".repeat(80) + "\n\n"
                        + "WHAT THIS FILE IS\n\n  This product is built partly from software"
                )
            ),
            () -> assertTrue(
                text.contains(
                    """

                          Each component below stays under its own license, which this file names. When
                          this product ships as a container image, the components of its base image are
                          not listed in this file; they stay under the licenses that the base image
                          carries.
                        """
                )
            ),
            () -> assertTrue(text.contains("\n  If you pass this product on to others, pass this file on with it.\n")),
            () -> assertTrue(text.contains("such as \"[2]\".")),
            () -> assertFalse(text.contains("Where a"), "a single license chosen from no choice needs no note")
        );
    }

    @Test
    void explainsALicenseThatJoinsSeveralAndPointsAtEachOfTheirTexts() {
        NoticeComponent joined = new NoticeComponent(
            "src/main/resources/wasm/decoder.wasm", List.of("BSD-3-Clause AND MIT AND Public Domain"), "",
            Map.of("decoder.wasm.license", "SPDX-License-Identifier: BSD-3-Clause AND MIT AND CC0-1.0")
        );
        String text = new ThirdPartyNotices(POLICY, List.of(joined, CARRYING)).text();
        assertAll(
            () -> assertTrue(
                text.contains(
                    """
                          License:    BSD-3-Clause AND MIT AND Public Domain, full texts under
                                      "LICENSE TEXT: BSD-3-Clause" and "LICENSE TEXT: MIT"
                        """
                )
            ),
            () -> assertTrue(
                text.contains(
                    "  Where a license shown joins several with AND, the component is under all of\n  them.\n"
                )
            ),
            () -> assertTrue(text.contains("\n  2 components under 3 licenses:\n")),
            () -> assertTrue(text.contains("\nLICENSE TEXT: MIT\nUsed by: [1] and [2]\n"))
        );
    }

    @Test
    void statesASourceWithoutCopyrightLinesAndPointsAtEveryTextOfAComponentWithoutFiles() {
        NoticeComponent unstated = new NoticeComponent(
            "org.example:unstated:jar:1", List.of("MIT AND BSD-3-Clause"), "", Map.of(
                NoticeComponent.SOURCE_COPYRIGHTS,
                "The leading comments of the source files in org.example:unstated:jar:sources:1 state no"
                    + " copyright line."
            )
        );
        String text = new ThirdPartyNotices(POLICY, List.of(unstated)).text();
        assertTrue(
            text.contains(
                """
                      Copyright notices found in the component's source files:

                        The leading comments of the source files in
                        org.example:unstated:jar:sources:1 state no copyright line.

                      It carries no license file of its own; its license texts are in part 4.
                    """
            ),
            text
        );
    }

    @Test
    void alignsTheNumbersOfTheLgplComponentsAndLaysOutTheCanonicalTextsAtEightyColumns() {
        List<NoticeComponent> components = new ArrayList<>(
            IntStream.rangeClosed(1, 8).mapToObj(
                index -> new NoticeComponent(
                    "org.example:lib%d:jar:1".formatted(index), List.of("Apache-2.0"), "", Map.of()
                )
            ).toList()
        );
        components.add(new NoticeComponent("pkg:npm/lesser-one@1.0.0", List.of("LGPL-2.1-or-later"), "", Map.of()));
        components.add(new NoticeComponent("pkg:npm/lesser-two@2.0.0", List.of("LGPL-2.1-or-later"), "", Map.of()));
        String text = new ThirdPartyNotices(POLICY, components).text();
        String texts = text.substring(text.indexOf("PART 5  LICENSE TEXTS"));
        assertAll(
            () -> assertTrue(text.contains("\n     [9]  lesser-one 1.0.0\n    [10]  lesser-two 2.0.0\n")),
            () -> assertTrue(texts.lines().allMatch(line -> line.length() <= 80), "every canonical line fits"),
            () -> assertTrue(
                texts.contains("\nApache License\nVersion 2.0, January 2004\n"), "a title that fits stays"
            ),
            () -> assertTrue(
                texts.contains("\n\"License\" shall mean the terms and conditions for use, reproduction, and\n")
            )
        );
    }

    private static int occurrences(String text, String part) {
        return text.split(Pattern.quote(part), -1).length - 1;
    }
}

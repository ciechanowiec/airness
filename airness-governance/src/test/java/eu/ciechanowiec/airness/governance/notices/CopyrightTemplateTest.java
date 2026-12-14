package eu.ciechanowiec.airness.governance.notices;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

/**
 * The copyright line of a canonical text is filled with the product's year and holder in every placeholder spelling
 * the published texts use, while the examples of how to apply a license, and what the product does not state, stay
 * as published.
 */
class CopyrightTemplateTest {

    private static final String YEAR = "2026";
    private static final String HOLDER = "Sample Organization";
    private static final CopyrightTemplate FILLED = new CopyrightTemplate(YEAR, HOLDER);

    @Test
    void fillsEveryPlaceholderSpellingOfACopyrightLine() {
        List<String> pairs = List.of(
            "Copyright <YEAR> <COPYRIGHT HOLDER>", "Copyright 2026 Sample Organization",
            "Copyright (c) <year> <copyright holders>", "Copyright (c) 2026 Sample Organization",
            "Copyright <year> <copyright holder>", "Copyright 2026 Sample Organization",
            "Copyright (c) <year> <owner>.", "Copyright (c) 2026 Sample Organization.",
            "Copyright (c) <YEAR> <OWNER>", "Copyright (c) 2026 Sample Organization",
            "Copyright (c) <Year> <Owner Organization Name>. All", "Copyright (c) 2026 Sample Organization. All",
            "Copyright [yyyy] [name of copyright owner]", "Copyright 2026 Sample Organization",
            "Copyright (c) [Year] [name of copyright holder]", "Copyright (c) 2026 Sample Organization",
            "Copyright (c) [year] [copyright holders]", "Copyright (c) 2026 Sample Organization",
            "Copyright (C) <yyyy> <name of author>", "Copyright (C) 2026 Sample Organization",
            "Copyright (c) <year>, <ORGANIZATION>", "Copyright (c) 2026, Sample Organization",
            "Copyright (c) <year> [fullname]", "Copyright (c) 2026 Sample Organization",
            "Copyright (c) <YEAR> <HOLDERS>. All rights reserved.",
            "Copyright (c) 2026 Sample Organization. All rights reserved.",
            "Copyright ${year} ${licensor name}", "Copyright 2026 Sample Organization",
            "Copyright (C) YEAR by AUTHOR EMAIL", "Copyright (C) 2026 by Sample Organization"
        );
        assertAll(
            IntStream.range(0, pairs.size() / 2).mapToObj(
                index -> () -> assertEquals(
                    pairs.get(2 * index + 1), FILLED.filled(pairs.get(2 * index))
                )
            )
        );
    }

    @Test
    void leavesTheExamplesOfHowToApplyALicenseAsPublished() {
        String apache = """
            Copyright [yyyy] [name of copyright owner]
            END OF TERMS AND CONDITIONS

            APPENDIX: How to apply the Apache License to your work.

            Copyright [yyyy] [name of copyright owner]
            """;
        String gpl = "Preamble\n    Copyright (C) <year>  <name of author>\n";
        assertAll(
            () -> assertEquals(
                apache.replaceFirst("\\[yyyy] \\[name of copyright owner]", "2026 Sample Organization"),
                FILLED.filled(apache)
            ),
            () -> assertEquals(gpl, FILLED.filled(gpl)),
            () -> assertEquals(
                "Use the Copyright <YEAR> line.",
                FILLED.filled("Use the Copyright <YEAR> line.")
            )
        );
    }

    @Test
    void leavesAPlaceholderWhoseValueTheProductDoesNotState() {
        String template = "Copyright <YEAR> <COPYRIGHT HOLDER>\n";
        assertAll(
            () -> assertEquals(
                "Copyright <YEAR> Sample Organization\n", new CopyrightTemplate("", HOLDER).filled(template)
            ),
            () -> assertEquals(
                "Copyright 2026 <COPYRIGHT HOLDER>\n", new CopyrightTemplate(YEAR, " ").filled(template)
            ),
            () -> assertEquals(
                "Copyright 1999 Holder $1\n",
                new CopyrightTemplate("1999", "Holder $1").filled("Copyright <year> <owner>\n")
            )
        );
    }
}
